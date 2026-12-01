package io.putdotio.android.downloads

import io.putdotio.android.PutioResult
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesPlaybackProgress
import io.putdotio.android.settings.StreamingMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class MobileFileDownloads(
    private val controller: DownloadsController,
    private val showSubtitles: Boolean?,
    private val onStarted: () -> Unit,
    private val scope: CoroutineScope? = null,
    private val details: (suspend (FilesItemId) -> PutioResult<FilesItem>)? = null,
) {
    val withMethod: (FilesItem, StreamingMethod?) -> Unit = { item, method ->
        val lookup = details?.takeIf { item.isPlayable && item.playback?.durationSeconds == null }
        if (scope == null || lookup == null) {
            start(item, method)
        } else {
            scope.launch { start(item.withDuration(lookup), method) }
        }
    }

    val bySetting: (FilesItem) -> Unit = { item -> withMethod(item, null) }

    private fun start(item: FilesItem, method: StreamingMethod?) {
        if (controller.dispatch(DownloadsEvent.Start(item.toDownloadRequest(showSubtitles, method)))) onStarted()
    }
}

private suspend fun FilesItem.withDuration(details: suspend (FilesItemId) -> PutioResult<FilesItem>): FilesItem {
    val duration = (details(id) as? PutioResult.Success)?.value?.playback?.durationSeconds ?: return this
    return copy(playback = FilesPlaybackProgress(playback?.startFromSeconds ?: 0.0, duration))
}

private fun FilesItem.toDownloadRequest(showSubtitles: Boolean?, method: StreamingMethod?): DownloadRequest =
    DownloadRequest(
        fileId = id,
        name = name,
        type = type,
        sizeBytes = sizeBytes,
        subtitlesHidden = showSubtitles?.not(),
        startFromSeconds = playback?.startFromSeconds ?: 0.0,
        durationSeconds = playback?.durationSeconds,
        method = method,
    )
