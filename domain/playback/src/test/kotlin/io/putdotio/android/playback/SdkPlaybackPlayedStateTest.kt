package io.putdotio.android.playback

import io.putdotio.android.files.FilesItemId
import io.putdotio.sdk.account.AccountDisk
import io.putdotio.sdk.account.AccountDownloadToken
import io.putdotio.sdk.account.AccountInfo
import io.putdotio.sdk.account.AccountSettings
import io.putdotio.sdk.files.PlaybackPreference
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.sdk.files.PlaybackSubtitles
import io.putdotio.sdk.files.PutioCredentialUrl
import io.putdotio.sdk.files.PutioMediaFormat
import io.putdotio.sdk.files.PutioMediaInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CancellationException

class SdkPlaybackPlayedStateTest {
    @Test
    fun theProbedDurationSkipsTheFolderListing() =
        runBlocking {
            val repository = SdkPlaybackRepository(
                playbackPreference = { PlaybackPreference.HLS },
                loadAccount = { account(downloadToken = Token, useStartFrom = true) },
                resolvePlayback = {
                    io.putdotio.sdk.files.PlaybackResolution.Ready(
                        playbackSource().copy(
                            mediaInfo = PutioMediaInfo(format = PutioMediaFormat(duration = 60.019)),
                        ),
                    )
                },
                files = PlaybackFiles(
                    loadDuration = { throw AssertionError("The probed duration needs no lookup") },
                ),
            )

            val resolved = repository.resolve(Target) as PlaybackRepositoryResult.Success

            assertEquals(60.019, (resolved.value as PlaybackResolution.Ready).durationSeconds)
        }

    @Test
    fun aMissingDurationIsLoadedAndAPositionPastTheThresholdOpensAsPlayed() =
        runBlocking {
            val loaded = mutableListOf<Long>()
            val marked = mutableListOf<Long>()
            fun repository(startFrom: Double, useStartFrom: Boolean = true) = SdkPlaybackRepository(
                playbackPreference = { PlaybackPreference.HLS },
                loadAccount = { account(downloadToken = Token, useStartFrom = useStartFrom) },
                resolvePlayback = {
                    io.putdotio.sdk.files.PlaybackResolution.Ready(playbackSource().copy(startFromSeconds = startFrom))
                },
                files = PlaybackFiles(
                    loadDuration = {
                        loaded += it
                        1_000.0
                    },
                    markPlayed = { marked += it },
                ),
            )
            fun ready(result: PlaybackRepositoryResult<PlaybackResolution>) =
                (result as PlaybackRepositoryResult.Success).value as PlaybackResolution.Ready

            val past = ready(repository(950.0).resolve(Target))
            assertEquals(1_000.0, past.durationSeconds)
            assertEquals(0.0, past.source.startFromSeconds, 0.0)
            assertTrue(past.playedAtOpen)
            assertEquals(listOf(42L), marked)

            val played = ready(repository(1.0).resolve(Target))
            assertEquals(0.0, played.source.startFromSeconds, 0.0)
            assertTrue(played.playedAtOpen)
            assertEquals(listOf(42L), marked)

            val partway = ready(repository(400.0).resolve(Target))
            assertEquals(400.0, partway.source.startFromSeconds, 0.0)
            assertFalse(partway.playedAtOpen)

            val known = ready(repository(950.0).resolve(Target.copy(durationSeconds = 2_000.0)))
            assertNull(known.durationSeconds)
            assertEquals(950.0, known.source.startFromSeconds, 0.0)
            assertEquals(listOf(42L, 42L, 42L), loaded)
        }

    @Test
    fun aFailedDurationLookupStillResolvesAndCancellationPropagates() {
        fun repository(lookupFailure: Exception) = SdkPlaybackRepository(
            playbackPreference = { PlaybackPreference.HLS },
            loadAccount = { account(downloadToken = Token, useStartFrom = true) },
            resolvePlayback = {
                io.putdotio.sdk.files.PlaybackResolution.Ready(playbackSource().copy(startFromSeconds = 1_255.0))
            },
            files = PlaybackFiles(loadDuration = { throw lookupFailure }),
        )
        val failed = runBlocking { repository(IllegalStateException("listing failed")).resolve(Target) }
        val ready = (failed as PlaybackRepositoryResult.Success).value as PlaybackResolution.Ready
        assertEquals(1_255.0, ready.source.startFromSeconds, 0.0)
        assertNull(ready.durationSeconds)

        val cancellation = CancellationException("route closed")
        try {
            runBlocking { repository(cancellation).resolve(Target) }
            fail("Expected cancellation")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
    }

    private fun account(downloadToken: AccountDownloadToken?, useStartFrom: Boolean): AccountInfo =
        AccountInfo(
            userId = 1L,
            username = "test",
            mail = "test@example.com",
            avatarUrl = "https://example.com/avatar.png",
            disk = AccountDisk(available = 1L, size = 2L, used = 1L),
            settings = AccountSettings(sortBy = "NAME_ASC", useStartFrom = useStartFrom),
            accountStatus = "active",
            downloadToken = downloadToken,
        )

    private fun playbackSource(): PlaybackSource =
        PlaybackSource(
            fileId = Target.fileId.value,
            kind = PlaybackSourceKind.HLS,
            url = PutioCredentialUrl.of("https://api.put.io/v2/files/42/hls/media.m3u8?token=secret"),
            startFromSeconds = 12.0,
            subtitles = PlaybackSubtitles.Embedded,
        )

    private companion object {
        val Target = PlaybackTarget(FilesItemId(42L), "episode.mkv")
        val Token = AccountDownloadToken("download-secret")
    }
}
