package io.putdotio.android.auth

import android.content.Context
import io.putdotio.android.downloads.removeAccountDownloads
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class MobileExit(val userId: Long, val removeDownloads: Boolean, val grant: String) {
    fun matches(token: AccessToken): Boolean = grant == fingerprint(token)

    companion object {
        fun forSession(userId: Long, removeDownloads: Boolean, token: AccessToken): MobileExit =
            MobileExit(userId, removeDownloads, fingerprint(token))

        private fun fingerprint(token: AccessToken): String =
            MessageDigest.getInstance("SHA-256").digest(token.reveal().toByteArray()).toHexString()
    }
}

internal interface MobileExits {
    suspend fun read(): MobileExit?
    suspend fun record(exit: MobileExit)
    suspend fun removeDownloads(userId: Long)
    suspend fun clear()
}

internal class StoredMobileExits(private val context: Context) : MobileExits {
    private val file = File(context.noBackupFilesDir, "pending-exit")

    override suspend fun read(): MobileExit? = withContext(Dispatchers.IO) {
        val fields = try {
            Files.readAllLines(file.toPath())
        } catch (_: NoSuchFileException) {
            return@withContext null
        }
        if (fields.size != FIELD_COUNT) throw IOException("Incomplete pending exit")
        val id = fields[0].toLongOrNull()?.takeIf { it > 0 }
        val remove = fields[1].toBooleanStrictOrNull()
        if (id == null || remove == null || !GRANT.matches(fields[2])) {
            throw IOException("Invalid pending exit")
        }
        MobileExit(id, remove, fields[2])
    }

    override suspend fun record(exit: MobileExit): Unit = withContext(Dispatchers.IO) {
        val staged = File(file.parentFile, "pending-exit.tmp")
        staged.outputStream().use {
            it.write("${exit.userId}\n${exit.removeDownloads}\n${exit.grant}".toByteArray())
            it.fd.sync()
        }
        Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Unit
    }

    override suspend fun removeDownloads(userId: Long) = removeAccountDownloads(context, userId)

    override suspend fun clear() {
        withContext(Dispatchers.IO) { Files.deleteIfExists(file.toPath()) }
    }

    private companion object {
        const val FIELD_COUNT = 3
        val GRANT = Regex("[0-9a-f]{64}")
    }
}
