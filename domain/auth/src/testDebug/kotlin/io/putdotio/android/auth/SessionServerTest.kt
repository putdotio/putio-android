package io.putdotio.android.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.PutioConfig
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.net.HttpURLConnection.HTTP_MOVED_TEMP
import java.net.HttpURLConnection.HTTP_OK
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SessionServerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val local = checkNotNull(LocalServer.parse("http://127.0.0.1:7888", "local-token"))
    private val sent = CopyOnWriteArrayList<Request>()

    @Before
    fun installAgain() {
        for (name in listOf("putio_local_server", AUTH_PREFERENCES_NAME)) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        context.dataDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    @Test
    fun aRefusedMediaRedirectFailsTheProofEvenWhenTheCallerHandlesTheFailure() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val address = "http://127.0.0.1:${server.address.port}"
        val routes = checkNotNull(LocalServer.parse(address, ""))
        val http = OkHttpClient.Builder().proxySelector(routes).build()
        server.createContext("/stream") {
            it.responseHeaders.add("Location", "http://127.0.0.1:1/media")
            it.sendResponseHeaders(HTTP_MOVED_TEMP, -1)
            it.close()
        }
        server.start()
        try {
            routes.checkRequests(address)
            val request = Request.Builder().url("$address/stream").build()
            val failure = assertThrows(IllegalStateException::class.java) { http.newCall(request).execute().close() }
            assertEquals("Refused a request outside the local server", failure.message)
            assertThrows(IllegalStateException::class.java) { routes.checkRequests(address) }
            assertThrows(IllegalStateException::class.java) { routes.select(URI("https://example.invalid")) }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun acceptsOnlyThisMachine() {
        assertNull(LocalServer.parse("", "local-token"))
        for (address in listOf("http://127.0.0.1:7888", "http://localhost:7888")) {
            val config = checkNotNull(LocalServer.parse(address, "")).configure(PutioConfig())
            assertEquals("$address/v2/", config.baseUrl)
            assertEquals("$address/v2/", config.uploadBaseUrl)
        }
        for (address in listOf(
            "http://127.0.0.1", "https://127.0.0.1:7888", "http://example.com:7888",
            "http://127.0.0.1:7888@example.com", "http://127.0.0.1:7888.example.com",
            "http://127.0.0.1.example.com:7888", "http://127x0.0.1:7888", "http://10.0.0.2:7888",
            "http://127.0.0.1:7888/v2", "http://127.0.0.1:0",
            "http://127.0.0.1:65536",
        )) {
            assertThrows(address, IllegalArgumentException::class.java) { LocalServer.parse(address, "") }
        }
    }

    @Test
    fun aFreshInstallKeepsTheServerOfItsFirstStart() = runTest {
        start(local)
        start(checkNotNull(LocalServer.parse("http://localhost:7889", "")))
        assertEquals(listOf("127.0.0.1", "localhost"), sent.map { it.url.host })

        installAgain()
        start(null)
        start(null)
        assertEquals(listOf("api.put.io", "api.put.io"), sent.drop(2).map { it.url.host })
    }

    @Test
    fun anInstallWithARealSignInRefusesTheLocalServer() = runTest {
        start(null)
        sent.clear()
        assertRefused(local)

        installAgain()
        ScriptedKeystoreTokenStorage(context.getSharedPreferences(AUTH_PREFERENCES_NAME, Context.MODE_PRIVATE))
            .store.write(checkNotNull(AccessToken.parse("saved-by-a-build-without-the-check")))
        assertRefused(local)

        installAgain()
        context.openOrCreateDatabase("RKStorage", Context.MODE_PRIVATE, null).close()
        assertRefused(local)
    }

    @Test
    fun anInstallOfTheLocalServerRefusesPutio() = runTest {
        start(local)
        sent.clear()
        assertRefused(null)
    }

    private suspend fun assertRefused(server: LocalServer?) {
        val refusal = runCatching { start(server) }.exceptionOrNull()
        assertTrue("$refusal", refusal is IllegalStateException && "fresh emulator" in refusal.message.orEmpty())
        assertEquals(emptyList<Request>(), sent)
    }

    /** Opens the install and sends a first request, as an app does. Nothing leaves the test. */
    private suspend fun start(server: LocalServer?) {
        requireInstallFor(server, context)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            sent += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(HTTP_OK).message("OK")
                .body("""{"status":"OK"}""".toResponseBody()).build()
        }.build()
        val config = PutioConfig().let { server?.configure(it) ?: it }
        PutioAuthTokenRevoker(PutioClient(config, okHttpClient = http))
            .revoke(checkNotNull(AccessToken.parse("a-token")))
    }
}
