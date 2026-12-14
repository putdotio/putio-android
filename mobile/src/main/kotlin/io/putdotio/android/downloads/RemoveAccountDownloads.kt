package io.putdotio.android.downloads

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadManager
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal suspend fun removeAccountDownloads(context: Context, userId: Long) {
    val downloads = MobileDownloadCache.get(context)
    val store = withContext(Dispatchers.IO) { MobileDownloadStore.shared(context, userId) }
    store.clearForExit()
    val removed = withContext(Dispatchers.Main.immediate) {
        val manager = downloads.downloadManager
        withTimeoutOrNull(REMOVE_TIMEOUT) {
            do {
                val ids = manager.indexedIds(userId)
                ids.forEach(manager::removeDownload)
                while (!manager.isInitialized || !manager.isIdle) delay(IDLE_CHECK_MS)
            } while (manager.indexedIds(userId).isNotEmpty())
        }
    }
    if (removed == null) throw IOException("Download removal timed out")
    withContext(Dispatchers.IO) {
        val prefix = UserScopedCacheKeys.prefix(userId)
        downloads.cache.keys.filter { it.startsWith(prefix) }.forEach(downloads.cache::removeResource)
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private suspend fun DownloadManager.indexedIds(userId: Long): List<String> = withContext(Dispatchers.IO) {
    downloadIndex.getDownloads().use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val request = cursor.download.request
                if (request.ownerUserId() == userId) add(request.id)
            }
        }
    }
}

private val REMOVE_TIMEOUT = 30.seconds
private const val IDLE_CHECK_MS = 50L
