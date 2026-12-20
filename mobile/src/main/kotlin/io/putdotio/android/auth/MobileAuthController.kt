package io.putdotio.android.auth

import java.io.IOException
import io.putdotio.android.AccountStorage
import io.putdotio.android.account.InactiveAccountNotice
import io.putdotio.android.support.SupportHash
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class MobileAccount(
    val userId: Long,
    val username: String,
    val email: String,
    val historyEnabled: Boolean = false,
    val avatarUrl: String? = null,
    val storage: AccountStorage = AccountStorage(),
    val inactiveNotice: InactiveAccountNotice? = null,
    val diagnosticsEnabled: Boolean = true,
    val productAnalyticsEnabled: Boolean = false,
    val supportHash: SupportHash? = null,
)

@JvmInline
value class MobileAuthSessionId internal constructor(
    val value: Long,
)

internal sealed interface MobileAuthState {
    data object Initializing : MobileAuthState

    data object RestoringSession : MobileAuthState

    data class SignedOut(
        val reason: MobileSignedOutReason? = null,
    ) : MobileAuthState

    data object AwaitingOAuthCallback : MobileAuthState

    data class ValidatingSession(
        val source: SessionValidationSource,
    ) : MobileAuthState

    data class ValidationUnavailable(
        val source: SessionValidationSource,
    ) : MobileAuthState

    data class SignedIn(
        val account: MobileAccount,
        val sessionId: MobileAuthSessionId,
        val validated: Boolean = true,
    ) : MobileAuthState

    data object SigningOut : MobileAuthState
}

internal sealed interface MobileSignedOutReason {
    data object SessionExpired : MobileSignedOutReason

    data object SignInFailed : MobileSignedOutReason

    data object AuthTabBrowserMissing : MobileSignedOutReason

    data object ChromeStoreUnavailable : MobileSignedOutReason

    data object OAuthNotConfigured : MobileSignedOutReason

    data object SecureStorageUnavailable : MobileSignedOutReason
}

internal enum class SessionValidationSource {
    RESTORE,
    OAUTH_CALLBACK,

    DEVICE_LINK,
    RETRY,
}

internal enum class OAuthCallbackHandlingResult {
    ACCEPTED,
    REJECTED,
}

// One mutex and one state flow serialize every auth transition; splitting the operations
// across classes would share that mutable state between them. Each parameter is a separate
// store or process boundary those transitions order.
@Suppress("TooManyFunctions", "LongParameterList")
internal class MobileAuthController(
    private val oauthConfiguration: MobileOAuthConfiguration,
    private val tokenStore: AuthTokenStore,
    private val exits: MobileExits,
    private val oauthAttempts: OAuthAttempts,
    private val sessionGateway: AuthSessionGateway,
    private val tokenRevocations: TokenRevocations,
    private val clearAccountLocalState: () -> Unit = {},
    private val validatedAccounts: ValidatedAccountStore = NoValidatedAccounts,
) {
    private val operationMutex = Mutex()
    private val mutableState = MutableStateFlow<MobileAuthState>(MobileAuthState.Initializing)
    private var sessionSequence = 0L

    private var sessionToken: AccessToken? = null

    private var unrecorded: MobileExit? = null
    private var storedSessionUnread = false

    val state: StateFlow<MobileAuthState> = mutableState.asStateFlow()
    val isOAuthConfigured: Boolean = oauthConfiguration is MobileOAuthConfiguration.Configured

    suspend fun restoreSession() = operationMutex.withLock {
        if (mutableState.value != MobileAuthState.Initializing) {
            return@withLock
        }

        mutableState.value = MobileAuthState.RestoringSession
        tokenRevocations.resume()
        if (resumeExit()) return@withLock
        try {
            val accessToken = readStoredToken() ?: return@withLock
            configureSession(accessToken)
            validateConfiguredSession(SessionValidationSource.RESTORE)
        } catch (error: CancellationException) {
            clearConfiguredSession()
            mutableState.value = MobileAuthState.Initializing
            throw error
        }
    }

    suspend fun beginSignIn(): OAuthLaunchResult = operationMutex.withLock {
        val signedOutState = mutableState.value as? MobileAuthState.SignedOut
            ?: return@withLock OAuthLaunchResult.NotAllowed
        if (signedOutState.reason == MobileSignedOutReason.SecureStorageUnavailable) {
            if (resumeExit() && mutableState.value == StorageFailure) {
                return@withLock OAuthLaunchResult.StorageUnavailable
            }
            if (mutableState.value == StorageFailure) withContext(NonCancellable) { clearLocalSession() }
        }

        val configuration = oauthConfiguration as? MobileOAuthConfiguration.Configured
        if (configuration == null) {
            mutableState.value = MobileAuthState.SignedOut(MobileSignedOutReason.OAuthNotConfigured)
            return@withLock OAuthLaunchResult.NotConfigured
        }

        val oauthState = oauthAttempts.newState()
        val authorizationUrl = sessionGateway.buildLoginUrl(configuration.redirectUri, oauthState)
        try {
            oauthAttempts.record(oauthState)
        } catch (_: PendingOAuthAttemptStorageException) {
            failStorage()
            return@withLock OAuthLaunchResult.StorageUnavailable
        }
        mutableState.value = MobileAuthState.AwaitingOAuthCallback
        OAuthLaunchResult.Ready(authorizationUrl)
    }

    suspend fun cancelSignIn(): Boolean = operationMutex.withLock {
        finishPendingSignIn(reason = null)
    }

    suspend fun failSignIn(): Boolean = operationMutex.withLock {
        finishPendingSignIn(MobileSignedOutReason.SignInFailed)
    }

    suspend fun failSignInWithoutAuthTabBrowser(): Boolean = operationMutex.withLock {
        finishPendingSignIn(MobileSignedOutReason.AuthTabBrowserMissing)
    }

    suspend fun dismissAuthTabBrowserMissing(): Boolean = replaceAuthTabBrowserMissing(reason = null)

    suspend fun failChromeStoreListing(): Boolean =
        replaceAuthTabBrowserMissing(MobileSignedOutReason.ChromeStoreUnavailable)

    private suspend fun replaceAuthTabBrowserMissing(reason: MobileSignedOutReason?): Boolean =
        operationMutex.withLock {
            val signedOut = mutableState.value as? MobileAuthState.SignedOut
            if (signedOut?.reason != MobileSignedOutReason.AuthTabBrowserMissing) return@withLock false
            mutableState.value = MobileAuthState.SignedOut(reason)
            true
        }

    suspend fun handleOAuthCallback(rawCallbackUri: String?): OAuthCallbackHandlingResult =
        operationMutex.withLock {
            if (mutableState.value == MobileAuthState.Initializing && resumeExit()) {
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }
            if (!mutableState.value.canHandleOAuthAttempt()) {
                rejectCallbackWithoutPendingAttempt()
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }

            val pendingAttempt = try {
                oauthAttempts.readUnexpired()
            } catch (_: PendingOAuthAttemptStorageException) {
                oauthAttempts.clear()
                failStorage()
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }
            if (pendingAttempt == null) {
                if (!oauthAttempts.clear()) {
                    failStorage()
                    return@withLock OAuthCallbackHandlingResult.REJECTED
                }
                rejectCallbackWithoutPendingAttempt()
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }

            val callback = OAuthCallbackParser.parse(rawCallbackUri, pendingAttempt.state)
            if (
                callback is OAuthCallbackParseResult.Failure &&
                callback.reason == OAuthCallbackFailure.StateMismatch
            ) {
                mutableState.value = MobileAuthState.AwaitingOAuthCallback
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }
            if (!oauthAttempts.clear()) {
                failStorage()
                return@withLock OAuthCallbackHandlingResult.REJECTED
            }

            when (callback) {
                is OAuthCallbackParseResult.Failure -> {
                    mutableState.value = MobileAuthState.SignedOut(MobileSignedOutReason.SignInFailed)
                    OAuthCallbackHandlingResult.REJECTED
                }

                is OAuthCallbackParseResult.Success -> {
                    persistAndValidateToken(callback.accessToken, SessionValidationSource.OAUTH_CALLBACK)
                    OAuthCallbackHandlingResult.ACCEPTED
                }
            }
        }

    internal suspend fun completeDeviceLink(accessToken: AccessToken): Boolean = operationMutex.withLock {
        val signedOutState = mutableState.value as? MobileAuthState.SignedOut ?: return@withLock false
        if (signedOutState == StorageFailure && resumeExit() && mutableState.value == StorageFailure) {
            return@withLock false
        }
        val browserPending = try {
            oauthAttempts.readUnexpired() != null
        } catch (_: PendingOAuthAttemptStorageException) {
            true
        }
        if (browserPending) return@withLock false
        withContext(NonCancellable) {
            if (mutableState.value == StorageFailure) clearLocalSession()
            persistAndValidateToken(accessToken, SessionValidationSource.DEVICE_LINK)
        }
        true
    }

    suspend fun retryValidation(): Boolean = operationMutex.withLock {
        val unavailableState = mutableState.value as? MobileAuthState.ValidationUnavailable
            ?: return@withLock false
        try {
            val accessToken = readStoredToken() ?: return@withLock false
            configureSession(accessToken)
            validateConfiguredSession(SessionValidationSource.RETRY)
            true
        } catch (error: CancellationException) {
            clearConfiguredSession()
            mutableState.value = unavailableState
            throw error
        }
    }

    suspend fun retrySecureStorage(): Boolean = operationMutex.withLock {
        if (mutableState.value != StorageFailure) return@withLock false
        if (resumeExit()) return@withLock mutableState.value != StorageFailure
        if (storedSessionUnread) {
            retryStoredSession()
        } else {
            withContext(NonCancellable) { finishClear(clearLocalSession(), reason = null) }
        }
        mutableState.value != StorageFailure
    }

    private suspend fun retryStoredSession() {
        try {
            val accessToken = readStoredToken() ?: return
            configureSession(accessToken)
            validateConfiguredSession(SessionValidationSource.RETRY)
        } catch (error: CancellationException) {
            clearConfiguredSession()
            failStorage(storedSessionUnread = true)
            throw error
        }
    }

    // Gateway implementations are process boundaries; cancellation remains control flow.
    @Suppress("TooGenericExceptionCaught")
    internal suspend fun revalidate(): Boolean {
        val pending = (mutableState.value as? MobileAuthState.SignedIn)?.takeUnless { it.validated } ?: return true
        val result = try {
            sessionGateway.validateSession()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SessionValidationResult.Unavailable(error)
        }
        return operationMutex.withLock {
            val current = mutableState.value as? MobileAuthState.SignedIn
            if (current == null || current.validated || current.sessionId != pending.sessionId) {
                return@withLock true
            }
            when (result) {
                is SessionValidationResult.Valid -> {
                    validatedAccounts.write(result.account)
                    val sessionId = if (result.account.userId == current.account.userId) {
                        current.sessionId
                    } else {
                        clearAccountLocalState()
                        nextSessionId()
                    }
                    mutableState.value = MobileAuthState.SignedIn(result.account, sessionId)
                    true
                }
                is SessionValidationResult.Rejected -> {
                    handleRejectedSession()
                    true
                }
                is SessionValidationResult.Unavailable -> false
            }
        }
    }

    internal suspend fun rejectAuthoritativeSession(
        expectedSessionId: MobileAuthSessionId,
    ): Boolean = operationMutex.withLock {
        val signedIn = mutableState.value as? MobileAuthState.SignedIn
        if (signedIn == null || signedIn.sessionId != expectedSessionId) {
            return@withLock false
        }

        handleRejectedSession()
        true
    }

    suspend fun logout(expected: MobileAuthSessionId? = null, removeDownloads: Boolean = false) =
        operationMutex.withLock {
            val current = mutableState.value as? MobileAuthState.SignedIn
            if (expected != null && current?.sessionId != expected) return@withLock
            if (current == null) {
                finishPendingSignIn(null)
                return@withLock
            }
            val token = checkNotNull(sessionToken)
            unrecorded = MobileExit.forSession(current.account.userId, removeDownloads, token)
            resumeExit()
            Unit
        }

    private suspend fun resumeExit(): Boolean = withContext(NonCancellable) {
        try {
            val exit = unrecorded?.also {
                exits.record(it)
                unrecorded = null
            } ?: exits.read() ?: return@withContext false
            val token = sessionToken ?: tokenStore.read()
            if (token != null && !exit.matches(token)) {
                exits.clear()
                return@withContext false
            }
            mutableState.value = MobileAuthState.SigningOut
            clearConfiguredSession()
            if (exit.removeDownloads) exits.removeDownloads(exit.userId)
            if (token != null && !tokenRevocations.revoke(token)) throw AuthTokenStorageException("queue revocation")
            if (!clearLocalSession(detached = true, clearToken = token != null)) {
                throw AuthTokenStorageException("clear session")
            }
            exits.clear()
            mutableState.value = MobileAuthState.SignedOut()
        } catch (_: IOException) {
            exitFailed()
        } catch (_: AuthTokenStorageException) {
            exitFailed()
        } catch (error: CancellationException) {
            exitFailed()
            throw error
        }
        true
    }

    private fun exitFailed() {
        val unread = mutableState.value == MobileAuthState.RestoringSession ||
            mutableState.value == MobileAuthState.Initializing || storedSessionUnread
        clearConfiguredSession()
        failStorage(storedSessionUnread = unread)
    }

    private suspend fun persistAndValidateToken(accessToken: AccessToken, source: SessionValidationSource) {
        val kept = try {
            if (!validatedAccounts.clear()) throw AuthTokenStorageException("clear validated account")
            tokenRevocations.keep(accessToken) { tokenStore.write(accessToken) }
        } catch (_: AuthTokenStorageException) {
            clearConfiguredSession()
            failStorage()
            return
        }

        if (!kept) {
            handleRejectedSession()
            return
        }
        configureSession(accessToken)
        validateConfiguredSession(source)
    }

    // Gateway implementations are process boundaries; cancellation remains control flow.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun validateConfiguredSession(source: SessionValidationSource) {
        mutableState.value = MobileAuthState.ValidatingSession(source)
        val result = try {
            sessionGateway.validateSession()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SessionValidationResult.Unavailable(error)
        }
        when (result) {
            is SessionValidationResult.Valid -> {
                validatedAccounts.write(result.account)
                mutableState.value = MobileAuthState.SignedIn(account = result.account, sessionId = nextSessionId())
            }
            is SessionValidationResult.Unavailable -> {
                val offlineAccount = if (source.restoresStoredToken()) validatedAccounts.read() else null
                mutableState.value = if (offlineAccount != null) {
                    MobileAuthState.SignedIn(offlineAccount, nextSessionId(), validated = false)
                } else {
                    MobileAuthState.ValidationUnavailable(source)
                }
            }
            is SessionValidationResult.Rejected -> handleRejectedSession()
        }
    }

    private fun nextSessionId(): MobileAuthSessionId {
        sessionSequence = Math.incrementExact(sessionSequence)
        return MobileAuthSessionId(sessionSequence)
    }

    private suspend fun handleRejectedSession() = withContext(NonCancellable) {
        finishClear(clearLocalSession(), MobileSignedOutReason.SessionExpired)
    }

    private suspend fun readStoredToken(): AccessToken? =
        try {
            val accessToken = tokenStore.read()
            when {
                accessToken == null -> {
                    clearConfiguredSession()
                    mutableState.value = oauthConfiguration.initialSignedOutState()
                    null
                }
                tokenRevocations.isSignedOut(accessToken) -> {
                    withContext(NonCancellable) { finishClear(clearLocalSession(), reason = null) }
                    null
                }
                else -> accessToken
            }
        } catch (_: AuthTokenStorageException) {
            clearConfiguredSession()
            failStorage(storedSessionUnread = true)
            null
        }

    private fun failStorage(storedSessionUnread: Boolean = false) {
        this.storedSessionUnread = storedSessionUnread
        mutableState.value = StorageFailure
    }

    private fun finishClear(cleared: Boolean, reason: MobileSignedOutReason?) {
        if (cleared) {
            mutableState.value = MobileAuthState.SignedOut(reason)
        } else {
            failStorage()
        }
    }

    private fun configureSession(accessToken: AccessToken) {
        sessionToken = accessToken
        sessionGateway.setAccessToken(accessToken)
    }

    private fun clearConfiguredSession() {
        sessionToken = null
        sessionGateway.clearAccessToken()
    }

    private suspend fun clearLocalSession(detached: Boolean = false, clearToken: Boolean = true): Boolean {
        clearAccountLocalState()
        val accountCleared = validatedAccounts.clear()
        val storageCleared = try {
            if (clearToken) tokenStore.clear()
            true
        } catch (_: AuthTokenStorageException) {
            false
        }
        val pendingAttemptCleared = oauthAttempts.clear()
        if (!detached) clearConfiguredSession()
        return accountCleared && storageCleared && pendingAttemptCleared
    }

    private suspend fun finishPendingSignIn(reason: MobileSignedOutReason?): Boolean {
        val currentState = mutableState.value
        if (!currentState.canHandleOAuthAttempt() || currentState == MobileAuthState.Initializing && resumeExit()) {
            return false
        }

        return try {
            val hasPendingAttempt = currentState == MobileAuthState.AwaitingOAuthCallback ||
                oauthAttempts.exists()
            if (hasPendingAttempt) {
                finishClear(oauthAttempts.clear(), reason)
            }
            hasPendingAttempt
        } catch (_: PendingOAuthAttemptStorageException) {
            failStorage()
            true
        }
    }

    private fun rejectCallbackWithoutPendingAttempt() {
        val currentState = mutableState.value
        if (
            currentState == MobileAuthState.AwaitingOAuthCallback ||
            currentState is MobileAuthState.SignedOut &&
            currentState.reason != MobileSignedOutReason.SecureStorageUnavailable
        ) {
            mutableState.value = MobileAuthState.SignedOut(MobileSignedOutReason.SignInFailed)
        }
    }
}

private val StorageFailure = MobileAuthState.SignedOut(MobileSignedOutReason.SecureStorageUnavailable)

private fun MobileOAuthConfiguration.initialSignedOutState(): MobileAuthState.SignedOut =
    MobileAuthState.SignedOut(
        reason = if (this is MobileOAuthConfiguration.Unavailable) {
            MobileSignedOutReason.OAuthNotConfigured
        } else {
            null
        },
    )

private fun SessionValidationSource.restoresStoredToken(): Boolean =
    this == SessionValidationSource.RESTORE || this == SessionValidationSource.RETRY

private fun MobileAuthState.canHandleOAuthAttempt(): Boolean =
    this == MobileAuthState.Initializing ||
        this == MobileAuthState.AwaitingOAuthCallback ||
        this is MobileAuthState.SignedOut && reason != MobileSignedOutReason.SecureStorageUnavailable
