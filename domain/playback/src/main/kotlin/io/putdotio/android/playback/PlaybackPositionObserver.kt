package io.putdotio.android.playback

import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Player as Media3Player
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

public const val PLAYBACK_REPORTING_LEASE_KEY: String = "io.putdotio.android.playback.reportingLease"
private const val POSITION_REPORT_INTERVAL_MILLIS = 10_000L
private const val SEEK_SETTLE_MILLIS = 1_000L

public fun MediaItem.withReportingLease(token: String): MediaItem {
    val extras = Bundle(mediaMetadata.extras ?: Bundle())
    extras.putString(PLAYBACK_REPORTING_LEASE_KEY, token)
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

public class PlaybackPositionObserver(
    private val player: Media3Player,
    parentScope: CoroutineScope,
    private val submit: (String, PlaybackPositionReport) -> Unit,
) : Closeable {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    private var ticker: Job? = null
    private var seekSave: Job? = null
    private var startSeekLease: String? = null
    private var closed = false
    private val listener = object : Media3Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (closed) return
            updateTicker()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) flush()
            updateTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Media3Player.STATE_ENDED -> report(PlaybackSessionEnd.Ended)
                Media3Player.STATE_IDLE -> flush()
                Media3Player.STATE_BUFFERING, Media3Player.STATE_READY -> Unit
            }
            updateTicker()
        }

        override fun onPlayerError(error: PlaybackException) = flush()

        @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
        override fun onPositionDiscontinuity(
            oldPosition: Media3Player.PositionInfo,
            newPosition: Media3Player.PositionInfo,
            reason: Int,
        ) {
            if (closed) return
            val oldLease = oldPosition.mediaItem.reportingLease()
            val itemChanged = oldLease != newPosition.mediaItem.reportingLease() ||
                oldPosition.mediaItemIndex != newPosition.mediaItemIndex ||
                reason == Media3Player.DISCONTINUITY_REASON_REMOVE ||
                reason == Media3Player.DISCONTINUITY_REASON_AUTO_TRANSITION
            if (itemChanged) {
                cancelSeekSave()
                val end = if (reason == Media3Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    PlaybackSessionEnd.Ended
                } else {
                    PlaybackSessionEnd.Stopped
                }
                submitPosition(oldLease, oldPosition.positionMs, windowDurationMillis(oldPosition.mediaItemIndex), end)
                if (newPosition.mediaItem.reportingLease() != oldLease) startSeekLease = null
            } else if (reason == Media3Player.DISCONTINUITY_REASON_SEEK ||
                reason == Media3Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                trackStartSeek(oldLease, oldPosition, newPosition)
                saveWhenSeekSettles()
            }
        }
    }

    init {
        checkApplicationLooper()
        player.addListener(listener)
        updateTicker()
    }

    public fun flush(): Unit = report(PlaybackSessionEnd.Stopped)

    private fun report(end: PlaybackSessionEnd?) {
        if (closed) return
        checkApplicationLooper()
        cancelSeekSave()
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        submitPosition(player.currentMediaItem.reportingLease(), player.currentPosition, duration, end)
    }

    private fun windowDurationMillis(index: Int): Long? {
        val timeline = player.currentTimeline
        if (index !in 0 until timeline.windowCount) return null
        return timeline.getWindow(index, Timeline.Window()).durationMs.takeIf { it != C.TIME_UNSET && it > 0L }
    }

    override fun close() {
        if (closed) return
        checkApplicationLooper()
        try {
            flush()
        } finally {
            closed = true
            scope.cancel()
            player.removeListener(listener)
        }
    }

    private fun updateTicker() {
        if (!player.playWhenReady || player.playbackState == Media3Player.STATE_IDLE ||
            player.playbackState == Media3Player.STATE_ENDED
        ) {
            ticker?.cancel()
            ticker = null
        } else if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    delay(POSITION_REPORT_INTERVAL_MILLIS)
                    checkApplicationLooper()
                    if (player.isPlaying && seekSave == null) report(end = null)
                }
            }
        }
    }

    private fun saveWhenSeekSettles() {
        cancelSeekSave()
        seekSave = scope.launch {
            delay(SEEK_SETTLE_MILLIS)
            checkApplicationLooper()
            seekSave = null
            val lease = player.currentMediaItem.reportingLease()
            if (lease != null && lease == startSeekLease) submitPosition(lease, 0L) else report(end = null)
        }
    }

    private fun trackStartSeek(lease: String?, from: Media3Player.PositionInfo, to: Media3Player.PositionInfo) {
        when {
            to.positionMs >= MIN_SAVED_POSITION_MILLIS -> startSeekLease = null
            from.positionMs >= MIN_SAVED_POSITION_MILLIS -> startSeekLease = lease
        }
    }

    private fun cancelSeekSave() {
        seekSave?.cancel()
        seekSave = null
    }

    private fun submitPosition(
        lease: String?,
        positionMillis: Long,
        durationMillis: Long? = null,
        end: PlaybackSessionEnd? = null,
    ) {
        if (lease.isNullOrBlank()) return
        val report = PlaybackPositionReport(positionMillis, durationMillis, end)
        if (positionMillis >= MIN_SAVED_POSITION_MILLIS || end == PlaybackSessionEnd.Ended) {
            if (lease == startSeekLease) startSeekLease = null
            submit(lease, report)
        } else if (lease == startSeekLease) {
            submit(lease, report)
        }
    }

    private fun checkApplicationLooper() {
        check(Looper.myLooper() == player.applicationLooper) { "Position reporting must use the player looper" }
    }
}

private fun MediaItem?.reportingLease(): String? = this?.mediaMetadata?.extras?.getString(PLAYBACK_REPORTING_LEASE_KEY)
