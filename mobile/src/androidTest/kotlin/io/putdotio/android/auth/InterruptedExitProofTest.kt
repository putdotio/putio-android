package io.putdotio.android.auth

import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.os.Process
import android.os.Build
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.downloads.DownloadArtifact
import io.putdotio.android.downloads.DownloadEntry
import io.putdotio.android.downloads.DownloadStatus
import io.putdotio.android.downloads.MobileDownloadCache
import io.putdotio.android.downloads.MobileDownloadStore
import io.putdotio.android.downloads.UserScopedCacheKeys
import io.putdotio.android.downloads.downloadContentId
import io.putdotio.android.files.FilesItemId
import io.putdotio.sdk.files.PutioFileType
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@RunWith(AndroidJUnit4::class)
class InterruptedExitProofTest {
    private val args = InstrumentationRegistry.getArguments()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val downloads by lazy { MobileDownloadCache.get(app) }
    private val fileId = FilesItemId(71)
    private val uri = "https://example.invalid/movies.mp4".toUri()

    @Test
    fun exitAcrossProcesses() = runBlocking {
        val phase = args.getString("putio.exit.phase")
        assumeTrue(phase in listOf("interrupt", "recover", "repeat"))
        assumeTrue(Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE.startsWith("goldfish"))
        val id = UUID.fromString(requireNotNull(args.getString("putio.exit.runId")))
        assertNull(app.getSystemService(ConnectivityManager::class.java).activeNetwork)
        val context = object : ContextWrapper(app) {
            override fun getPackageName() = "${app.packageName}.exit.$id"
            override fun getSharedPreferences(name: String, mode: Int) =
                app.getSharedPreferences("$id.$name", mode)
            override fun getNoBackupFilesDir() = File(app.noBackupFilesDir, id.toString()).apply { mkdirs() }
        }
        val tokens = KeystoreAuthTokenStore(context)
        val pending = KeystoreAuthTokenStore.pendingRevocations(context)
        val exits = StoredMobileExits(context)
        val checkpoint = File(context.noBackupFilesDir, "evicted")
        val gateway = FixtureGateway()
        val controller = MobileAuthController(
            oauthConfiguration = MobileOAuthConfiguration.Configured("9001"),
            exits = exits,
            tokenStore = tokens,
            validatedAccounts = SharedPreferencesValidatedAccountStore(context),
            oauthAttempts = OAuthAttempts(SharedPreferencesPendingOAuthAttemptStore(context)),
            sessionGateway = gateway,
            tokenRevocations = PendingTokenRevocations(
                pending, tokens, { TokenRevocationResult.UNAVAILABLE }, this, listOf(kotlin.time.Duration.ZERO),
            ),
        )
        if (phase == "interrupt") {
            controller.restoreSession()
            assertTrue(controller.completeDeviceLink(grant))
            seed(OWNER)
            seed(OTHER)
            val session = (controller.state.value as MobileAuthState.SignedIn).sessionId
            downloads.cache.addListener(key(OWNER), Interrupt(checkpoint))
            controller.logout(session, removeDownloads = true)
            error("Expected process interruption during cache eviction")
        }
        assertTrue(checkpoint.exists())
        assertEquals(phase == "recover", exits.read()?.removeDownloads == true)
        if (phase == "recover") {
            assertEquals(grant.reveal(), tokens.read()?.reveal())
            assertTrue(MobileDownloadStore.shared(app, OWNER).entries.value.isEmpty())
            assertTrue(downloads.cache.isCached(extraKey(OWNER), 0, BYTES))
        }
        controller.restoreSession()
        assertEquals(MobileAuthState.SignedOut(), controller.state.value)
        assertFalse(gateway.configured)
        assertNull(tokens.read())
        assertNull(exits.read())
        assertEquals(listOf(grant.reveal()), pending.mapNotNull { it.read()?.reveal() })
        assertNull(downloads.downloadManager.downloadIndex.getDownload(downloadContentId(OWNER, fileId)))
        assertTrue(downloads.cache.getCachedSpans(key(OWNER)).isEmpty())
        assertTrue(downloads.cache.getCachedSpans(extraKey(OWNER)).isEmpty())
        assertTrue(downloads.cache.isCached(extraKey(OTHER), 0, BYTES))
        assertTrue(downloads.cache.isCached(key(OTHER), 0, BYTES))
        assertEquals(fileId, MobileDownloadStore.shared(app, OTHER).entries.value.single().fileId)
        assertTrue(downloads.downloadManager.downloadIndex.getDownload(downloadContentId(OTHER, fileId)) != null)
        if (phase == "repeat") {
            gateway.account = OTHER
            assertTrue(controller.completeDeviceLink(checkNotNull(AccessToken.parse("another-synthetic-grant"))))
            val session = (controller.state.value as MobileAuthState.SignedIn).sessionId
            controller.logout(session, removeDownloads = false)
            assertTrue(downloads.cache.isCached(key(OTHER), 0, BYTES))
            assertEquals(fileId, MobileDownloadStore.shared(app, OTHER).entries.value.single().fileId)
        }
    }

    private val extra = "https://example.invalid/orphan.mp4".toUri()
    private fun extraKey(user: Long) = UserScopedCacheKeys(user).buildCacheKey(DataSpec(extra))
    private fun key(user: Long) = UserScopedCacheKeys(user).buildCacheKey(DataSpec(uri))

    private suspend fun seed(user: Long) {
        val entry = DownloadEntry(
            fileId, "Movies", PutioFileType.VIDEO, DownloadArtifact.ORIGINAL, DownloadStatus.Completed(BYTES), 1L,
        )
        MobileDownloadStore.shared(app, user).upsert(entry)
        val source = CacheDataSource.Factory()
            .setCache(downloads.cache)
            .setCacheKeyFactory(UserScopedCacheKeys(user))
            .setUpstreamDataSourceFactory(DataSource.Factory { ByteArrayDataSource(ByteArray(BYTES.toInt())) })
        DataSourceInputStream(source.createDataSource(), DataSpec(uri)).use { it.readBytes() }
        DataSourceInputStream(source.createDataSource(), DataSpec(extra)).use { it.readBytes() }
        assertTrue(downloads.cache.isCached(key(user), 0, BYTES))
        withContext(Dispatchers.Main) {
            val manager = downloads.downloadManager
            manager.addDownload(DownloadRequest.Builder(downloadContentId(user, fileId), uri).build(), 1)
            withTimeout(10_000) { while (!manager.isIdle) delay(50) }
        }
    }

    private class Interrupt(private val checkpoint: File) : Cache.Listener {
        override fun onSpanAdded(cache: Cache, span: CacheSpan) = Unit
        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit
        override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
            checkpoint.createNewFile()
            Process.killProcess(Process.myPid())
        }
    }

    private class FixtureGateway : AuthSessionGateway {
        var configured = false
        var account = OWNER
        override fun buildLoginUrl(redirectUri: String, state: String): String = error("No browser")
        override fun setAccessToken(accessToken: AccessToken) { configured = true }
        override fun clearAccessToken() = Unit
        override suspend fun validateSession() = SessionValidationResult.Valid(
            MobileAccount(account, "Movies", "example@example.invalid"),
        )
    }

    private companion object {
        val grant = checkNotNull(AccessToken.parse("synthetic-exit-grant"))
        const val OWNER = 8900123L
        const val OTHER = 89001234L
        const val BYTES = 4096L
    }
}
