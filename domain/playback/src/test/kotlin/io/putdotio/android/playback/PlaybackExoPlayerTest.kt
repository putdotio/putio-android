package io.putdotio.android.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackExoPlayerTest {
    @Test
    fun emulatorCodecsDemoteGoldfishDecoders() {
        assertTrue(requiresEmulatorCodecWorkaround(37, "ranchu"))
        assertTrue(requiresEmulatorCodecWorkaround(37, "goldfish"))
        assertFalse(requiresEmulatorCodecWorkaround(36, "ranchu"))
        assertFalse(requiresEmulatorCodecWorkaround(37, "tensor"))
        assertEquals(1, emulatorCodecPriority("c2.goldfish.h264.decoder"))
        assertEquals(0, emulatorCodecPriority("c2.android.avc.decoder"))
        assertEquals(SURFACE_TYPE_TEXTURE_VIEW, playbackSurfaceType(37, "ranchu"))
        assertEquals(SURFACE_TYPE_SURFACE_VIEW, playbackSurfaceType(36, "ranchu"))
        assertEquals(SURFACE_TYPE_SURFACE_VIEW, playbackSurfaceType(37, "tensor"))
    }

    @Test
    fun aSpeedChangeCanMoveAudioOffPassthrough() {
        val player = playbackExoPlayer(RuntimeEnvironment.getApplication(), libass = null)
        val selector = player.trackSelector as DefaultTrackSelector

        assertTrue(selector.parameters.allowInvalidateSelectionsOnRendererCapabilitiesChange)
        player.release()
    }

    @Test
    fun renderersFactoryEnablesDecoderFallbackOnRealDevices() {
        val context: Context = RuntimeEnvironment.getApplication()
        val factory = playbackRenderersFactory(context)
        val renderers = factory.createRenderers(
            Handler(Looper.getMainLooper()),
            object : VideoRendererEventListener {},
            object : AudioRendererEventListener {},
            TextOutput {},
            MetadataOutput {},
        )
        val videoRenderer = renderers.first { it.javaClass.simpleName == "MediaCodecVideoRenderer" }
        val fallbackField = generateSequence<Class<*>>(videoRenderer.javaClass) { it.superclass }
            .firstNotNullOf { clazz ->
                clazz.declaredFields.firstOrNull { it.name == "enableDecoderFallback" }
            }
        fallbackField.isAccessible = true
        assertTrue(fallbackField.getBoolean(videoRenderer))
    }
}
