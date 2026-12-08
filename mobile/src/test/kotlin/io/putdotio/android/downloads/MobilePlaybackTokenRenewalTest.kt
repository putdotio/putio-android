package io.putdotio.android.downloads

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.auth.MediaDownloadToken
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.PutioConfig
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MobilePlaybackTokenRenewalTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val downloads = MobileDownloadCache.get(context)
    private val network = downloads.httpClient
    private val sentTokens = CopyOnWriteArrayList<String?>()
    private val servedUrls = CopyOnWriteArrayList<String>()

    @After
    fun tearDown() {
        downloads.httpClient = network
        downloads.downloadToken = null
    }

    @Test
    fun aRefusedStreamTokenIsRenewedOnceAndTheRequestRetried() {
        signIn()
        val playback = downloads.playbackFactory { USER_ID }

        assertEquals("media", read(playback, STALE_STREAM))
        assertEquals("media", read(playback, STALE_STREAM))

        assertEquals(listOf(STALE_TOKEN, FRESH_TOKEN, FRESH_TOKEN), sentTokens)
    }

    @Test
    fun aRenewedRequestKeepsItsOtherQueryParameters() {
        signIn()

        read(downloads.playbackFactory { USER_ID }, STALE_STREAM)

        assertEquals(STALE_STREAM.replace(STALE_TOKEN, FRESH_TOKEN), servedUrls.last())
    }

    @Test
    fun aSignedOutPlayerKeepsTheRefusal() {
        downloads.httpClient = mediaServer()

        val refused = assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) {
            read(downloads.playbackFactory { USER_ID }, STALE_STREAM)
        }

        assertEquals(HTTP_UNAUTHORIZED, refused.responseCode)
        assertEquals(listOf(STALE_TOKEN), sentTokens)
    }

    private fun signIn() {
        val client = PutioClient(PutioConfig(accessToken = ACCESS_TOKEN), mediaServer())
        downloads.downloadToken = MediaDownloadToken.from(client)
        downloads.markSessionSettled()
        downloads.httpClient = mediaServer()
    }

    private fun read(factory: DataSource.Factory, uri: String): String =
        DataSourceInputStream(factory.createDataSource(), DataSpec(uri.toUri())).use { String(it.readBytes()) }

    private fun mediaServer(): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                val account = request.url.encodedPath.endsWith("/account/info")
                val token = request.url.queryParameter("oauth_token")
                if (!account) {
                    sentTokens += token
                    servedUrls += request.url.toString()
                }
                val code = if (account || token == FRESH_TOKEN) HTTP_OK else HTTP_UNAUTHORIZED
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == HTTP_OK) "OK" else "Unauthorized")
                    .body((if (account) ACCOUNT else "media").toResponseBody())
                    .build()
            },
        ).build()

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val USER_ID = 42L
        const val ACCESS_TOKEN = "oauth-access-token"
        const val STALE_TOKEN = "refused-download-token"
        const val FRESH_TOKEN = "fresh-download-token"
        const val STALE_STREAM = "https://api.put.io/v2/files/9/hls/media.m3u8" +
            "?subtitle_key=all&oauth_token=$STALE_TOKEN&max_subtitle_count=-1"
        const val ACCOUNT = """{
            "status":"OK","info":{
                "user_id":42,"username":"test-user","mail":"test@example.invalid",
                "avatar_url":"","account_status":"active","download_token":"$FRESH_TOKEN",
                "disk":{"avail":90,"size":100,"used":10},"settings":{"sort_by":"NAME_ASC","trash_enabled":true}
            }
        }"""
    }
}
