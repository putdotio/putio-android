package io.putdotio.android.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackLoadErrorPolicyTest {
    private val policy = PlaybackLoadErrorPolicy()

    @Test
    fun onlyHlsMediaSegmentsGetThreeRetriesForNotFound() {
        fun media(type: Int, mime: String) = MediaLoadData(
            type,
            C.TRACK_TYPE_VIDEO,
            Format.Builder().setContainerMimeType(mime).build(),
            C.SELECTION_REASON_UNKNOWN,
            null,
            2_000L,
            3_000L,
        )
        val segment = media(C.DATA_TYPE_MEDIA, MimeTypes.APPLICATION_M3U8)
        val missing = httpStatus(HttpURLConnection.HTTP_NOT_FOUND)
        val delays = (1..5).map { policy.getRetryDelayMsFor(loadError(missing, it, segment)) }
        assertEquals(listOf(500L, 1_000L, 2_000L, C.TIME_UNSET, C.TIME_UNSET), delays)
        for (other in listOf(
            media(C.DATA_TYPE_MANIFEST, MimeTypes.APPLICATION_M3U8),
            media(C.DATA_TYPE_DRM, MimeTypes.APPLICATION_M3U8),
            media(C.DATA_TYPE_MEDIA, MimeTypes.VIDEO_MP4),
        )) {
            assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadError(missing, 1, other)))
        }
        for (status in listOf(400, 401, 403, 410)) {
            assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadError(httpStatus(status), 1, segment)))
        }
    }

    @Test
    fun permanentClientHttpErrorsFailFastInsteadOfWastingRetries() {
        val defaultPolicy = DefaultLoadErrorHandlingPolicy()
        listOf(
            HttpURLConnection.HTTP_BAD_REQUEST,
            HttpURLConnection.HTTP_UNAUTHORIZED,
            HttpURLConnection.HTTP_FORBIDDEN,
            HttpURLConnection.HTTP_NOT_FOUND,
            HttpURLConnection.HTTP_GONE,
        ).forEach { status ->
            val error = loadError(httpStatus(status), errorCount = 1)
            assertNotEquals(
                "Baseline Media3 retries HTTP $status",
                C.TIME_UNSET,
                defaultPolicy.getRetryDelayMsFor(error),
            )
            assertEquals("Expected fail-fast for HTTP $status", C.TIME_UNSET, policy.getRetryDelayMsFor(error))
        }
    }

    @Test
    fun transientServerAndNetworkErrorsUseBoundedExponentialBackoff() {
        val transientErrors = listOf(
            httpStatus(HttpURLConnection.HTTP_BAD_GATEWAY),
            httpStatus(HttpURLConnection.HTTP_UNAVAILABLE),
            SocketTimeoutException("timed out"),
            IOException("connection reset"),
        )
        transientErrors.forEach { exception ->
            assertEquals(500L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 1)))
            assertEquals(1_000L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 2)))
            assertEquals(2_000L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 3)))
            assertEquals(4_000L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 4)))
            assertEquals(8_000L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 5)))
            assertEquals(8_000L, policy.getRetryDelayMsFor(loadError(exception, errorCount = 9)))
        }
        assertEquals(4, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }

    @Test
    fun parserErrorsStayNonRetryableAndBadGatewayIsFallbackEligible() {
        val parserError = ParserException.createForMalformedContainer("bad container", null)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadError(parserError, errorCount = 1)))

        val badGateway = httpStatus(HttpURLConnection.HTTP_BAD_GATEWAY)
        assertFalse(
            DefaultLoadErrorHandlingPolicy().getFallbackSelectionFor(
                LoadErrorHandlingPolicy.FallbackOptions(1, 0, 2, 0),
                loadError(badGateway, errorCount = 1),
            ) != null,
        )
        assertTrue(
            policy.getFallbackSelectionFor(
                LoadErrorHandlingPolicy.FallbackOptions(1, 0, 2, 0),
                loadError(badGateway, errorCount = 1),
            ) != null,
        )
    }

    private fun httpStatus(status: Int): HttpDataSource.InvalidResponseCodeException =
        HttpDataSource.InvalidResponseCodeException(
            status,
            null,
            null,
            emptyMap(),
            DataSpec(Uri.parse("https://media.example.invalid/hls/media.m3u8")),
            ByteArray(0),
        )

    private fun loadError(
        exception: IOException,
        errorCount: Int,
        media: MediaLoadData = MediaLoadData(C.DATA_TYPE_MEDIA),
    ): LoadErrorHandlingPolicy.LoadErrorInfo =
        LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(1L, DataSpec(Uri.parse("https://media.example.invalid/hls/media.m3u8")), 0L),
            media,
            exception,
            errorCount,
        )
}
