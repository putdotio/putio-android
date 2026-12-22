package io.putdotio.android.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import io.putdotio.sdk.account.AccountDownloadToken
import io.putdotio.sdk.errors.PutioException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@UnstableApi
public fun DataSource.Factory.renewingDownloadTokens(
    renew: suspend (refused: AccountDownloadToken) -> AccountDownloadToken?,
): DataSource.Factory {
    val renewals = DownloadTokenRenewals(renew)
    return DataSource.Factory { RenewingDownloadTokenDataSource(createDataSource(), renewals) }
}

internal class DownloadTokenRenewals(
    private val renew: suspend (refused: AccountDownloadToken) -> AccountDownloadToken?,
) {
    private val mutex = Mutex()
    private val renewed = ConcurrentHashMap<AccountDownloadToken, AccountDownloadToken>()

    fun current(sent: AccountDownloadToken): AccountDownloadToken = renewed[sent] ?: sent

    suspend fun after(refused: AccountDownloadToken): AccountDownloadToken? =
        mutex.withLock {
            renewed[refused] ?: renew(refused)?.takeIf { it != refused }?.also { fresh ->
                renewed.replaceAll { _, current -> if (current == refused) fresh else current }
                renewed[refused] = fresh
            }
        }
}

@UnstableApi
internal class RenewingDownloadTokenDataSource(
    private val upstream: DataSource,
    private val renewals: DownloadTokenRenewals,
) : DataSource by upstream {
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun open(dataSpec: DataSpec): Long {
        val sent = dataSpec.uri.downloadToken() ?: return upstream.open(dataSpec)
        val current = renewals.current(sent)
        val spec = if (current == sent) dataSpec else dataSpec.withDownloadToken(sent, current)
        return try {
            upstream.open(spec)
        } catch (refused: HttpDataSource.InvalidResponseCodeException) {
            if (refused.responseCode != HTTP_UNAUTHORIZED) throw refused
            val fresh = renewed(current, refused) ?: throw refused
            upstream.close()
            upstream.open(dataSpec.withDownloadToken(sent, fresh))
        }
    }

    private fun renewed(
        refused: AccountDownloadToken,
        failure: HttpDataSource.InvalidResponseCodeException,
    ): AccountDownloadToken? =
        try {
            runBlocking { renewals.after(refused) }
        } catch (error: PutioException) {
            failure.addSuppressed(error)
            null
        } catch (error: IOException) {
            failure.addSuppressed(error)
            null
        }
}

private fun Uri.downloadToken(): AccountDownloadToken? =
    host?.takeIf { it == PUTIO_HOST || it.endsWith(".$PUTIO_HOST") }
        ?.let { getQueryParameter(DOWNLOAD_TOKEN_QUERY) }
        ?.takeIf(String::isNotBlank)
        ?.let(::AccountDownloadToken)

@UnstableApi
private fun DataSpec.withDownloadToken(sent: AccountDownloadToken, fresh: AccountDownloadToken): DataSpec {
    val query = uri.encodedQuery.orEmpty().split('&').joinToString("&") { part ->
        if (part == "$DOWNLOAD_TOKEN_QUERY=${sent.value}") "$DOWNLOAD_TOKEN_QUERY=${Uri.encode(fresh.value)}" else part
    }
    return withUri(uri.buildUpon().encodedQuery(query).build())
}

private const val PUTIO_HOST = "put.io"
private const val DOWNLOAD_TOKEN_QUERY = "oauth_token"
private const val HTTP_UNAUTHORIZED = 401
