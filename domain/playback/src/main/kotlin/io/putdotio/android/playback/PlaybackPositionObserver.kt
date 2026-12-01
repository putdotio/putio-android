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
private const val REMEMBERED_DURATIONS = 4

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
    private val leaseDurations = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > REMEMBERED_DURATIONS
    }
    private var endedLease: String? = null
    private var closed = false
    private val listener = object : Media3Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (closed) return
            if (isPlaying) endedLease = null
            updateTicker()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) report(currentEndOr(null))
            updateTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Media3Player.STATE_ENDED -> {
                    endedLease = player.currentMediaItem.reportingLease()
                    report(PlaybackSessionEnd.Ended)
                }
                Media3Player.STATE_IDLE -> flush()
                Media3Player.STATE_READY -> rememberDuration()
                Media3Player.STATE_BUFFERING -> Unit
            }
            updateTicker()
        }

        override fun onPlayerError(error: PlaybackException) = flush()

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (!closed) rememberDuration()
        }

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
                val end = if (reason == Media3Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                    oldLease != null && oldLease == endedLease
                ) {
                    PlaybackSessionEnd.Ended
                } else {
                    PlaybackSessionEnd.Stopped
                }
                submitPosition(oldLease, oldPosition.positionMs, oldLease?.let(leaseDurations::get), end)
                if (newPosition.mediaItem.reportingLease() != oldLease) startSeekLease = null
            } else if (reason == Media3Player.DISCONTINUITY_REASON_SEEK ||
                reason == Media3Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                endedLease = null
                trackStartSeek(oldLease, oldPosition, newPosition)
                saveWhenSeekSettles()
            }
        }
    }

    init {
        checkApplicationLooper()
        player.addListener(listener)
        rememberDuration()
        updateTicker()
    }

    public fun flush(): Unit = report(currentEndOr(PlaybackSessionEnd.Stopped))

    private fun currentEndOr(fallback: PlaybackSessionEnd?): PlaybackSessionEnd? =
        if (endedLease != null && endedLease == player.currentMediaItem.reportingLease()) {
            PlaybackSessionEnd.Ended
        } else {
            fallback
        }

    private fun report(end: PlaybackSessionEnd?) {
        if (closed) return
        checkApplicationLooper()
        cancelSeekSave()
        submitPosition(player.currentMediaItem.reportingLease(), player.currentPosition, rememberDuration(), end)
    }

    private fun rememberDuration(): Long? {
        val lease = player.currentMediaItem.reportingLease()
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        if (lease != null && duration != null) leaseDurations[lease] = duration
        return duration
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
