package io.putdotio.android.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackPassthroughSpeedTest {
    private val ac3 = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_AC3)
        .setChannelCount(6)
        .setSampleRate(48_000)
        .build()
    private val eac3 = ac3.buildUpon().setSampleMimeType(MimeTypes.AUDIO_E_AC3).build()
    private val dts = ac3.buildUpon().setSampleMimeType(MimeTypes.AUDIO_DTS).build()
    private val pcm = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setChannelCount(6)
        .setSampleRate(48_000)
        .build()

    @Test
    fun encodedAudioPassesThroughAtNormalSpeed() {
        val sink = SpeedAwarePassthroughSink(PassthroughSink().proxy)

        listOf(ac3, eac3, dts).forEach {
            assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(it))
            assertTrue(sink.supportsFormat(it))
        }
    }

    @Test
    fun encodedAudioDecodesToPcmWhileSpedUp() {
        val sink = SpeedAwarePassthroughSink(PassthroughSink().proxy)

        sink.playbackParameters = PlaybackParameters(1.25f)

        listOf(ac3, eac3, dts).forEach {
            assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(it))
            assertFalse(sink.supportsFormat(it))
        }
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(pcm))
    }

    @Test
    fun crossingNormalSpeedAsksThePlayerToReselectAudio() {
        val fake = PassthroughSink()
        val sink = SpeedAwarePassthroughSink(fake.proxy)
        var changes = 0
        sink.setListener(fake.listener { changes++ })

        sink.playbackParameters = PlaybackParameters(1.25f)
        sink.playbackParameters = PlaybackParameters(1.5f)
        assertEquals(1, changes)

        sink.playbackParameters = PlaybackParameters(0.75f)
        assertEquals(1, changes)

        sink.playbackParameters = PlaybackParameters.DEFAULT
        assertEquals(2, changes)
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(ac3))
    }

    @Test
    fun theChosenSpeedHoldsUntilAudioIsDecoded() {
        val fake = PassthroughSink()
        val sink = SpeedAwarePassthroughSink(fake.proxy)
        sink.configure(AudioSink.AudioSinkConfig.Builder(ac3).build())

        sink.playbackParameters = PlaybackParameters(1.25f)
        fake.parameters = PlaybackParameters.DEFAULT
        assertEquals(1.25f, sink.playbackParameters.speed)

        sink.configure(AudioSink.AudioSinkConfig.Builder(pcm).build())
        assertEquals(1.25f, fake.parameters.speed)
        assertEquals(1.25f, sink.playbackParameters.speed)
    }

    @Test
    fun passthroughPositionIgnoresASpeedLeftOverFromPcm() {
        val processors = PassthroughAwareProcessorChain(SpedUpChain())
        val sink = SpeedAwarePassthroughSink(PassthroughSink().proxy, processors)

        sink.configure(AudioSink.AudioSinkConfig.Builder(pcm).build())
        assertEquals(1_250L, processors.getMediaDuration(1_000L))

        sink.configure(AudioSink.AudioSinkConfig.Builder(ac3).build())
        assertEquals(1_000L, processors.getMediaDuration(1_000L))
    }

    private class SpedUpChain : DefaultAudioSink.AudioProcessorChain {
        override fun getAudioProcessors(): Array<AudioProcessor> = emptyArray()
        override fun applyPlaybackParameters(playbackParameters: PlaybackParameters) = playbackParameters
        override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean) = skipSilenceEnabled
        override fun getMediaDuration(playoutDuration: Long) = playoutDuration * 5 / 4
        override fun getSkippedOutputFrameCount() = 0L
    }

    private class PassthroughSink {
        var parameters: PlaybackParameters = PlaybackParameters.DEFAULT

        val proxy: AudioSink = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader,
            arrayOf(AudioSink::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                "supportsFormat" -> true
                "setPlaybackParameters" -> parameters = args[0] as PlaybackParameters
                "getPlaybackParameters" -> parameters
                else -> if (method.returnType == Boolean::class.javaPrimitiveType) false else null
            }
        } as AudioSink

        fun listener(onChange: () -> Unit): AudioSink.Listener = Proxy.newProxyInstance(
            AudioSink.Listener::class.java.classLoader,
            arrayOf(AudioSink.Listener::class.java),
        ) { _, method, _ ->
            if (method.name == "onAudioCapabilitiesChanged") onChange()
            null
        } as AudioSink.Listener
    }
}
