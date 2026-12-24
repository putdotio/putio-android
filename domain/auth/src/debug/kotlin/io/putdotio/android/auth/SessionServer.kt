package io.putdotio.android.auth

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.putdotio.sdk.PutioConfig
import java.io.File
import java.io.IOException

/**
 * put.io, or a local put.io server when `adb shell setprop debug.putio.local_server
 * http://127.0.0.1:PORT` ran before the app started. `debug.putio.local_token` signs in to it.
 * The `verify*LocalServer` tasks fail a release that carries it.
 */
public class SessionServer internal constructor(
    context: Context,
    private val local: LocalServer?,
) {
    public val context: Context = if (local == null) context else LocalServerContext(context)

    public val tokenStore: AuthTokenStore =
        if (local == null) KeystoreAuthTokenStore(context) else LocalTokenStore(local.token)

    public fun configure(config: PutioConfig): PutioConfig =
        if (local == null) config else config.copy(baseUrl = local.apiUrl, uploadBaseUrl = local.apiUrl)

    public companion object {
        public fun of(context: Context): SessionServer =
            SessionServer(context, LocalServer.parse(property(ADDRESS_PROPERTY), property(TOKEN_PROPERTY)))

        private fun property(name: String): String =
            try {
                ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }
            } catch (_: IOException) {
                "" // Robolectric runs where no getprop exists.
            }
    }
}

internal class LocalServer private constructor(val apiUrl: String, val token: AccessToken?) {
    companion object {
        private val ADDRESS = Regex("""http://(127\.0\.0\.1|localhost):([1-9]\d{0,4})""")

        fun parse(address: String, token: String): LocalServer? {
            if (address.isEmpty()) return null
            val port = ADDRESS.matchEntire(address)?.groupValues?.get(2)?.toInt()
            require(port != null && port <= MAX_PORT) {
                "$ADDRESS_PROPERTY takes http://127.0.0.1:PORT or http://localhost:PORT"
            }
            return LocalServer("$address/v2/", AccessToken.parse(token))
        }
    }
}

private class LocalTokenStore(private var token: AccessToken?) : AuthTokenStore {
    override suspend fun read(): AccessToken? = token

    override suspend fun write(accessToken: AccessToken) {
        token = accessToken
    }

    override suspend fun clear() {
        token = null
    }
}

private class LocalServerContext(base: Context) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun getPackageName(): String = "${baseContext.packageName}.$PREFIX"

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        baseContext.getSharedPreferences("$PREFIX.$name", mode)

    override fun getDatabasePath(name: String): File = baseContext.getDatabasePath("$PREFIX.$name")

    override fun deleteDatabase(name: String): Boolean = baseContext.deleteDatabase("$PREFIX.$name")

    override fun getNoBackupFilesDir(): File = File(baseContext.noBackupFilesDir, PREFIX).apply { mkdirs() }

    private companion object {
        const val PREFIX = "putio_local_server"
    }
}

private const val MAX_PORT = 65_535
private const val ADDRESS_PROPERTY = "debug.putio.local_server"
private const val TOKEN_PROPERTY = "debug.putio.local_token"
