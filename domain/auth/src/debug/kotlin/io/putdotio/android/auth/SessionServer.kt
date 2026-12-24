package io.putdotio.android.auth

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import io.putdotio.sdk.PutioConfig
import java.io.File
import java.io.IOException

/**
 * put.io, or a local put.io server when `adb shell setprop debug.putio.local_server
 * http://127.0.0.1:PORT` ran before the app started. `debug.putio.local_token` signs in to it.
 * An installed app belongs to one of the two for good, so downloads, history and other saved data
 * of a real account never meet the local server.
 * The `verify*NoLocalServer` tasks fail a release that carries it.
 */
public object SessionServer {
    private val local: LocalServer? by lazy {
        LocalServer.parse(property(ADDRESS_PROPERTY), property(TOKEN_PROPERTY))
    }

    public fun configure(config: PutioConfig): PutioConfig = local?.configure(config) ?: config

    public fun tokenStore(context: Context): AuthTokenStore =
        local?.let { LocalTokenStore(it.token) } ?: KeystoreAuthTokenStore(context)

    internal fun open(context: Context): Unit = requireInstallFor(local, context)

    private fun property(name: String): String =
        try {
            ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }
        } catch (_: IOException) {
            "" // Robolectric runs where no getprop exists.
        }
}

/** Android creates providers before the application, so a refused start runs nothing of the app. */
internal class SessionServerProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        SessionServer.open(checkNotNull(context))
        return true
    }

    override fun query(
        uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}

internal fun requireInstallFor(local: LocalServer?, context: Context) {
    val fresh = listOf("shared_prefs", "databases", "files", "no_backup")
        .all { File(context.dataDir, it).list().isNullOrEmpty() }
    val install = context.getSharedPreferences(INSTALL_PREFERENCES_NAME, Context.MODE_PRIVATE)
    val ownsInstall = if (install.contains(OWNS_INSTALL)) install.getBoolean(OWNS_INSTALL, false) else null
    if (local != null) {
        check(ownsInstall == true || fresh) {
            "This app already ran with put.io. Uninstall it or use a fresh emulator, then start it with " +
                "$ADDRESS_PROPERTY."
        }
    } else {
        check(ownsInstall != true) {
            "This app belongs to a local server. Set $ADDRESS_PROPERTY, or uninstall the app or use a fresh emulator " +
                "to use put.io."
        }
    }
    if (ownsInstall == null) {
        check(install.edit().putBoolean(OWNS_INSTALL, local != null).commit()) { "The app could not save its server" }
    }
}

internal class LocalServer private constructor(private val apiUrl: String, val token: AccessToken?) {
    fun configure(config: PutioConfig): PutioConfig = config.copy(baseUrl = apiUrl, uploadBaseUrl = apiUrl)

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

internal class LocalTokenStore(private var token: AccessToken?) : AuthTokenStore {
    override suspend fun read(): AccessToken? = token

    override suspend fun write(accessToken: AccessToken) {
        token = accessToken
    }

    override suspend fun clear() {
        token = null
    }
}

private const val MAX_PORT = 65_535
private const val ADDRESS_PROPERTY = "debug.putio.local_server"
private const val TOKEN_PROPERTY = "debug.putio.local_token"
private const val INSTALL_PREFERENCES_NAME = "putio_local_server"
private const val OWNS_INSTALL = "owns_install"
