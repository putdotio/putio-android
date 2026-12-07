package io.putdotio.android.playback

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.PutioFailure
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.telemetry.TelemetryFailure
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.sdk.files.PlaybackSubtitles
import io.putdotio.sdk.files.PutioCredentialUrl
import io.putdotio.sdk.files.PutioMediaFormat
import io.putdotio.sdk.files.PutioMediaInfo
import io.putdotio.sdk.files.PutioMediaStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlaybackFailureContractTest {
    @Test
    fun everyReportStaysInsideTheContractExceptTheReasonAwaitingADecision() {
        val reports = rescues() + failures()

        assertEquals(
            AWAITING_CONTRACT_DECISION,
            reports.flatMap { PlaybackFailureContract.violations(it.tags) }.toSet(),
        )
        assertEquals(
            PlaybackFailureContract.media3ErrorCodeNames + "none",
            reports.map { it.tags["engine_error_code"] }.toSet(),
        )
        assertEquals(
            HTTP_STATUSES.map(Int::toString) + "none",
            reports.mapNotNull { it.tags["source_request_status"] }.distinct().sorted(),
        )
        assertEquals(
            PlaybackFallbackReason.entries.size - 2,
            (reports.map { it.tags["rescue_reason"] }.toSet() - "none").size,
        )
    }

    @Test
    fun everyReportIsNamedAndGroupedByItsOwnTags() {
        (rescues() + failures()).forEach { report ->
            val tags = report.tags
            val outcome = tags["playback_outcome"]
            val reason = if (outcome == "rescued") tags["rescue_reason"] else tags["failure_mode"]
            assertEquals("playback $outcome: $reason", report.shared?.message)
            assertEquals(
                listOf(tags["platform"], outcome, reason, tags["engine_error_code"]),
                report.shared?.fingerprint,
            )
        }
    }

    @Test
    fun aRescueSendsNoneForItsEngineAndRequestTags() {
        val rescues = rescues()

        assertTrue(rescues.isNotEmpty())
        rescues.forEach { rescue ->
            assertEquals("none", rescue.tags["engine_error_category"])
            assertEquals("none", rescue.tags["engine_error_code"])
            assertEquals("none", rescue.tags["source_request_status"])
        }
    }

    @Test
    fun aValueOutsideTheContractIsAViolation() {
        val report = checkNotNull(
            playing(PlaybackSourceKind.ORIGINAL)
                .originalFallbackTelemetry(PlaybackFallbackReason.AudioUnsupported, PlaybackPlatform.Tv),
        ).tags
        assertEquals(emptySet<String>(), PlaybackFailureContract.violations(report))

        OUTSIDE_THE_CONTRACT.forEach { (tag, value) ->
            assertEquals(setOf("$tag=$value"), PlaybackFailureContract.violations(report + (tag to value)))
        }
        assertEquals(setOf("surface=tv"), PlaybackFailureContract.violations(report + ("surface" to "tv")))
        assertEquals(
            setOf("rescue_to=none on rescued"),
            PlaybackFailureContract.violations(report + ("rescue_to" to "none")),
        )
        assertEquals(
            setOf("playback_terminal=true on rescued"),
            PlaybackFailureContract.violations(report + ("playback_terminal" to "true")),
        )
        assertEquals(setOf("file_id is missing"), PlaybackFailureContract.violations(report - "file_id"))
    }

    private fun rescues(): List<TelemetryFailure> =
        states().flatMap { state ->
            PlaybackPlatform.entries.flatMap { platform ->
                PlaybackFallbackReason.entries.mapNotNull { state.originalFallbackTelemetry(it, platform) }
            }
        }

    private fun failures(): List<TelemetryFailure> =
        states().flatMap { state ->
            PlaybackPlatform.entries.flatMap { platform ->
                playbackFailures().flatMap { failure ->
                    listOf(state.readySource, null).map { state.playerFailureTelemetry(failure, platform, it) }
                }
            }
        }

    private fun playbackFailures(): List<PlaybackFailure> =
        PlaybackFailureContract.media3ErrorCodes.map { engineError(it).toPlaybackFailure() } +
            HTTP_STATUSES.map { engineError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, it).toPlaybackFailure() } +
            listOf(
                PlaybackFailure.MediaUnsupported(IOException(SIGNED_URL)),
                PlaybackFailure.MediaCredentialUnavailable(IOException(SIGNED_URL)),
                PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IOException(SIGNED_URL))),
                PlaybackFailure.Putio(PutioFailure.Unexpected(IOException(SIGNED_URL))),
            )

    private fun engineError(code: Int, status: Int? = null): PlaybackException {
        val cause = if (status == null) {
            IOException(SIGNED_URL)
        } else {
            HttpDataSource.InvalidResponseCodeException(
                status, TITLE, null, emptyMap(), DataSpec(Uri.parse(SIGNED_URL)), ByteArray(0),
            )
        }
        return PlaybackException(TITLE, cause, code)
    }

    private fun states(): List<PlaybackState> =
        listOf(playbackState(Video, PlaybackContent.Loading(PlaybackRequestId(1L)), nextRequestValue = 2L)) +
            PlaybackSourceKind.entries.flatMap { kind ->
                listOf(null, UNPROBED, HEVC_MAIN_10, AUDIO_ONLY).flatMap { mediaInfo ->
                    listOf(
                        playing(kind, mediaInfo),
                        playing(kind, mediaInfo, offline = true),
                        playing(kind, mediaInfo, target = Video.copy(method = StreamingMethod.File)),
                        playing(kind, mediaInfo, target = Video.copy(mediaType = PlaybackMediaType.AUDIO)),
                    )
                }
            }

    private fun playing(
        kind: PlaybackSourceKind,
        mediaInfo: PutioMediaInfo? = null,
        offline: Boolean = false,
        target: PlaybackTarget = Video,
    ) =
        playbackState(
            target = target,
            content = PlaybackContent.Ready(
                PlaybackSource(
                    target.fileId.value,
                    kind,
                    PutioCredentialUrl.of(SIGNED_URL),
                    0.0,
                    PlaybackSubtitles.Embedded,
                    mediaInfo = mediaInfo,
                ),
                offline = offline,
            ),
            nextRequestValue = 2L,
        )

    private companion object {
        const val TITLE = "Synthetic Feature Title"
        const val SIGNED_URL =
            "https://media.example.invalid/hls/Synthetic.Feature.mkv/master.m3u8?oauth_token=synthetic-token"
        val Video = PlaybackTarget(FilesItemId(42L), TITLE)
        val AWAITING_CONTRACT_DECISION = setOf("rescue_reason=codec_unmapped")
        val HTTP_STATUSES = listOf(400, 401, 402, 403, 404, 408, 410, 416, 429, 500, 503)
        val OUTSIDE_THE_CONTRACT = listOf(
            "engine_error_category" to "unknown",
            "engine_error_category" to "other",
            "engine_error_code" to "unknown",
            "source_request_status" to "unknown",
            "rescue_reason" to "codec_unmapped",
            "rescue_to" to "original",
            "failure_mode" to "source",
            "source_kind" to "direct",
            "platform" to "android_phone",
            "video_resolution" to "4k",
        )
        val UNPROBED = PutioMediaInfo(mimeType = null, format = null, streams = emptyList())
        val AUDIO_ONLY = PutioMediaInfo(
            mimeType = "audio/ogg",
            format = PutioMediaFormat(name = "ogg"),
            streams = listOf(PutioMediaStream(codecType = "audio", codecName = "vorbis", channels = 2)),
        )
        val HEVC_MAIN_10 = PutioMediaInfo(
            mimeType = "video/x-matroska",
            format = PutioMediaFormat(name = "matroska,webm"),
            streams = listOf(
                PutioMediaStream(
                    codecType = "video",
                    codecName = "hevc",
                    width = 3840,
                    height = 2160,
                    profile = "Main 10",
                    level = 150,
                    bitDepth = 10,
                    isHdr = true,
                ),
                PutioMediaStream(codecType = "audio", codecName = "eac3", channels = 6, isDefault = true),
            ),
        )
    }
}
