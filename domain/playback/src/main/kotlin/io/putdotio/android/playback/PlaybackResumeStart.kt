package io.putdotio.android.playback

public fun PlaybackResolution.Ready.unattendedStartMillis(durationSeconds: Double?): Long =
    withPlayedState(durationSeconds ?: this.durationSeconds).source.startFromSeconds
        .takeIf { useStartFrom && it > 0.0 }
        ?.toPlaybackMillis() ?: 0L
