package io.putdotio.android.playback

import android.content.Context
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector

@UnstableApi
internal class SpeedAwarePassthroughSink(
    sink: AudioSink,
    private val processors: PassthroughAwareProcessorChain? = null,
) : ForwardingAudioSink(sink) {
    private var listener: AudioSink.Listener? = null
    private var requested: PlaybackParameters = PlaybackParameters.DEFAULT
    private var passthroughConfigured = false

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(listener)
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int =
        if (format.isEncodedAudio() && !requested.allowsPassthrough()) {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        } else {
            super.getFormatSupport(format)
        }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        passthroughConfigured = audioSinkConfig.format.isEncodedAudio()
        processors?.passthrough = passthroughConfigured
        super.setPlaybackParameters(requested)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        val allowedBefore = requested.allowsPassthrough()
        requested = playbackParameters
        super.setPlaybackParameters(playbackParameters)
        if (playbackParameters.allowsPassthrough() != allowedBefore) listener?.onAudioCapabilitiesChanged()
    }

    override fun getPlaybackParameters(): PlaybackParameters =
        if (passthroughConfigured && !requested.allowsPassthrough()) requested else super.getPlaybackParameters()

    override fun reset() {
        passthroughConfigured = false
        processors?.passthrough = false
        super.reset()
    }
}

@UnstableApi
internal class PassthroughAwareProcessorChain(
    private val chain: AudioProcessorChain = DefaultAudioSink.DefaultAudioProcessorChain(),
) : AudioProcessorChain by chain {
    var passthrough = false

    override fun getMediaDuration(playoutDuration: Long): Long =
        if (passthrough) playoutDuration else chain.getMediaDuration(playoutDuration)
}

@UnstableApi
internal fun speedAwareAudioSink(
    context: Context,
    enableFloatOutput: Boolean,
    enableAudioOutputPlaybackParams: Boolean,
): AudioSink {
    val processors = PassthroughAwareProcessorChain()
    val sink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
        .setAudioProcessorChain(processors)
        .build()
    return SpeedAwarePassthroughSink(sink, processors)
}

@UnstableApi
internal fun playbackTrackSelector(context: Context): DefaultTrackSelector =
    DefaultTrackSelector(
        context,
        DefaultTrackSelector.Parameters.getDefaults(context).buildUpon()
            .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
            .build(),
    )

internal fun PlaybackParameters.allowsPassthrough(): Boolean = speed == 1f

@UnstableApi
private fun Format.isEncodedAudio(): Boolean =
    MimeTypes.isAudio(sampleMimeType) && sampleMimeType != MimeTypes.AUDIO_RAW
