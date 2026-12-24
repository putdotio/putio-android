package io.putdotio.android.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.sdk.PutioConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SessionServerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun withoutTheSettingTheAppKeepsPutioAndItsOwnStores() {
        val server = SessionServer(context, LocalServer.parse("", "local-token"))
        val config = PutioConfig()

        assertSame(config, server.configure(config))
        assertSame(context, server.context)
        assertTrue(server.tokenStore is KeystoreAuthTokenStore)
    }

    @Test
    fun acceptsOnlyThisMachine() {
        for (address in listOf("http://127.0.0.1:7888", "http://localhost:7888")) {
            val config = SessionServer(context, LocalServer.parse(address, "")).configure(PutioConfig())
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
    fun aRealSignInStaysOutOfReachOfTheLocalServer() = runTest {
        val preferences = context.getSharedPreferences(AUTH_PREFERENCES_NAME, Context.MODE_PRIVATE)
        val signIn = ScriptedKeystoreTokenStorage(preferences)
        val realToken = checkNotNull(AccessToken.parse("real-sign-in-token"))
        signIn.store.write(realToken)
        check(preferences.edit().putString(pendingRevocationTokenKey(0), signIn.record).commit())
        val before = preferences.all.toMap()

        for (token in listOf("local-token", "")) {
            val server = SessionServer(context, LocalServer.parse("http://127.0.0.1:7888", token))

            assertEquals(token.ifEmpty { null }, server.tokenStore.read()?.reveal())
            for (pending in KeystoreAuthTokenStore.pendingRevocations(server.context)) assertNull(pending.read())
            for (view in listOf(server.context, server.context.applicationContext)) {
                assertTrue(view.getSharedPreferences(AUTH_PREFERENCES_NAME, Context.MODE_PRIVATE).all.isEmpty())
                assertNotEquals(context.getDatabasePath("RKStorage"), view.getDatabasePath("RKStorage"))
                assertNotEquals(context.noBackupFilesDir, view.noBackupFilesDir)
                assertNotEquals(authTokenKeyAlias(context.packageName), authTokenKeyAlias(view.packageName))
            }

            server.tokenStore.write(checkNotNull(AccessToken.parse("another-local-token")))
            server.tokenStore.clear()
            assertNull(server.tokenStore.read())
        }

        assertEquals(before, preferences.all)
        assertEquals(realToken.reveal(), signIn.store.read()?.reveal())
    }
}
