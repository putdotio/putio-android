package io.putdotio.android.playback

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.playback.PlaybackFallbackReason.AudioUnsupported
import io.putdotio.android.playback.PlaybackFallbackReason.ContainerUnsupported
import io.putdotio.android.playback.PlaybackFallbackReason.NoMediaInfo
import io.putdotio.android.playback.PlaybackFallbackReason.PlaybackIssue
import io.putdotio.android.playback.PlaybackFallbackReason.VideoUnsupported
import io.putdotio.sdk.files.PutioMediaFormat
import io.putdotio.sdk.files.PutioMediaInfo
import io.putdotio.sdk.files.PutioMediaStream
import io.putdotio.sdk.files.PutioPlaybackIssue
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class OriginalPlaybackDecisionTest {
    @Test
    fun capturedFilesPlayOriginalOnlyWhereThePhoneDecodesThem() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE))

        assertNull(decision.reason(captured("h264-high-aac.mkv")))
        assertNull(decision.reason(captured("h264-aac.mp4")))
        assertNull(decision.reason(captured("mpeg4-asp-mp3.avi")))
        assertNull(decision.reason(captured("hevc-main10-aac.mkv")))
        assertNull(decision.reason(captured("hevc-main10-flac-ass-first.mkv")))
        assertEquals(ContainerUnsupported, decision.reason(captured("wmv3-wmav2.asf")))
        assertEquals(AudioUnsupported, decision.reason(captured("h264-dts-ass.mkv")))
        assertEquals(AudioUnsupported, decision.reason(captured("hevc-main10-eac3.mkv")))
        assertEquals(VideoUnsupported, decision.reason(captured("av1-4k-eac3.mkv")))
        assertEquals(
            PlaybackIssue,
            decision.reason(captured("vp8-vorbis-future-issue.webm")),
        )
        assertFalse(decision.originalVideoDecision.canPlayOriginal(captured("wmv3-wmav2.asf"), false, true))
        assertTrue(decision.originalVideoDecision.canPlayOriginal(captured("h264-high-aac.mkv"), true, false))
    }

    @Test
    fun everyContainerTheDeviceChecksAcceptsPlaysItsOriginal() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE))

        assertNull(decision.reason(captured("h264-high-aac.mkv")))
        assertNull(decision.reason(captured("mpeg4-asp-mp3.avi")))
        assertNull(decision.reason(captured("h264-aac.mp4").copy(mimeType = "video/quicktime")))
        assertTrue(decision.originalVideoDecision.canPlayOriginal(captured("h264-high-aac.mkv"), true, false))
        assertTrue(decision.originalVideoDecision.canPlayOriginal(captured("mpeg4-asp-mp3.avi"), true, false))
    }

    @Test
    fun aDecoderQueryThatThrowsPicksConverted() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE) { error("MediaCodecList failed") })

        assertFalse(decision.originalVideoDecision.canPlayOriginal(captured("h264-high-aac.mkv"), true, false))
    }

    @Test
    fun anInventoryWithoutHdrRejectsHdrAndLegacyMain10() {
        val rejectsMain10 = FakeDecoderInventory(PHONE) { format ->
            format.sampleMimeType == MimeTypes.VIDEO_H265 &&
                CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.first == CodecProfileLevel.HEVCProfileMain10HDR10
        }
        val decision = OriginalPlaybackDecision(rejectsMain10)

        val legacy = captured("hevc-main10-aac.mkv")
        val main10Sdr = video("hevc", profile = "Main 10", level = 120).copy(bitDepth = 10, isHdr = false)
        val main10Hdr = main10Sdr.copy(isHdr = true)
        assertEquals(VideoUnsupported, decision.reason(legacy))
        assertEquals(VideoUnsupported, decision.reason(mediaInfo(main10Hdr, audio("aac"))))
        assertNull(decision.reason(mediaInfo(main10Sdr, audio("aac"))))
        assertNull(decision.reason(captured("h264-high-aac.mkv")))
        assertNull(decision.reason(mediaInfo(video("hevc", profile = "Main", level = 120), audio("aac"))))
    }

    @Test
    fun directPlayHonorsTheProbedHevcCodecLevel() {
        val main10Level4 = CodecProfileLevel.HEVCProfileMain10 to CodecProfileLevel.HEVCMainTierLevel4
        val decoders = FakeDecoderInventory(PHONE) { format ->
            format.sampleMimeType == MimeTypes.VIDEO_H265 &&
                CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.let { it.first to it.second } != main10Level4
        }
        val decision = OriginalPlaybackDecision(decoders)
        val video = video("hevc", profile = "Main 10", level = 120)
            .copy(bitDepth = 10, isHdr = false, rfc6381Codec = "hvc1.2.4.L120.B0")

        assertNull(decision.reason(mediaInfo(video, audio("aac")).copy(format = MP4)))
    }

    @Test
    fun anInventoryThatRejectsVp9Profile2PicksConverted() {
        val rejectsProfile2 = FakeDecoderInventory(PHONE) { format ->
            format.sampleMimeType == MimeTypes.VIDEO_VP9 &&
                CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.first == CodecProfileLevel.VP9Profile2
        }
        val decision = OriginalPlaybackDecision(rejectsProfile2)

        assertEquals(VideoUnsupported, decision.reason(mediaInfo(video("vp9", profile = "Profile 2"), audio("opus"))))
        assertNull(decision.reason(mediaInfo(video("vp9", profile = "Profile 0"), audio("opus"))))
    }

    @Test
    fun anEightBitAv1DecoderAcceptsProbedEightBitButRejectsLegacy() {
        val eightBitOnly = FakeDecoderInventory(PHONE + MimeTypes.VIDEO_AV1) { format ->
            format.sampleMimeType == MimeTypes.VIDEO_AV1 &&
                CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.first != CodecProfileLevel.AV1ProfileMain8
        }
        val decision = OriginalPlaybackDecision(eightBitOnly)
        val legacy = video("av1", profile = "Main", level = 12)
        val sdr = legacy.copy(bitDepth = 8, isHdr = false)

        assertEquals(VideoUnsupported, decision.reason(mediaInfo(legacy, audio("aac"))))
        assertNull(decision.reason(mediaInfo(sdr, audio("aac"))))
        assertEquals(VideoUnsupported, decision.reason(mediaInfo(sdr.copy(bitDepth = 10), audio("aac"))))

        val rfcSdr = sdr.copy(rfc6381Codec = "av01.0.12M.08")
        assertNull(decision.reason(mediaInfo(rfcSdr, audio("aac"))))
    }

    @Test
    fun dolbyVisionDoesNotPassAsPlainHevc() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE))
        val hdr = video("hevc", profile = "Main 10", level = 120).copy(bitDepth = 10, isHdr = true)

        assertNull(decision.reason(mediaInfo(hdr, audio("aac"))))
        assertEquals(VideoUnsupported, decision.reason(mediaInfo(hdr.copy(dolbyVisionProfile = 5), audio("aac"))))
        val mp4 = hdr.copy(rfc6381Codec = "dvh1.05.06")
        val format = format(mediaInfo(mp4), "video")
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, format.sampleMimeType)
        assertEquals(
            CodecProfileLevel.DolbyVisionProfileDvheStn,
            CodecSpecificDataUtil.getCodecProfileAndLevel(format)?.first,
        )
    }

    @Test
    fun onlyTheFirstFlaggedAudioStreamMustDecode() {
        val tv = FakeDecoderInventory(PHONE + MimeTypes.AUDIO_E_AC3)
        val decision = OriginalPlaybackDecision(tv)
        val video = video("h264")
        val aac = audio("aac")
        val dts = audio("dts")
        val eac3 = audio("eac3")

        assertNull(decision.reason(mediaInfo(video, dts, eac3.copy(isDefault = true), dts.copy(isDefault = true))))
        assertEquals(listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_E_AC3), tv.asked.map { it.sampleMimeType })
        assertEquals(AudioUnsupported, decision.reason(mediaInfo(video, aac, dts.copy(isDefault = true))))
        assertEquals(AudioUnsupported, decision.reason(mediaInfo(video, aac, audio("wmav2").copy(isDefault = true))))
        assertEquals(AudioUnsupported, decision.reason(captured("hevc-main10-4k-dts-eac3-truehd.mkv")))
        assertNull(decision.reason(mediaInfo(video)))
    }

    @Test
    fun anyPlaybackIssueFallsBack() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE))
        fun withIssues(vararg issues: String) =
            decision.reason(
                mediaInfo(video("h264"), audio("aac")).copy(playbackIssues = issues.map(PutioPlaybackIssue::fromRaw)),
            )

        listOf(
            "malformed_sei", "malformed_parameter_sets", "sparse_idr", "interlaced_video", "excessive_frame_rate",
            "open_gop", "movie_fragments", "late_moov", "future_issue",
        ).forEach {
            assertEquals(it, PlaybackIssue, withIssues(it))
        }
        assertNull(withIssues())
    }

    @Test
    fun missingOrUnmappedMediaInfoResolvesConverted() {
        val decision = OriginalPlaybackDecision(FakeDecoderInventory(PHONE + MimeTypes.VIDEO_MPEG))

        assertEquals(NoMediaInfo, decision.reason(null))
        assertEquals(NoMediaInfo, decision.reason(PutioMediaInfo(format = MATROSKA)))
        assertEquals(
            VideoUnsupported,
            decision.reason(mediaInfo(video("mpeg1video"), audio("mp2"))),
        )
        listOf(video("vc1") to audio("aac"), video("mjpeg") to audio("aac"))
            .forEach { (video, audio) ->
                assertEquals(VideoUnsupported, decision.reason(mediaInfo(video, audio)))
            }
        assertEquals(AudioUnsupported, decision.reason(mediaInfo(video("h264"), audio("wmav2"))))
        assertEquals(
            ContainerUnsupported,
            decision.reason(mediaInfo(video("h264"), audio("aac")).copy(format = PutioMediaFormat())),
        )
        assertNull(decision.reason(mediaInfo(video("mjpeg"), video("h264"), audio("aac"))))
    }

    @Test
    fun streamsMapToFormatsMedia3Reads() {
        val h264 = format(captured("h264-high-aac.mkv"), "video")
        val hevc = format(captured("hevc-main10-aac.mkv"), "video")
        val mp4 = format(captured("h264-aac.mp4"), "video")
        val av1 = format(captured("av1-4k-eac3.mkv"), "video")

        assertEquals(MimeTypes.VIDEO_H264, h264.sampleMimeType)
        assertEquals(1276 to 720, h264.width to h264.height)
        assertEquals(
            CodecProfileLevel.AVCProfileHigh to CodecProfileLevel.AVCLevel31,
            CodecSpecificDataUtil.getCodecProfileAndLevel(h264)?.let { it.first to it.second },
        )
        assertEquals(
            CodecProfileLevel.HEVCProfileMain10HDR10 to CodecProfileLevel.HEVCMainTierLevel4,
            CodecSpecificDataUtil.getCodecProfileAndLevel(hevc)?.let { it.first to it.second },
        )
        assertEquals("avc1.42001e", mp4.codecs)
        assertEquals(
            CodecProfileLevel.AV1ProfileMain10HDR10 to CodecProfileLevel.AV1Level5,
            CodecSpecificDataUtil.getCodecProfileAndLevel(av1)?.let { it.first to it.second },
        )
        assertEquals(MimeTypes.VIDEO_MP4V, format(captured("mpeg4-asp-mp3.avi"), "video").sampleMimeType)
        assertNull(format(captured("vp8-vorbis-future-issue.webm"), "video").codecs)

        val vp9 = format(mediaInfo(video("vp9", profile = "Profile 2").copy(bitDepth = 10, isHdr = false)), "video")
        assertEquals("vp09.02.10.10", vp9.codecs)
        assertEquals(10, vp9.colorInfo?.lumaBitdepth)
        assertEquals(C.COLOR_TRANSFER_SDR, vp9.colorInfo?.colorTransfer)

        val audio = captured("hevc-main10-4k-dts-eac3-truehd.mkv").streams.orEmpty()
            .filter { it.codecType == "audio" }
            .mapNotNull(MediaInfoFormats::toFormat)
        assertEquals(
            listOf(MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_TRUEHD),
            audio.map { it.sampleMimeType },
        )
        assertEquals(listOf(6, 6, 6), audio.map { it.channelCount })
        assertEquals(MimeTypes.AUDIO_MPEG, format(captured("mpeg4-asp-mp3.avi"), "audio").sampleMimeType)
        assertEquals(
            MimeTypes.AUDIO_DTS_HD,
            MediaInfoFormats.toFormat(audio("dts", profile = "DTS-HD MA"))?.sampleMimeType,
        )
        assertEquals(MimeTypes.AUDIO_RAW, MediaInfoFormats.toFormat(audio("pcm_s16le"))?.sampleMimeType)
    }

    private fun OriginalPlaybackDecision.reason(info: PutioMediaInfo?) = fallbackReason(info)

    private fun format(info: PutioMediaInfo, type: String): Format =
        requireNotNull(MediaInfoFormats.toFormat(info.streams.orEmpty().first { it.codecType == type }))

    private fun captured(name: String): PutioMediaInfo {
        val json = requireNotNull(javaClass.getResource("/media-info/$name.json")).readText()
        return Json.decodeFromString(PutioMediaInfo.serializer(), json)
    }

    private fun mediaInfo(vararg streams: PutioMediaStream): PutioMediaInfo =
        PutioMediaInfo(format = MATROSKA, streams = streams.toList(), playbackIssues = emptyList())

    private fun video(codec: String, profile: String? = null, level: Int? = null): PutioMediaStream =
        PutioMediaStream(
            codecType = "video",
            codecName = codec,
            width = 1920,
            height = 1080,
            profile = profile,
            level = level,
        )

    private fun audio(codec: String, profile: String? = null): PutioMediaStream =
        PutioMediaStream(codecType = "audio", codecName = codec, channels = 2, profile = profile)

    private companion object {
        val MATROSKA = PutioMediaFormat(name = "matroska")
        val MP4 = PutioMediaFormat(name = "mp4")
        val PHONE = setOf(
            MimeTypes.VIDEO_H264,
            MimeTypes.VIDEO_H265,
            MimeTypes.VIDEO_VP8,
            MimeTypes.VIDEO_VP9,
            MimeTypes.VIDEO_MP4V,
            MimeTypes.AUDIO_AAC,
            MimeTypes.AUDIO_MPEG,
            MimeTypes.AUDIO_MPEG_L2,
            MimeTypes.AUDIO_OPUS,
            MimeTypes.AUDIO_VORBIS,
            MimeTypes.AUDIO_FLAC,
            MimeTypes.AUDIO_RAW,
        )
    }
}
