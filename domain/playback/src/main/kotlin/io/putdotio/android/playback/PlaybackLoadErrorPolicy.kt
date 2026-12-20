package io.putdotio.android.playback

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.net.HttpURLConnection

@UnstableApi
internal class PlaybackLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(MINIMUM_LOADABLE_RETRY_COUNT) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = loadErrorInfo.exception.causeChain().responseStatus()
        val nonRetryable = status in NON_RETRYABLE_HTTP_STATUSES ||
            (status == HttpURLConnection.HTTP_NOT_FOUND && !loadErrorInfo.canRetryMissingSegment()) ||
            super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET
        if (nonRetryable) return C.TIME_UNSET
        val shift = (loadErrorInfo.errorCount - 1).coerceIn(0, MAX_RETRY_SHIFT)
        return minOf(INITIAL_RETRY_DELAY_MS shl shift, MAX_RETRY_DELAY_MS)
    }

    private fun LoadErrorHandlingPolicy.LoadErrorInfo.canRetryMissingSegment(): Boolean =
        mediaLoadData.dataType == C.DATA_TYPE_MEDIA &&
            mediaLoadData.trackFormat?.containerMimeType == MimeTypes.APPLICATION_M3U8 &&
            errorCount <= MAX_MISSING_SEGMENT_RETRIES

    override fun isEligibleForFallback(exception: IOException): Boolean =
        super.isEligibleForFallback(exception) ||
            (exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode ==
            HttpURLConnection.HTTP_BAD_GATEWAY

    private companion object {
        const val MINIMUM_LOADABLE_RETRY_COUNT = 4
        const val MAX_MISSING_SEGMENT_RETRIES = 3
        const val INITIAL_RETRY_DELAY_MS = 500L
        const val MAX_RETRY_DELAY_MS = 8_000L
        const val MAX_RETRY_SHIFT = 4
        val NON_RETRYABLE_HTTP_STATUSES = setOf(
            HttpURLConnection.HTTP_BAD_REQUEST,
            HttpURLConnection.HTTP_UNAUTHORIZED,
            HttpURLConnection.HTTP_FORBIDDEN,
            HttpURLConnection.HTTP_GONE,
        )
    }
}
