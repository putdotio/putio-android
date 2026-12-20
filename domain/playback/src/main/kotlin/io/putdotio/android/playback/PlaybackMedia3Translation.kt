package io.putdotio.android.playback

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import io.putdotio.android.PutioFailure
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackStreamFormat
import io.putdotio.sdk.files.PlaybackSubtitle
import io.putdotio.sdk.files.PlaybackSubtitles
import java.net.HttpURLConnection.HTTP_UNAVAILABLE
import kotlin.math.roundToLong

private const val MILLIS_PER_SECOND = 1_000.0
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403

public data class PreparedPlayback(
    val mediaItem: MediaItem,
    val startPositionMillis: Long,
)

public fun PlaybackSource.preparePlayback(
    title: String,
    mediaType: PlaybackMediaType = PlaybackMediaType.VIDEO,
    resumePositionMillis: Long? = null,
    offline: Boolean = false,
    artist: String? = null,
): PreparedPlayback =
    PreparedPlayback(
        mediaItem = toMediaItem(title, mediaType, offline, artist),
        startPositionMillis = resumePositionMillis ?: startFromSeconds.toPlaybackMillis(),
    )

public fun PlaybackSource.toMediaItem(
    title: String,
    mediaType: PlaybackMediaType = PlaybackMediaType.VIDEO,
    offline: Boolean = false,
    artist: String? = null,
): MediaItem {
    val playerSubtitles = playerSubtitles()
    val defaultKey = (playerSubtitles as? PlaybackSubtitles.Sidecar)?.defaultKey?.takeIf(String::isNotBlank)
    var defaultMarked = false
    val subtitleConfigurations =
        playerSubtitles.sidecarTracks()
            .mapNotNull { subtitle ->
                val mimeType = subtitle.toSubtitleMimeType() ?: return@mapNotNull null
                val markDefault = defaultKey != null && !defaultMarked && subtitle.key == defaultKey
                if (markDefault) defaultMarked = true
                MediaItem.SubtitleConfiguration.Builder(subtitle.url.value.toUri())
                    .setId(subtitle.key)
                    .setLabel(subtitle.name)
                    .setLanguage(subtitle.languageCode)
                    .setMimeType(mimeType)
                    .setSelectionFlags(if (markDefault) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }

    return MediaItem.Builder()
        .setMediaId(fileId.toString())
        .setUri(url.value)
        .setMimeType(if (format == PlaybackStreamFormat.HLS) MimeTypes.APPLICATION_M3U8 else null)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setMediaType(
                    when (mediaType) {
                        PlaybackMediaType.VIDEO -> MediaMetadata.MEDIA_TYPE_VIDEO
                        PlaybackMediaType.AUDIO -> MediaMetadata.MEDIA_TYPE_MUSIC
                    },
                )
                .setExtras(
                    analyticsExtras(kind, offline).apply {
                        inFileSubtitleLanguage()?.let { putString(IN_FILE_SUBTITLE_LANGUAGE_KEY, it) }
                    },
                )
                .build(),
        )
        .setSubtitleConfigurations(subtitleConfigurations)
        .build()
}

internal fun Throwable.toMediaRequestFailureOrNull(): PlaybackFailure? {
    var current: Throwable? = this
    val visited = mutableSetOf<Throwable>()
    var networkFailure: HttpDataSource.HttpDataSourceException? = null
    while (current != null && visited.add(current)) {
        when (current) {
            is HttpDataSource.InvalidResponseCodeException -> httpFailure(current.responseCode)?.let { return it }

            is HttpDataSource.HttpDataSourceException ->
                if (current.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    current.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                ) {
                    networkFailure = current
                }
        }
        current = current.cause
    }
    return networkFailure?.let { PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(this)) }
}

private fun Throwable.httpFailure(status: Int?): PlaybackFailure? =
    when (status) {
        HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> PlaybackFailure.MediaCredentialUnavailable(this)
        HTTP_UNAVAILABLE -> PlaybackFailure.Putio(PutioFailure.ServerUnavailable(status, this))
        else -> null
    }

public fun PlaybackException.toPlaybackFailure(): PlaybackFailure =
    toMediaRequestFailureOrNull() ?: errorCodeFailureOrNull() ?: PlaybackFailure.Putio(PutioFailure.Unexpected(this))

private fun PlaybackException.errorCodeFailureOrNull(): PlaybackFailure? =
    when (errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            httpFailure(cause?.message?.relayedResponseCode())

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(this))

        in MEDIA_UNSUPPORTED_ERROR_CODES -> PlaybackFailure.MediaUnsupported(this)

        else -> null
    }

private val MEDIA_UNSUPPORTED_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
)

private val RELAYED_RESPONSE_CODE = Regex("""Response code: (\d{3})""")

internal fun String.relayedResponseCode(): Int? = RELAYED_RESPONSE_CODE.find(this)?.groupValues?.get(1)?.toIntOrNull()

public fun Double.toPlaybackMillis(): Long =
    (this * MILLIS_PER_SECOND)
        .coerceIn(0.0, Long.MAX_VALUE.toDouble())
        .roundToLong()

private fun String.toSubtitleMimeType(): String? =
    when (lowercase()) {
        "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
        "ssa", "ass" -> MimeTypes.TEXT_SSA
        "ttml" -> MimeTypes.APPLICATION_TTML
        else -> null
    }

private fun PlaybackSubtitle.toSubtitleMimeType(): String? =
    (format ?: url.encodedPath.substringAfterLast('.', missingDelimiterValue = "")).toSubtitleMimeType()
