package io.putdotio.android.auth

import io.putdotio.android.auth.AuthControllerTestValues.ACCOUNT
import io.putdotio.android.auth.AuthControllerTestValues.SIGNED_IN
import io.putdotio.android.auth.AuthControllerTestValues.TOKEN
import io.putdotio.android.auth.AuthControllerTestValues.VALID_CALLBACK
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileExitTest {
    @Test
    fun everyInterruptedExitFinishesBeforeRestoreOrCallback() = runBlocking {
        for (cut in Cut.entries) {
            for (callbackFirst in listOf(false, true)) {
                for (remove in listOf(false, true)) {
                    if (remove || cut != Cut.MID_PURGE) replay(cut, callbackFirst, remove)
                }
            }
        }
    }

    private suspend fun replay(cut: Cut, callbackFirst: Boolean, remove: Boolean) {
        val fixture = offlineFixture()
        fixture.controller.restoreSession()
        val interrupted = { throw CancellationException("interrupted") }
        when (cut) {
            Cut.RECORDED -> fixture.exits.afterRecord = interrupted
            Cut.MID_PURGE -> fixture.exits.afterRemoval = { interrupted() }
            Cut.REVOCATION_QUEUED -> fixture.tokenStore.beforeClear = { interrupted() }
            Cut.SESSION_CLEARED -> fixture.exits.beforeClear = interrupted
        }
        val failure = runCatching { fixture.controller.logout(SIGNED_IN.sessionId, remove) }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(remove, fixture.exits.pending?.removeDownloads)
        fixture.exits.afterRemoval = {}
        fixture.tokenStore.beforeClear = null
        fixture.exits.beforeClear = {}
        val next = fixture.nextLaunch()
        if (callbackFirst) assertEquals(OAuthCallbackHandlingResult.REJECTED, next.handleOAuthCallback(VALID_CALLBACK))
        next.restoreSession()
        assertEquals(MobileAuthState.SignedOut(), next.state.value)
        fixture.nextLaunch().restoreSession()
        assertEquals(1, fixture.gateway.calls.count { it == "set-token" })
        assertNull(fixture.tokenStore.token)
        assertNull(fixture.exits.pending)
        assertEquals(TOKEN, fixture.revocationStore.token?.reveal())
        val other = setOf(420L to 1)
        assertEquals(if (remove) other else other + setOf(42L to 1, 42L to 2), fixture.exits.files)
    }

    @Test
    fun failedRecordCannotDeleteAndRetryKeepsTheChoice() = runBlocking {
        val fixture = offlineFixture()
        fixture.controller.restoreSession()
        fixture.exits.failRecord = true
        fixture.controller.logout(SIGNED_IN.sessionId, true)
        assertEquals(
            MobileAuthState.SignedOut(MobileSignedOutReason.SecureStorageUnavailable),
            fixture.controller.state.value,
        )
        assertEquals(3, fixture.exits.files.size)
        assertEquals(TOKEN, fixture.tokenStore.token?.reveal())
        assertNull(fixture.revocationStore.token)
        assertFalse(fixture.controller.completeDeviceLink(otherToken))
        assertEquals(OAuthLaunchResult.StorageUnavailable, fixture.controller.beginSignIn())
        fixture.exits.failRecord = false
        assertTrue(fixture.controller.retrySecureStorage())
        assertEquals(setOf(420L to 1), fixture.exits.files)
    }

    @Test
    fun repeatedFailuresResumeOnlyTheRemainingWork() = runBlocking {
        val fixture = offlineFixture()
        fixture.controller.restoreSession()
        fixture.exits.afterRemoval = { throw IOException("interrupted") }
        fixture.controller.logout(SIGNED_IN.sessionId, true)
        assertEquals(setOf(42L to 2, 420L to 1), fixture.exits.files)
        val retry = fixture.nextLaunch()
        retry.restoreSession()
        assertEquals(setOf(420L to 1), fixture.exits.files)
        assertEquals(TOKEN, fixture.tokenStore.token?.reveal())
        assertTrue(retry.retrySecureStorage())
        assertNull(fixture.tokenStore.token)
        assertNull(fixture.exits.pending)
        assertEquals(1, fixture.gateway.calls.count { it == "set-token" })
    }

    @Test
    fun aNewGrantCannotBeRevokedByAnOldDecision() = runBlocking {
        val fixture = offlineFixture()
        fixture.exits.pending = MobileExit.forSession(42, true, otherToken)
        fixture.exits.failRead = true
        fixture.controller.restoreSession()
        assertNull(fixture.gateway.configuredToken)
        fixture.exits.failRead = false
        fixture.nextLaunch().restoreSession()
        assertEquals(TOKEN, fixture.gateway.configuredToken?.reveal())
        assertTrue(fixture.revoker.attempts.isEmpty())
        assertEquals(3, fixture.exits.files.size)
    }

    @Test
    fun cancellationAndQueuedSessionChangesCannotRetargetRemoval() = runBlocking {
        val fixture = offlineFixture()
        fixture.controller.restoreSession()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fixture.exits.afterRemoval = {
            entered.complete(Unit)
            release.await()
        }
        val old = SIGNED_IN.sessionId
        val job = launch { fixture.controller.logout(old, true) }
        entered.await()
        job.cancel()
        val switch = async(start = CoroutineStart.UNDISPATCHED) { fixture.controller.completeDeviceLink(otherToken) }
        assertFalse(switch.isCompleted)
        release.complete(Unit)
        job.join()
        assertTrue(switch.await())
        fixture.controller.logout(old, true)
        assertFalse(fixture.controller.rejectAuthoritativeSession(old))
        assertEquals(otherToken, fixture.gateway.configuredToken)
        assertEquals(TOKEN, fixture.revocationStore.token?.reveal())
        assertEquals(setOf(420L to 1), fixture.exits.files)
    }

    private fun offlineFixture() = AuthControllerFixture(
        storedToken = TOKEN,
        validationResults = listOf(
            SessionValidationResult.Valid(ACCOUNT),
            SessionValidationResult.Valid(ACCOUNT.copy(userId = 420)),
        ),
        revocations = RevocationScript(results = listOf(TokenRevocationResult.UNAVAILABLE)),
    )

    private val otherToken = checkNotNull(AccessToken.parse("second-grant"))
    private enum class Cut { RECORDED, MID_PURGE, REVOCATION_QUEUED, SESSION_CLEARED }
}

internal class FakeExits : MobileExits {
    var pending: MobileExit? = null
    var failRecord = false
    var failRead = false
    var afterRecord: () -> Unit = {}
    var beforeClear: () -> Unit = {}
    val files = mutableSetOf(42L to 1, 42L to 2, 420L to 1)
    var afterRemoval: suspend () -> Unit = {}

    override suspend fun read(): MobileExit? {
        if (failRead) throw IOException()
        return pending
    }

    override suspend fun record(exit: MobileExit) {
        if (failRecord) throw IOException()
        pending = exit
        afterRecord()
    }

    override suspend fun removeDownloads(userId: Long) {
        for (file in files.filter { it.first == userId }) {
            files.remove(file)
            afterRemoval()
        }
    }

    override suspend fun clear() {
        beforeClear()
        pending = null
    }
}
