package io.putdotio.android.playback

import android.os.Bundle
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Player as Media3Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@UnstableApi
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPositionObserverTest {
    @Test
    fun briefBufferingDoesNotPostponePeriodicReportsIndefinitely() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        repeat(2) { index ->
            advanceTimeBy(4_000L)
            player.buffer()
            runCurrent()
            advanceTimeBy(1_000L)
            player.ready()
            player.position(15_000L + index * 5_000L)
            runCurrent()
        }
        assertEquals(listOf("first" to 20_000L), snapshots)
        observer.close()
        player.release()
    }

    @Test
    fun samplesEveryTenSecondsOnlyWhileActuallyPlaying() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        val (observer, snapshots) = observe(player)
        advanceTimeBy(30_000L)
        runCurrent()
        assertTrue(snapshots.isEmpty())

        player.play()
        runCurrent()
        advanceTimeBy(9_999L)
        runCurrent()
        assertTrue(snapshots.isEmpty())
        player.position(25_000L)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(listOf("first" to 25_000L), snapshots)
        player.position(40_000L)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(listOf("first" to 25_000L, "first" to 40_000L), snapshots)

        snapshots.clear()
        player.buffer()
        assertTrue(snapshots.isEmpty())
        advanceTimeBy(30_000L)
        runCurrent()
        assertTrue(snapshots.isEmpty())
        observer.close()
        player.release()
    }

    @Test
    fun pauseReplacementRemovalAndCloseRetainTheCorrectItemPosition() = runTest {
        val player = PositionPlayer()
        player.replace("first", 12_000L)
        player.play()
        val (observer, snapshots) = observe(player)
        player.position(23_000L)
        player.pause()
        assertTrue(snapshots.contains("first" to 23_000L))

        snapshots.clear()
        player.replace("second", 0L)
        assertEquals(listOf("first" to 23_000L), snapshots)
        player.position(31_000L)
        snapshots.clear()
        player.clearMediaItems()
        assertTrue(snapshots.contains("second" to 31_000L))
        assertTrue(snapshots.all { it.first == "second" && it.second == 31_000L })

        player.replace("third", 47_000L)
        snapshots.clear()
        observer.close()
        assertEquals(listOf("third" to 47_000L), snapshots)
        player.release()
    }

    @Test
    fun seeksDoNotSubmitImmediatelyAndUnleasedItemsNeverSubmit() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        val (observer, snapshots) = observe(player)
        repeat(20) { player.seekTo((it + 1) * 1_000L) }
        assertTrue(snapshots.isEmpty())
        observer.flush()
        assertEquals(listOf("first" to 20_000L), snapshots)
        snapshots.clear()
        player.replace(null, 17_000L)
        assertEquals(listOf("first" to 20_000L), snapshots)
        snapshots.clear()
        player.seekTo(0L)
        observer.flush()
        observer.close()
        assertTrue(snapshots.isEmpty())
        player.release()
    }

    @Test
    fun aSeekInTheSameItemSavesWhereItLands() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        advanceTimeBy(1_000L)
        player.seekTo(70_000L)
        advanceTimeBy(999L)
        runCurrent()
        assertTrue(snapshots.isEmpty())
        advanceTimeBy(2_001L)
        runCurrent()
        assertEquals(listOf("first" to 70_000L), snapshots)
        observer.close()
        player.release()
    }

    @Test
    fun aPlainStartAtZeroNeverSubmits() = runTest {
        val player = PositionPlayer()
        player.replace("first", 0L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        player.position(400L)
        player.pause()
        observer.flush()
        player.replace("second", 0L)
        advanceTimeBy(3_000L)
        runCurrent()
        observer.close()
        assertTrue(snapshots.isEmpty())
        player.release()
    }

    @Test
    fun aSeekBurstBackToTheStartSubmitsZeroOnceItSettles() = runTest {
        val player = PositionPlayer()
        player.replace("first", 0L)
        val (observer, snapshots) = observe(player)
        player.seekTo(50_000L)
        repeat(5) {
            advanceTimeBy(300L)
            player.seekTo(40_000L - it * 10_000L)
        }
        advanceTimeBy(999L)
        runCurrent()
        assertTrue(snapshots.isEmpty())
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(listOf("first" to 0L), snapshots)
        observer.close()
        assertEquals(listOf("first" to 0L, "first" to 0L), snapshots)

        snapshots.clear()
        player.replace("second", 5_000L)
        val (next, nextSnapshots) = observe(player)
        player.seekTo(0L)
        player.replace("second", 0L, uid = "second-recovered")
        player.position(600L)
        nextSnapshots.clear()
        next.flush()
        assertEquals(listOf("second" to 600L), nextSnapshots)
        player.replace("third", 0L)
        nextSnapshots.clear()
        next.close()
        assertTrue(nextSnapshots.isEmpty())
        player.release()
    }

    @Test
    fun onlyASeekBackToTheStartArmsAReset() = runTest {
        val player = PositionPlayer()
        player.replace("first", 0L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        player.seekTo(1L)
        player.seekTo(40_000L)
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(listOf("first" to 40_000L), snapshots)
        snapshots.clear()
        player.position(0L)
        observer.flush()
        assertTrue(snapshots.isEmpty())

        player.position(5_000L)
        player.seekTo(0L)
        player.position(1_050L)
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(listOf("first" to 0L), snapshots)
        snapshots.clear()
        player.position(12_000L)
        observer.flush()
        player.position(0L)
        observer.close()
        assertEquals(listOf("first" to 12_000L), snapshots)
        player.release()
    }

    @Test
    fun aSeekAdjustedPastTheStartSavesWhereItLands() = runTest {
        val player = PositionPlayer()
        player.replace("first", 40_000L)
        val (observer, snapshots) = observe(player)
        player.seekTo(500L)
        player.adjust(6_000L)
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(listOf("first" to 6_000L), snapshots)
        observer.close()
        player.release()
    }

    @Test
    fun aHeldSeekBurstSavesOnceWhenItSettles() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        val (observer, snapshots) = observe(player)
        repeat(20) {
            advanceTimeBy(300L)
            player.seekTo(10_000L + (it + 1) * 10_000L)
        }
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(listOf("first" to 210_000L), snapshots)
        observer.close()
        player.release()
    }

    @Test
    fun aSeekBurstAcrossAPlayingTickSavesOnlyWhereItSettles() = runTest {
        val player = PositionPlayer()
        player.replace("first", 10_000L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        advanceTimeBy(8_500L)
        repeat(10) {
            player.seekTo(20_000L + (it + 1) * 10_000L)
            advanceTimeBy(300L)
            runCurrent()
        }
        advanceTimeBy(1_500L)
        runCurrent()
        assertEquals(listOf("first" to 120_000L), snapshots)
        observer.close()
        player.release()
    }

    @Test
    fun completionAndErrorsFlushPositivePositionsWithoutResetting() = runTest {
        val player = PositionPlayer()
        player.replace("first", 60_000L)
        val (observer, snapshots) = observe(player)
        player.end()
        assertEquals(listOf("first" to 60_000L), snapshots)
        player.replace("second", 29_000L)
        snapshots.clear()
        player.fail()
        assertTrue(snapshots.isNotEmpty())
        assertTrue(snapshots.all { it == "second" to 29_000L })
        observer.close()
        player.release()
    }

    @Test
    fun closeCancelsSamplingAndDetachesBeforeFurtherPlayerEvents() = runTest {
        val player = PositionPlayer()
        player.replace("first", 13_000L)
        player.play()
        val (observer, snapshots) = observe(player)
        runCurrent()
        observer.close()
        assertEquals(listOf("first" to 13_000L), snapshots)
        snapshots.clear()
        player.position(21_000L)
        player.pause()
        player.replace("second", 8_000L)
        player.play()
        advanceTimeBy(60_000L)
        runCurrent()
        observer.flush()
        observer.close()
        assertTrue(snapshots.isEmpty())
        player.release()
    }

    @Test
    fun completionReportsAnEndedSessionAndAPauseKeepsTheSessionOpen() = runTest {
        val player = PositionPlayer()
        player.replace("first", 60_000L)
        player.play()
        val reports = mutableListOf<PlaybackPositionReport>()
        val observer = PlaybackPositionObserver(player, backgroundScope) { _, report -> reports += report }
        runCurrent()
        player.pause()
        assertNull(reports.last().end)
        player.end()
        assertEquals(PlaybackSessionEnd.Ended, reports.last().end)
        observer.close()
        assertEquals(PlaybackSessionEnd.Ended, reports.last().end)
        player.release()
    }

    @Test
    fun clearingACompletedItemKeepsItEnded() = runTest {
        val player = PositionPlayer()
        player.replace("first", 60_000L, durationMillis = 60_000L)
        player.play()
        val reports = mutableListOf<Pair<String, PlaybackPositionReport>>()
        val observer = PlaybackPositionObserver(player, backgroundScope) { lease, report -> reports += lease to report }
        runCurrent()
        player.end()
        player.replace("second", 0L)
        assertEquals(PlaybackSessionEnd.Ended, reports.last { it.first == "first" }.second.end)
        observer.close()
        player.release()
    }

    @Test
    fun aReplacedItemReportsItsOwnDuration() = runTest {
        val player = PositionPlayer()
        player.replace("first", 30_000L, durationMillis = 60_000L)
        player.play()
        val reports = mutableListOf<Pair<String, PlaybackPositionReport>>()
        val observer = PlaybackPositionObserver(player, backgroundScope) { lease, report -> reports += lease to report }
        runCurrent()
        player.replace("second", 0L, durationMillis = 20_000L)
        val first = reports.last { it.first == "first" }.second
        assertEquals(30_000L to 60_000L, first.positionMillis to first.durationMillis)
        observer.close()
        player.release()
    }

    private fun TestScope.observe(
        player: PositionPlayer,
    ): Pair<PlaybackPositionObserver, MutableList<Pair<String, Long>>> {
        val snapshots = mutableListOf<Pair<String, Long>>()
        val observer = PlaybackPositionObserver(player, backgroundScope) { lease, report ->
            snapshots += lease to report.positionMillis
        }
        return observer to snapshots
    }
}

@UnstableApi
private class PositionPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    private var state = State.Builder()
        .setAvailableCommands(Media3Player.Commands.Builder().addAllCommands().build())
        .build()

    override fun getState(): State = state

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    fun replace(lease: String?, positionMillis: Long, uid: String = lease ?: "unleased", durationMillis: Long? = null) {
        val metadata = MediaMetadata.Builder()
            .setExtras(Bundle().apply { putString(PLAYBACK_REPORTING_LEASE_KEY, lease) })
            .build()
        val item = MediaItem.Builder().setMediaId(lease.orEmpty()).setMediaMetadata(metadata).build()
        state = state.buildUpon()
            .setPlaylist(
                listOf(
                    MediaItemData.Builder(uid).setMediaItem(item)
                        .setDurationUs(durationMillis?.let { it * MICROS_PER_MILLI } ?: C.TIME_UNSET)
                        .build(),
                ),
            )
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(Media3Player.STATE_READY)
            .setContentPositionMs(positionMillis)
            .build()
        invalidateState()
    }

    fun position(positionMillis: Long) {
        state = state.buildUpon().setContentPositionMs(positionMillis).build()
        invalidateState()
    }

    fun adjust(positionMillis: Long) {
        state = state.buildUpon()
            .setContentPositionMs(positionMillis)
            .setPositionDiscontinuity(Media3Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT, positionMillis)
            .build()
        invalidateState()
    }

    fun buffer() {
        state = state.buildUpon().setPlaybackState(Media3Player.STATE_BUFFERING).build()
        invalidateState()
    }

    fun ready() {
        state = state.buildUpon().setPlaybackState(Media3Player.STATE_READY).build()
        invalidateState()
    }

    fun end() {
        state = state.buildUpon().setPlaybackState(Media3Player.STATE_ENDED).build()
        invalidateState()
    }

    fun fail() {
        state = state.buildUpon()
            .setPlayerError(PlaybackException("Playback failed", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            .setPlaybackState(Media3Player.STATE_IDLE)
            .build()
        invalidateState()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        state = state.buildUpon()
            .setPlayWhenReady(playWhenReady, Media3Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        state = state.buildUpon().setContentPositionMs(positionMs).build()
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        state = state.buildUpon()
            .setPlaybackState(Media3Player.STATE_IDLE)
            .setPlaylist(emptyList())
            .setCurrentMediaItemIndex(C.INDEX_UNSET)
            .setContentPositionMs(0L)
            .build()
        return Futures.immediateVoidFuture()
    }
}

private const val MICROS_PER_MILLI = 1_000L
