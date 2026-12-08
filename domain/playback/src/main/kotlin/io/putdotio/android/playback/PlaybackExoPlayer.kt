package io.putdotio.android.playback

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW

private const val EMULATOR_CODEC_WORKAROUND_API = 37

@UnstableApi
public fun playbackRenderersFactory(context: Context): DefaultRenderersFactory {
    val renderersFactory: DefaultRenderersFactory = PlaybackRenderersFactory(context)
        .setEnableDecoderFallback(true)
    if (requiresEmulatorCodecWorkaround(Build.VERSION.SDK_INT, Build.HARDWARE)) {
        renderersFactory.setMediaCodecSelector(EmulatorMediaCodecSelector)
    }
    return renderersFactory
}

@UnstableApi
internal class PlaybackRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink? = super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)
        ?.let(::SpeedAwarePassthroughSink)

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        out += FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val first = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (index in first until out.size) out[index] = SubtitleLeadRenderer(out[index])
    }
}

@UnstableApi
public fun playbackLoadControl(context: Context): DefaultLoadControl.Builder {
    val activityManager = context.getSystemService(ActivityManager::class.java)
    return DefaultLoadControl.Builder()
        .setTargetBufferBytes(bufferTargetBytes(activityManager.memoryClass, activityManager.isLowRamDevice))
}

@UnstableApi
public fun DefaultLoadControl.Builder.buildFloorGuarded(
    hasHeapHeadroom: () -> Boolean = ::defaultHeapHasHeadroom,
): LoadControl = FloorGuardedLoadControl(build(), hasHeapHeadroom = hasHeapHeadroom)

@UnstableApi
internal class FloorGuardedLoadControl(
    private val delegate: LoadControl,
    private val minProgressBufferUs: Long = MIN_PROGRESS_BUFFER_US,
    private val hasHeapHeadroom: () -> Boolean = ::defaultHeapHasHeadroom,
) : LoadControl {
    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters) ||
            (
                parameters.playerId != PlayerId.PRELOAD &&
                    parameters.bufferedDurationUs < minProgressBufferUs &&
                    hasHeapHeadroom()
                )

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters)
}

private fun defaultHeapHasHeadroom(): Boolean {
    val runtime = Runtime.getRuntime()
    val max = runtime.maxMemory()
    return runtime.totalMemory() < max || runtime.freeMemory() >= max / HEAP_HEADROOM_DIVISOR
}

internal fun bufferTargetBytes(
    memoryClassMb: Int,
    isLowRam: Boolean,
): Int = BYTES_PER_MIB * when {
    isLowRam || memoryClassMb < SMALL_HEAP_MB -> LOW_RAM_BUFFER_MIB
    memoryClassMb < MEDIUM_HEAP_MB -> SMALL_HEAP_BUFFER_MIB
    memoryClassMb < LARGE_HEAP_MB -> MEDIUM_HEAP_BUFFER_MIB
    else -> LARGE_HEAP_BUFFER_MIB
}

private const val BYTES_PER_MIB = 1024 * 1024
private const val SMALL_HEAP_MB = 128
private const val MEDIUM_HEAP_MB = 256
private const val LARGE_HEAP_MB = 512
private const val LOW_RAM_BUFFER_MIB = 16
private const val SMALL_HEAP_BUFFER_MIB = 40
private const val MEDIUM_HEAP_BUFFER_MIB = 64
private const val LARGE_HEAP_BUFFER_MIB = 96
private const val MIN_PROGRESS_BUFFER_US = 1_000_000L
private const val HEAP_HEADROOM_DIVISOR = 25L

public fun PlaybackMediaType.audioAttributes(): AudioAttributes =
    AudioAttributes.Builder()
        .setContentType(
            when (this) {
                PlaybackMediaType.VIDEO -> C.AUDIO_CONTENT_TYPE_MOVIE
                PlaybackMediaType.AUDIO -> C.AUDIO_CONTENT_TYPE_MUSIC
            },
        )
        .setUsage(C.USAGE_MEDIA)
        .build()

internal fun requiresEmulatorCodecWorkaround(
    sdkInt: Int,
    hardware: String,
): Boolean = sdkInt == EMULATOR_CODEC_WORKAROUND_API && (hardware == "ranchu" || hardware == "goldfish")

internal fun emulatorCodecPriority(codecName: String): Int =
    if (codecName.startsWith("c2.goldfish.")) 1 else 0

@UnstableApi
public fun playbackSurfaceType(
    sdkInt: Int,
    hardware: String,
): Int =
    if (requiresEmulatorCodecWorkaround(sdkInt, hardware)) {
        SURFACE_TYPE_TEXTURE_VIEW
    } else {
        SURFACE_TYPE_SURFACE_VIEW
    }

@UnstableApi
private val EmulatorMediaCodecSelector =
    MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        MediaCodecSelector.DEFAULT
            .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
            .sortedBy { emulatorCodecPriority(it.name) }
    }
