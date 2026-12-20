package io.putdotio.android.auth

import io.putdotio.android.account.inactiveAccountNotice
import io.putdotio.android.support.SupportHash
import io.putdotio.android.support.chatConfigured
import io.putdotio.android.toAccountStorage
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.account.AccountInfo
import io.putdotio.sdk.account.AccountInfoQuery
import io.putdotio.sdk.errors.PutioException

internal interface AuthSessionGateway {
    fun buildLoginUrl(
        redirectUri: String,
        state: String,
    ): String

    fun setAccessToken(accessToken: AccessToken)

    fun clearAccessToken()

    suspend fun validateSession(): SessionValidationResult
}

internal sealed interface SessionValidationResult {
    data class Valid(
        val account: MobileAccount,
    ) : SessionValidationResult

    data class Rejected(
        val reason: SessionRejectionReason,
        val cause: Throwable? = null,
    ) : SessionValidationResult

    data class Unavailable(
        val cause: Throwable,
    ) : SessionValidationResult
}

internal sealed interface SessionRejectionReason {
    data object ValidateReturnedFalse : SessionRejectionReason

    data object Unauthorized : SessionRejectionReason
}

internal class PutioAuthSessionGateway(
    private val boundary: PutioSdkAuthBoundary,
) : AuthSessionGateway {
    constructor(client: PutioClient, onTokenChanged: (String?) -> Unit = {}) :
        this(PutioClientAuthBoundary(client, onTokenChanged))

    override fun buildLoginUrl(
        redirectUri: String,
        state: String,
    ): String = boundary.buildLoginUrl(redirectUri, state)

    override fun setAccessToken(accessToken: AccessToken) {
        boundary.setAccessToken(accessToken.reveal())
    }

    override fun clearAccessToken() {
        boundary.clearAccessToken()
    }

    override suspend fun validateSession(): SessionValidationResult =
        try {
            if (!boundary.validateToken()) {
                SessionValidationResult.Rejected(SessionRejectionReason.ValidateReturnedFalse)
            } else {
                SessionValidationResult.Valid(boundary.getAccountInfo().toMobileAccount())
            }
        } catch (error: PutioException) {
            if (error.isAuthoritativeAuthRejection()) {
                SessionValidationResult.Rejected(SessionRejectionReason.Unauthorized, error)
            } else {
                SessionValidationResult.Unavailable(error)
            }
        }
}

internal interface PutioSdkAuthBoundary {
    fun buildLoginUrl(
        redirectUri: String,
        state: String,
    ): String

    fun setAccessToken(accessToken: String)

    fun clearAccessToken()

    suspend fun validateToken(): Boolean

    suspend fun getAccountInfo(): AccountInfo
}

private class PutioClientAuthBoundary(
    private val client: PutioClient,
    private val onTokenChanged: (String?) -> Unit,
) : PutioSdkAuthBoundary {
    override fun buildLoginUrl(
        redirectUri: String,
        state: String,
    ): String = client.auth.buildLoginUrl(redirectUri = redirectUri, state = state)

    override fun setAccessToken(accessToken: String) {
        client.setAccessToken(accessToken)
        onTokenChanged(accessToken)
    }

    override fun clearAccessToken() {
        client.clearAccessToken()
        onTokenChanged(null)
    }

    override suspend fun validateToken(): Boolean = client.auth.validateToken().result

    override suspend fun getAccountInfo(): AccountInfo =
        if (chatConfigured) client.account.getInfo(AccountInfoQuery(intercom = true, platform = "android"))
        else client.account.getInfo()
}

private fun AccountInfo.toMobileAccount(): MobileAccount =
    MobileAccount(
        userId = userId,
        username = username,
        email = mail,
        historyEnabled = settings.historyEnabled,
        avatarUrl = avatarUrl,
        storage = toAccountStorage(),
        inactiveNotice = inactiveAccountNotice(),
        diagnosticsEnabled = settings.diagnosticsEnabled,
        productAnalyticsEnabled = settings.productAnalyticsEnabled,
        supportHash = SupportHash.parse(userHash),
    )
