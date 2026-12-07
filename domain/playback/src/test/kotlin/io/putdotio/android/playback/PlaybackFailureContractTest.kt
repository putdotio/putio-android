package io.putdotio.android.playback

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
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
@UnstableApi
class PlaybackFailureContractTest {
    @Test
    fun everyReportStaysInsideTheContractExceptTheKnownDrift() {
        val reports = rescues() + failures() + audioSessionFailures()

        assertEquals(KNOWN_DRIFT, reports.flatMap { PlaybackFailureContract.violations(it.tags) }.toSet())
        assertEquals(
            PlaybackFailureContract.media3ErrorCodes.keys + "none",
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
    fun theContractNamesAMedia3CodeByItsLowercaseConstantWithoutThePrefix() {
        assertEquals(
            MEDIA3_CODE_NAMES,
            PlaybackFailureContract.media3ErrorCodes.filterKeys(MEDIA3_CODE_NAMES::containsKey),
        )
        assertEquals(emptyList<String>(), PlaybackFailureContract.media3ErrorCodes.keys.filterNot(CODE_NAME::matches))
    }

    @Test
    fun everyReportIsNamedAndGroupedByItsOwnTags() {
        (rescues() + failures() + audioSessionFailures()).forEach { report ->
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
        val rescue = checkNotNull(
            playing(PlaybackSourceKind.ORIGINAL)
                .originalFallbackTelemetry(PlaybackFallbackReason.AudioUnsupported, PlaybackPlatform.Tv),
        ).tags
        val decoding = engineError(PlaybackException.ERROR_CODE_DECODING_FAILED).toPlaybackFailure()
        val failure = playing(PlaybackSourceKind.ORIGINAL)
            .playerFailureTelemetry(decoding, PlaybackPlatform.Tv, firstFrameSource = null)
            .tags
        assertEquals(emptySet<String>(), PlaybackFailureContract.violations(rescue))
        assertEquals(emptySet<String>(), PlaybackFailureContract.violations(failure))

        OUTSIDE_THE_CONTRACT.forEach { (tag, value) ->
            assertEquals(setOf("$tag=$value"), PlaybackFailureContract.violations(rescue + (tag to value)))
        }
        ENGINE_VALUES_OUTSIDE_THE_CONTRACT.forEach { (tag, value) ->
            assertEquals(setOf("$tag=$value"), PlaybackFailureContract.violations(failure + (tag to value)))
        }
        assertEquals(setOf("surface=tv"), PlaybackFailureContract.violations(rescue + ("surface" to "tv")))
        assertEquals(setOf("file_id is missing"), PlaybackFailureContract.violations(rescue - "file_id"))
    }

    @Test
    fun aTagThatContradictsTheOutcomeIsAViolation() {
        val rescue = checkNotNull(
            playing(PlaybackSourceKind.ORIGINAL)
                .originalFallbackTelemetry(PlaybackFallbackReason.DecoderError, PlaybackPlatform.Mobile),
        ).tags

        CONTRADICTS_A_RESCUE.forEach { (tag, value) ->
            assertEquals(setOf("$tag=$value on rescued"), PlaybackFailureContract.violations(rescue + (tag to value)))
        }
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

    private fun audioSessionFailures(): List<TelemetryFailure> =
        audioSessions().flatMap { session ->
            PlaybackPlatform.entries.flatMap { platform ->
                engineErrors().flatMap { error ->
                    listOf(true, false).map {
                        session.playerFailureTelemetry(error, PlaybackMediaType.AUDIO, platform, started = it)
                    }
                }
            }
        }

    private fun audioSessions(): List<AudioItemPlayer> =
        listOf(AudioItemPlayer(null)) +
            PlaybackSourceKind.entries.flatMap { kind ->
                listOf(false, true).map { offline ->
                    AudioItemPlayer(source(kind, Video).toMediaItem(TITLE, PlaybackMediaType.AUDIO, offline))
                }
            }

    private fun engineErrors(): List<PlaybackException> =
        PlaybackFailureContract.media3ErrorCodes.values.map { engineError(it) } +
            HTTP_STATUSES.map { engineError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, it) }

    private fun playbackFailures(): List<PlaybackFailure> =
        engineErrors().map { it.toPlaybackFailure() } +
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
            content = PlaybackContent.Ready(source(kind, target, mediaInfo), offline = offline),
            nextRequestValue = 2L,
        )

    private fun source(kind: PlaybackSourceKind, target: PlaybackTarget, mediaInfo: PutioMediaInfo? = null) =
        PlaybackSource(
            target.fileId.value,
            kind,
            PutioCredentialUrl.of(SIGNED_URL),
            0.0,
            PlaybackSubtitles.Embedded,
            mediaInfo = mediaInfo,
        )

    private companion object {
        const val TITLE = "Synthetic Feature Title"
        const val SIGNED_URL =
            "https://media.example.invalid/hls/Synthetic.Feature.mkv/master.m3u8?oauth_token=synthetic-token"
        val Video = PlaybackTarget(FilesItemId(42L), TITLE)
        val KNOWN_DRIFT = setOf("rescue_reason=codec_unmapped", "engine_error_category=other")
        val MEDIA3_CODE_NAMES =
            mapOf(
                "unspecified" to 1000,
                "io_bad_http_status" to 2004,
                "decoding_failed" to 4003,
                "disconnected" to -100,
            )
        val CODE_NAME = Regex("[a-z][a-z0-9_]*")
        val HTTP_STATUSES = listOf(400, 401, 402, 403, 404, 408, 410, 416, 429, 500, 503)
        val OUTSIDE_THE_CONTRACT = listOf(
            "rescue_reason" to "codec_unmapped",
            "rescue_to" to "original",
            "failure_mode" to "source",
            "source_kind" to "direct",
            "platform" to "android_phone",
            "video_resolution" to "4k",
        )
        val ENGINE_VALUES_OUTSIDE_THE_CONTRACT = listOf(
            "engine_error_domain" to "media3",
            "engine_error_category" to "unknown",
            "engine_error_category" to "other",
            "engine_error_code" to "unknown",
            "engine_error_code" to "ERROR_CODE_DECODING_FAILED",
            "source_request_status" to "timeout",
            "source_request_status" to "600",
        )
        val CONTRADICTS_A_RESCUE = listOf(
            "rescue_to" to "none",
            "playback_terminal" to "true",
            "engine_error_category" to "decoding",
            "engine_error_code" to "decoding_failed",
            "source_request_status" to "404",
            "source_request_status" to "unknown",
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

@UnstableApi
private class AudioItemPlayer(item: MediaItem?) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val state = State.Builder()
        .setPlaylist(listOfNotNull(item).map { MediaItemData.Builder(Any()).setMediaItem(it).build() })
        .build()

    override fun getState(): State = state
}
