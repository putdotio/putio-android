package io.putdotio.android.tv.watchnext

import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.files.savedPosition
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.sdk.files.PutioFileType

internal data class TvWatchNextMedia(
    val fileId: Long,
    val title: String,
    val durationSeconds: Double?,
    val posterUrl: String?,
    val isVideo: Boolean,
)

internal data class TvWatchNextProgram(
    val fileId: Long,
    val title: String,
    val posterUrl: String?,
    val positionMillis: Long,
    val durationMillis: Long,
)

internal sealed interface TvWatchNextChange {
    data class Publish(val program: TvWatchNextProgram) : TvWatchNextChange

    data class Remove(val fileId: Long) : TvWatchNextChange

    data object None : TvWatchNextChange
}

internal fun watchNextChange(
    media: TvWatchNextMedia,
    positionSeconds: Double,
    threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
): TvWatchNextChange {
    val duration = media.durationSeconds?.takeIf { it.isFinite() && it > 0.0 }
    return when {
        !media.isVideo -> TvWatchNextChange.None
        savedPosition(positionSeconds) == null -> TvWatchNextChange.Remove(media.fileId)
        duration == null -> TvWatchNextChange.None
        threshold.reached(positionSeconds, duration) -> TvWatchNextChange.Remove(media.fileId)
        else -> TvWatchNextChange.Publish(
            TvWatchNextProgram(
                fileId = media.fileId,
                title = media.title,
                posterUrl = media.posterUrl,
                positionMillis = (positionSeconds * MILLIS_PER_SECOND).toLong(),
                durationMillis = (duration * MILLIS_PER_SECOND).toLong(),
            ),
        )
    }
}

internal fun PlaybackTarget.toWatchNextMedia(): TvWatchNextMedia =
    TvWatchNextMedia(
        fileId = fileId.value,
        title = name,
        durationSeconds = durationSeconds,
        posterUrl = posterUrl,
        isVideo = mediaType == PlaybackMediaType.VIDEO,
    )

internal fun FilesItem.toWatchNextMedia(): TvWatchNextMedia =
    TvWatchNextMedia(
        fileId = id.value,
        title = name,
        durationSeconds = playback?.durationSeconds,
        posterUrl = screenshotUrl,
        isVideo = type == PutioFileType.VIDEO,
    )

private const val MILLIS_PER_SECOND = 1_000.0
