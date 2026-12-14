package io.putdotio.android.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.PutioFailure
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.telemetry.TelemetrySeverity
import io.putdotio.sdk.files.PlaybackConversionState
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.sdk.files.PlaybackSubtitles
import io.putdotio.sdk.files.PutioCredentialUrl
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlaybackOriginalFallbackTest {
    @Test
    fun aRejectedOriginalResolvesConvertedFromWhereItStood() {
        val rejected = PlaybackReducer.reduce(
            ready(source(PlaybackSourceKind.ORIGINAL)),
            PlaybackEvent.OriginalRejected(PlaybackFallbackReason.VideoUnsupported, 61_000L),
        )

        assertEquals(PlaybackContent.Loading(PlaybackRequestId(2L)), rejected.state.content)
        assertEquals(PlaybackEffect.Resolve(Video, PlaybackRequestId(2L), convertedOnly = true), rejected.effect)
        assertEquals(61_000L, rejected.state.resumePositionMillis)
        val converted = PlaybackReducer.reduce(
            rejected.state,
            PlaybackEvent.ResolveSucceeded(
                PlaybackRequestId(2L),
                PlaybackResolution.Ready(source(PlaybackSourceKind.HLS), useStartFrom = true),
            ),
        )
        assertEquals(
            PlaybackContent.Ready(source(PlaybackSourceKind.HLS), useStartFrom = true),
            converted.state.content,
        )
        assertEquals(61_000L, converted.state.resumePositionMillis)
    }

    @Test
    fun convertedStaysStickyThroughConversionAndRetryUntilAnotherFile() {
        val rejected = PlaybackReducer.reduce(
            ready(source(PlaybackSourceKind.ORIGINAL)),
            PlaybackEvent.OriginalRejected(PlaybackFallbackReason.DecoderError, 5_000L),
        ).state
        val converting = PlaybackReducer.reduce(
            rejected,
            PlaybackEvent.ResolveSucceeded(
                PlaybackRequestId(2L),
                PlaybackResolution.Conversion(PlaybackConversionState.NotAvailable),
            ),
        )
        assertEquals(
            PlaybackEffect.StartConversion(Video, PlaybackRequestId(3L), convertedOnly = true),
            converting.effect,
        )
        val failed = PlaybackReducer.reduce(
            converting.state,
            PlaybackEvent.ResolveFailed(PlaybackRequestId(3L), Unavailable),
        )
        val retried = PlaybackReducer.reduce(failed.state, PlaybackEvent.Retry)
        assertEquals(PlaybackEffect.Resolve(Video, PlaybackRequestId(4L), convertedOnly = true), retried.effect)
        val playing = PlaybackReducer.reduce(
            retried.state,
            PlaybackEvent.ResolveSucceeded(
                PlaybackRequestId(4L),
                PlaybackResolution.Ready(source(PlaybackSourceKind.HLS)),
            ),
        )

        val next = PlaybackTarget(FilesItemId(43L), "next.mkv")
        val chosen = PlaybackReducer.reduce(playing.state, PlaybackEvent.NextChosen(next))
        assertEquals(PlaybackEffect.Resolve(next, PlaybackRequestId(5L)), chosen.effect)
    }

    @Test
    fun downloadsConvertedStreamsAndAudioIgnoreTheRejection() {
        val rejection = PlaybackEvent.OriginalRejected(PlaybackFallbackReason.VideoUnsupported, 1_000L)
        val audio = PlaybackTarget(FilesItemId(42L), "track.flac", PlaybackMediaType.AUDIO)
        listOf(
            ready(source(PlaybackSourceKind.ORIGINAL), offline = true),
            ready(source(PlaybackSourceKind.HLS)),
            ready(source(PlaybackSourceKind.MP4)),
            ready(source(PlaybackSourceKind.ORIGINAL), target = audio),
        ).forEach { state ->
            val transition = PlaybackReducer.reduce(state, rejection)
            assertFalse(transition.consumed)
            assertEquals(state, transition.state)
            assertNull(transition.effect)
        }
    }

    @Test
    fun aFailureAfterTheFirstFrameStillFails() {
        val failed = PlaybackReducer.reduce(
            ready(source(PlaybackSourceKind.ORIGINAL)),
            PlaybackEvent.PlayerFailed(Unavailable, 90_000L),
        )

        assertEquals(PlaybackContent.Failed(Unavailable), failed.state.content)
        assertFalse(
            PlaybackReducer.reduce(
                failed.state,
                PlaybackEvent.OriginalRejected(PlaybackFallbackReason.DecoderError, 90_000L),
            ).consumed,
        )
        assertEquals(
            PlaybackEffect.Resolve(Video, PlaybackRequestId(2L)),
            PlaybackReducer.reduce(failed.state, PlaybackEvent.Retry).effect,
        )
    }

    @Test
    fun theControllerResolvesConvertedOnlyAfterARejection() = runBlocking {
        val asked = mutableListOf<Boolean>()
        val repository = object : PlaybackRepository {

            override suspend fun resolve(
                target: PlaybackTarget,
                convertedOnly: Boolean,
            ): PlaybackRepositoryResult<PlaybackResolution> {
                asked += convertedOnly
                val kind = if (convertedOnly) PlaybackSourceKind.HLS else PlaybackSourceKind.ORIGINAL
                return PlaybackRepositoryResult.Success(PlaybackResolution.Ready(source(kind)))
            }

            override suspend fun findNextVideo(target: PlaybackTarget): PlaybackNextResult = error("Not expected")
        }
        val controller = PlaybackController(Video, repository, this)
        try {
            withTimeout(TIMEOUT_MILLIS) { controller.state.first { it.content.kind() == PlaybackSourceKind.ORIGINAL } }
            assertTrue(
                controller.dispatch(PlaybackEvent.OriginalRejected(PlaybackFallbackReason.AudioUnsupported, 7_000L)),
            )
            withTimeout(TIMEOUT_MILLIS) { controller.state.first { it.content.kind() == PlaybackSourceKind.HLS } }
            assertEquals(listOf(false, true), asked)
        } finally {
            controller.close()
        }
    }

    @Test
    fun theVerdictFallsBackWhenNoVideoOrNoAudioTrackDecodes() {
        val video = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).build())
        val audio = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).build())
        val otherAudio = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build())

        assertEquals(
            PlaybackFallbackReason.VideoUnsupported,
            directPlayVerdict(tracks(video to C.FORMAT_UNSUPPORTED_SUBTYPE, audio to C.FORMAT_HANDLED)),
        )
        assertEquals(
            PlaybackFallbackReason.AudioUnsupported,
            directPlayVerdict(tracks(video to C.FORMAT_HANDLED, audio to C.FORMAT_UNSUPPORTED_TYPE)),
        )
        assertEquals(
            PlaybackFallbackReason.VideoUnsupported,
            directPlayVerdict(tracks(video to C.FORMAT_EXCEEDS_CAPABILITIES)),
        )
        assertNull(
            directPlayVerdict(
                tracks(video to C.FORMAT_HANDLED, audio to C.FORMAT_UNSUPPORTED_TYPE, otherAudio to C.FORMAT_HANDLED),
            ),
        )
        assertNull(directPlayVerdict(tracks(video to C.FORMAT_HANDLED)))
        assertNull(directPlayVerdict(tracks(audio to C.FORMAT_UNSUPPORTED_TYPE)))
        assertNull(directPlayVerdict(Tracks.EMPTY))
    }

    @Test
    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    fun onlyParsingDecodingAndRefusedRequestFailuresRejectTheOriginal() {
        fun reason(code: Int) = PlaybackException("synthetic", null, code).originalRejection()
        fun rendererReason(mimeType: String) =
            ExoPlaybackException.createForRenderer(
                IllegalStateException("synthetic"),
                "renderer",
                0,
                Format.Builder().setSampleMimeType(mimeType).build(),
                C.FORMAT_UNSUPPORTED_SUBTYPE,
                null,
                false,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            ).originalRejection()

        assertEquals(
            PlaybackFallbackReason.ContainerUnsupported,
            reason(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED),
        )
        assertEquals(
            PlaybackFallbackReason.ContainerUnsupported,
            reason(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED),
        )
        assertEquals(PlaybackFallbackReason.DecoderError, reason(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(
            PlaybackFallbackReason.DecoderError,
            reason(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED),
        )
        assertEquals(PlaybackFallbackReason.VideoUnsupported, rendererReason(MimeTypes.VIDEO_H265))
        assertEquals(PlaybackFallbackReason.AudioUnsupported, rendererReason(MimeTypes.AUDIO_TRUEHD))
        assertEquals(
            PlaybackFallbackReason.AudioUnsupported,
            reason(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED),
        )
        assertEquals(
            PlaybackFallbackReason.AudioUnsupported,
            reason(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED),
        )
        assertNull(reason(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertNull(reason(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(PlaybackFallbackReason.ContainerUnsupported, statusReason(HttpURLConnection.HTTP_BAD_REQUEST))
        assertEquals(
            PlaybackFallbackReason.ContainerUnsupported,
            PlaybackException(
                "synthetic",
                IOException("Response code: 400"),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            ).originalRejection(),
        )
        listOf(
            HttpURLConnection.HTTP_UNAUTHORIZED,
            HttpURLConnection.HTTP_FORBIDDEN,
            HttpURLConnection.HTTP_NOT_FOUND,
            HttpURLConnection.HTTP_INTERNAL_ERROR,
        ).forEach { assertNull("$it", statusReason(it)) }
        assertNull(reason(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED))
    }

    @Test
    fun aReceiverAlwaysGetsStandardWhateverThePlayAskedFor() {
        listOf(null, StreamingMethod.File, StreamingMethod.Hls).forEach { method ->
            val directPlay = PlaybackState(
                target = Video.copy(method = method),
                content = PlaybackContent.Ready(source(PlaybackSourceKind.ORIGINAL)),
                nextRequestValue = 2L,
            )

            val rejected = PlaybackReducer.reduce(
                directPlay,
                PlaybackEvent.OriginalRejected(PlaybackFallbackReason.CastReceiver, 5_000L),
            )

            val standard = Video.copy(method = StreamingMethod.Hls)
            assertEquals(PlaybackEffect.Resolve(standard, PlaybackRequestId(2L), convertedOnly = true), rejected.effect)
            assertEquals(standard, rejected.state.target)
        }
    }

    @Test
    fun theEndOfACastOpensTheOriginalAsItWasPickedFromWhereverTheConversionStood() {
        val picked = Video.copy(method = StreamingMethod.File)
        val playing = ready(source(PlaybackSourceKind.ORIGINAL), target = picked)
        val cast = PlaybackReducer.reduce(playing, rejectedBy(PlaybackFallbackReason.CastReceiver))
        val queued = PlaybackResolution.Conversion(PlaybackConversionState.Queued)
        val converting = PlaybackReducer.reduce(cast.state, resolved(queued)).state
        assertTrue(converting.convertedForCast)

        val ended = PlaybackReducer.reduce(converting, PlaybackEvent.CastEnded)

        assertEquals(PlaybackEffect.Resolve(picked, PlaybackRequestId(3L)), ended.effect)
        assertEquals(picked, ended.state.target)
        assertFalse(ended.state.convertedForCast)
        assertFalse(PlaybackReducer.reduce(ended.state, PlaybackEvent.CastEnded).consumed)
    }

    @Test
    fun aViewersSwitchOrAnotherFileIsNoCastToUndo() {
        val playing = ready(source(PlaybackSourceKind.ORIGINAL))
        val switched = PlaybackReducer.reduce(playing, rejectedBy(PlaybackFallbackReason.UserSwitched))
        val cast = PlaybackReducer.reduce(playing, rejectedBy(PlaybackFallbackReason.CastReceiver))
        val standard = PlaybackResolution.Ready(source(PlaybackSourceKind.HLS))
        val casting = PlaybackReducer.reduce(cast.state, resolved(standard))
        val next = PlaybackReducer.reduce(
            casting.state,
            PlaybackEvent.NextChosen(PlaybackTarget(FilesItemId(43L), "next.mkv")),
        )

        assertFalse(PlaybackReducer.reduce(switched.state, PlaybackEvent.CastEnded).consumed)
        assertFalse(next.state.convertedForCast)
        assertFalse(PlaybackReducer.reduce(next.state, PlaybackEvent.CastEnded).consumed)
    }

    @Test
    fun aDownloadedOriginalConvertsForAReceiver() {
        val rejected = PlaybackReducer.reduce(
            ready(source(PlaybackSourceKind.ORIGINAL), offline = true),
            rejectedBy(PlaybackFallbackReason.CastReceiver),
        )

        val standard = Video.copy(method = StreamingMethod.Hls)
        assertEquals(PlaybackEffect.Resolve(standard, PlaybackRequestId(2L), convertedOnly = true), rejected.effect)
    }

    @Test
    fun castingAfterALocalRetryStreamsForTheReceiverThenReturnsToTheDownload() {
        val local = Video.copy(sourcePolicy = PlaybackSourcePolicy.DownloadOnly)
        val playing = ready(source(PlaybackSourceKind.ORIGINAL), offline = true, target = local)
        val cast = PlaybackReducer.reduce(playing, rejectedBy(PlaybackFallbackReason.CastReceiver))
        val receiver = Video.copy(method = StreamingMethod.Hls, sourcePolicy = PlaybackSourcePolicy.StreamOnly)
        assertEquals(PlaybackEffect.Resolve(receiver, PlaybackRequestId(2L), convertedOnly = true), cast.effect)
        val restored = PlaybackReducer.reduce(cast.state, PlaybackEvent.CastEnded)
        assertEquals(PlaybackEffect.Resolve(local, PlaybackRequestId(3L)), restored.effect)
    }

    private fun rejectedBy(reason: PlaybackFallbackReason) = PlaybackEvent.OriginalRejected(reason, 1_000L)

    private fun resolved(resolution: PlaybackResolution) =
        PlaybackEvent.ResolveSucceeded(PlaybackRequestId(2L), resolution)

    @Test
    fun aViewersOwnSwitchAndCastsStandardReportNothingAndEveryRescueIsAWarningWithTheContractsCode() {
        val state = ready(source(PlaybackSourceKind.ORIGINAL))
        val expected = setOf(PlaybackFallbackReason.UserSwitched, PlaybackFallbackReason.CastReceiver)
        val contractCodes = mapOf(
            PlaybackFallbackReason.PlaybackIssue to "playback_issue",
            PlaybackFallbackReason.NoMediaInfo to "not_ready",
            PlaybackFallbackReason.VideoUnsupported to "video_unsupported",
            PlaybackFallbackReason.AudioUnsupported to "audio_unsupported",
            PlaybackFallbackReason.ContainerUnsupported to "container_unsupported",
            PlaybackFallbackReason.DecoderError to "decoder_error",
        )

        expected.forEach { assertNull(state.originalFallbackTelemetry(it, PlaybackPlatform.Mobile)) }
        assertEquals(PlaybackFallbackReason.entries.toSet() - expected, contractCodes.keys)
        contractCodes.forEach { (reason, code) ->
            val telemetry = checkNotNull(state.originalFallbackTelemetry(reason, PlaybackPlatform.Mobile))
            assertEquals(TelemetrySeverity.Warning, telemetry.severity)
            assertEquals("playback rescued: $code", telemetry.shared?.message)
            assertEquals(code, telemetry.tags["rescue_reason"])
        }
    }

    @Test
    fun aRescueIsTheSameReportAsANonTerminalOutcome() {
        val state = ready(source(PlaybackSourceKind.ORIGINAL))
        val telemetry = checkNotNull(
            state.originalFallbackTelemetry(PlaybackFallbackReason.AudioUnsupported, PlaybackPlatform.Tv),
        )

        assertEquals("playback rescued: audio_unsupported", telemetry.shared?.message)
        assertEquals(listOf("android_tv", "rescued", "audio_unsupported", "none"), telemetry.shared?.fingerprint)
        assertEquals(TelemetrySeverity.Warning, telemetry.severity)
        assertEquals(
            mapOf(
                "telemetry_event" to "playback_failure",
                "schema_version" to "2",
                "platform" to "android_tv",
                "player" to "media3",
                "playback_outcome" to "rescued",
                "playback_terminal" to "false",
                "playback_started" to "false",
                "failure_mode" to "unsupported_source",
                "streaming_method" to "file",
                "source_kind" to "original",
                "device_check" to "pass",
                "rescue_reason" to "audio_unsupported",
                "rescue_to" to "converted",
                "engine_error_domain" to "none",
                "engine_error_category" to "none",
                "engine_error_code" to "none",
                "source_request_status" to "none",
                "file_id" to "42",
                "container_family" to "unknown",
                "video_codec" to "unknown",
                "video_profile" to "unknown",
                "video_level" to "unknown",
                "video_bit_depth" to "unknown",
                "video_resolution" to "unknown",
                "video_hdr" to "unknown",
                "audio_codec" to "unknown",
                "audio_channels" to "unknown",
            ),
            telemetry.tags,
        )
        val failure = PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IOException("synthetic")))
        fun kind(kind: PlaybackSourceKind) =
            ready(source(kind)).playerFailureTelemetry(failure, PlaybackPlatform.Tv, null).tags["source_kind"]
        assertEquals("original", kind(PlaybackSourceKind.ORIGINAL))
        assertEquals("converted", kind(PlaybackSourceKind.MP4))
    }

    @Test
    fun aReceiverNeverGetsAnOriginalVideo() {
        val original = source(PlaybackSourceKind.ORIGINAL)
        val audio = PlaybackTarget(FilesItemId(42L), "track.flac", PlaybackMediaType.AUDIO)

        assertNull(original.toCastMedia(Video, "download-secret"))
        assertEquals("audio/flac", original.toCastMedia(audio, "download-secret")?.contentType)
        assertEquals("video/mp4", source(PlaybackSourceKind.MP4).toCastMedia(Video, "download-secret")?.contentType)
    }

    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    private fun statusReason(status: Int): PlaybackFallbackReason? =
        ExoPlaybackException.createForSource(
            HttpDataSource.InvalidResponseCodeException(
                status,
                null,
                null,
                emptyMap(),
                DataSpec(Uri.parse("https://api.put.io/v2/files/42/hls/media.m3u8?original=1")),
                ByteArray(0),
            ),
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        ).originalRejection()

    private fun ready(
        source: PlaybackSource,
        offline: Boolean = false,
        target: PlaybackTarget = Video,
    ): PlaybackState =
        playbackState(
            target = target,
            content = PlaybackContent.Ready(source, offline = offline),
            nextRequestValue = 2L,
        )

    private fun source(kind: PlaybackSourceKind): PlaybackSource =
        PlaybackSource(
            fileId = Video.fileId.value,
            kind = kind,
            url = PutioCredentialUrl.of("https://api.put.io/v2/files/42/stream?oauth_token=secret"),
            startFromSeconds = 12.0,
            subtitles = PlaybackSubtitles.None,
        )

    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    private fun tracks(vararg groups: Pair<TrackGroup, Int>): Tracks =
        Tracks(
            groups.map { (group, support) ->
                Tracks.Group(group, false, intArrayOf(support), booleanArrayOf(false))
            },
        )

    private fun PlaybackContent.kind(): PlaybackSourceKind? = (this as? PlaybackContent.Ready)?.source?.kind

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
        val Video = PlaybackTarget(FilesItemId(42L), "episode.mkv")
        val Unavailable = PlaybackFailure.Putio(PutioFailure.Unexpected(IllegalStateException("gone")))
    }
}
