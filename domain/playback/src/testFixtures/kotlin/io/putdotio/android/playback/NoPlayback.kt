package io.putdotio.android.playback

public object NoPlayback : PlaybackRepository {
    override suspend fun resolve(
        target: PlaybackTarget,
        convertedOnly: Boolean,
    ): PlaybackRepositoryResult<PlaybackResolution> = error("Unexpected playback")

    override suspend fun findNextVideo(target: PlaybackTarget): PlaybackNextResult = PlaybackNextResult.Ended
}
