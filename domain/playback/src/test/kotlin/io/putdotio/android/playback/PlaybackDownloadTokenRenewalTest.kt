package io.putdotio.android.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.sdk.account.AccountDownloadToken
import io.putdotio.sdk.errors.PutioRequestData
import io.putdotio.sdk.errors.PutioTransportException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlaybackDownloadTokenRenewalTest {
    private val server = TokenServer(accepted = setOf(SECOND))
    private val renewals = AtomicInteger()

    @Test
    fun hlsSegmentsCarryingTheRefusedTokenRenewOnlyOnce() {
        val factory = server.factory().renewingDownloadTokens { renewals.incrementAndGet(); token(SECOND) }

        factory.open("https://api.put.io/v2/files/9/hls/media.m3u8?oauth_token=$FIRST")
        factory.open("https://s1.put.io/hls/9/segment1.ts?oauth_token=$FIRST")
        factory.open("https://s1.put.io/hls/9/segment2.ts?oauth_token=$FIRST")

        assertEquals(1, renewals.get())
        assertEquals(listOf(FIRST, SECOND, SECOND, SECOND), server.sent)
    }

    @Test
    fun aRenewedTokenRefusedLaterRenewsAgainForEveryEarlierToken() {
        val tokens = ArrayDeque(listOf(SECOND, THIRD))
        val server = TokenServer(accepted = setOf(SECOND))
        val factory = server.factory().renewingDownloadTokens { tokens.removeFirst().let(::token) }

        factory.open("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")
        server.accepted = setOf(THIRD)
        factory.open("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")
        factory.open("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")

        assertEquals(listOf(FIRST, SECOND, SECOND, THIRD, THIRD), server.sent)
    }

    @Test
    fun theRefusalStandsWhenNoNewTokenComesBack() {
        val unchanged = server.factory().renewingDownloadTokens { token(FIRST) }
        val signedOut = server.factory().renewingDownloadTokens { null }
        val failing = server.factory().renewingDownloadTokens {
            throw PutioTransportException(PutioRequestData("GET", ACCOUNT_URL), IOException("offline"))
        }

        for (factory in listOf(unchanged, signedOut, failing)) {
            val refused = assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) {
                factory.open("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")
            }
            assertEquals(HTTP_UNAUTHORIZED, refused.responseCode)
        }
        assertEquals(List(3) { FIRST }, server.sent)
    }

    @Test
    fun onlyAPutioUnauthorizedResponseRenewsTheToken() {
        val forbidden = TokenServer(accepted = emptySet(), refusal = HTTP_FORBIDDEN)
        val renewing: (TokenServer) -> DataSource.Factory = { server ->
            server.factory().renewingDownloadTokens { renewals.incrementAndGet(); token(SECOND) }
        }

        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) {
            renewing(forbidden).open("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")
        }
        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) {
            renewing(server).open("https://media.example.invalid/stream?oauth_token=$FIRST")
        }

        assertEquals(0, renewals.get())
    }

    @Test
    fun responseHeadersReachThePlayerAfterARenewal() {
        val source = server.factory().renewingDownloadTokens { token(SECOND) }.createDataSource()

        source.open(DataSpec(Uri.parse("https://api.put.io/v2/files/9/stream?oauth_token=$FIRST")))

        assertEquals(mapOf("Content-Type" to listOf("video/x-matroska")), source.responseHeaders)
    }

    private fun DataSource.Factory.open(uri: String) {
        createDataSource().run {
            try {
                open(DataSpec(Uri.parse(uri)))
            } finally {
                close()
            }
        }
    }

    private class TokenServer(
        @Volatile var accepted: Set<String>,
        private val refusal: Int = HTTP_UNAUTHORIZED,
    ) {
        val sent = mutableListOf<String?>()

        fun factory(): DataSource.Factory = DataSource.Factory {
            object : BaseDataSource(true) {
                private var uri: Uri? = null

                override fun open(dataSpec: DataSpec): Long {
                    uri = dataSpec.uri
                    val token = dataSpec.uri.getQueryParameter("oauth_token")
                    sent += token
                    if (token !in accepted) {
                        throw HttpDataSource.InvalidResponseCodeException(
                            refusal, null, null, emptyMap(), dataSpec, ByteArray(0),
                        )
                    }
                    return 0
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1

                override fun getUri(): Uri? = uri

                override fun getResponseHeaders() = mapOf("Content-Type" to listOf("video/x-matroska"))

                override fun close() {
                    uri = null
                }
            }
        }
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val FIRST = "first-download-token"
        const val SECOND = "second-download-token"
        const val THIRD = "third-download-token"
        const val ACCOUNT_URL = "https://api.put.io/v2/account/info"

        fun token(value: String) = AccountDownloadToken(value)
    }
}
