package io.putdotio.android.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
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
class PlaybackBufferTargetTest {
    @Test
    fun bufferTargetGrowsWithTheHeapClass() {
        assertEquals(16 * MIB, bufferTargetBytes(memoryClassMb = 512, isLowRam = true))
        assertEquals(16 * MIB, bufferTargetBytes(memoryClassMb = 96, isLowRam = false))
        assertEquals(40 * MIB, bufferTargetBytes(memoryClassMb = 128, isLowRam = false))
        assertEquals(40 * MIB, bufferTargetBytes(memoryClassMb = 160, isLowRam = false))
        assertEquals(64 * MIB, bufferTargetBytes(memoryClassMb = 256, isLowRam = false))
        assertEquals(96 * MIB, bufferTargetBytes(memoryClassMb = 512, isLowRam = false))
    }

    @Test
    fun floorGuardedLoadControlAvoidsSubHalfSecondDeadlockWhilePreservingByteCap() {
        val raw = DefaultLoadControl.Builder()
            .setTargetBufferBytes(64 * 1024)
            .build()
        raw.onPrepared(PlayerId.UNSET)
        val allocator = raw.getAllocator(PlayerId.UNSET)
        val allocated = allocator.allocate()
        try {
            val stuckParams = loadParams(bufferedDurationUs = 100_000L)
            assertFalse(
                "Raw DefaultLoadControl deadlocks when bytes hit before 500ms",
                raw.shouldContinueLoading(stuckParams),
            )

            val guarded = FloorGuardedLoadControl(raw, hasHeapHeadroom = { true })
            assertTrue("Floor guard continues loading below 1s floor", guarded.shouldContinueLoading(stuckParams))
            assertFalse(
                "Byte cap still stops loading once past 1s floor",
                guarded.shouldContinueLoading(loadParams(bufferedDurationUs = 1_000_000L)),
            )

            val lowHeap = FloorGuardedLoadControl(raw, hasHeapHeadroom = { false })
            assertFalse("Memory pressure still stops loading", lowHeap.shouldContinueLoading(stuckParams))
            val neverLoad = object : LoadControl {
                override fun getAllocator(playerId: PlayerId) = raw.getAllocator(playerId)

                override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean = false
            }
            assertFalse(
                "Preload still respects byte cap",
                FloorGuardedLoadControl(neverLoad, hasHeapHeadroom = { true }).shouldContinueLoading(
                    loadParams(bufferedDurationUs = 100_000L, playerId = PlayerId.PRELOAD),
                ),
            )
        } finally {
            allocator.release(allocated)
            raw.onReleased(PlayerId.UNSET)
        }
    }

    @Test
    fun floorGuardedLoadControlBuildsIntoRealExoPlayer() {
        val context = RuntimeEnvironment.getApplication()
        val player = ExoPlayer.Builder(context)
            .setLoadControl(playbackLoadControl(context).buildFloorGuarded())
            .build()
        player.release()
    }

    private fun loadParams(
        bufferedDurationUs: Long,
        playerId: PlayerId = PlayerId.UNSET,
    ): LoadControl.Parameters {
        val timeline: Timeline = SinglePeriodTimeline(
            60_000_000L,
            true,
            false,
            false,
            null,
            MediaItem.fromUri("https://media.example.invalid/hls/master.m3u8"),
        )
        return LoadControl.Parameters(
            playerId,
            timeline,
            MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0)),
            0L,
            bufferedDurationUs,
            1f,
            true,
            false,
            C.TIME_UNSET,
            C.TIME_UNSET,
        )
    }

    private companion object {
        const val MIB = 1024 * 1024
    }
}
