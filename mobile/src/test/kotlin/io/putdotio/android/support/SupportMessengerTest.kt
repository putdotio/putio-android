package io.putdotio.android.support

import io.putdotio.android.auth.MobileAccount
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.auth.MobileAuthState
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportMessengerTest {
    private val client = FakeClient()
    private val scope = TestScope()
    private val support = SupportMessenger(client, scope)
    private val first = signedIn(1)
    private val second = signedIn(2)

    @Test
    fun onlyVerifiedSessionsCanStartChat() {
        assertNull(SupportHash.parse("x".repeat(64)))
        assertNull(SupportHash.parse("a".repeat(63)))
        assertFalse(first.toString().contains("a".repeat(64)))
        support.sessionChanged(first.copy(validated = false))
        support.sessionChanged(first.copy(account = first.account.copy(supportHash = null)))
        assertTrue(client.users.isEmpty())
        assertFalse(support.present(first.sessionId))
    }

    @Test
    fun aLateLoginCannotShowThePreviousInboxOrStartTwoLogins() {
        support.sessionChanged(first)
        support.sessionChanged(second)
        assertEquals(listOf(1L), client.users)
        assertEquals(1, client.logouts)
        val stale = client.complete
        stale(true)
        assertEquals(2, client.logouts)
        assertEquals(listOf(1L, 2L), client.users)
        stale(true)
        assertFalse(support.present(second.sessionId))
        client.complete(true)
        assertFalse(support.present(first.sessionId))
        assertTrue(support.present(second.sessionId))
    }

    @Test
    fun signOutDuringLoginDiscardsCompletion() {
        support.sessionChanged(first)
        support.sessionChanged(MobileAuthState.SigningOut)
        assertEquals(1, client.logouts)
        client.complete(true)
        assertEquals(2, client.logouts)
        assertFalse(support.present(first.sessionId))
    }

    @Test
    fun unreadCountsDoNotCrossSessionBoundaries() {
        support.sessionChanged(first)
        client.complete(true)
        val stale = client.update
        stale(4)
        assertEquals(4, support.unread(first.sessionId))
        support.sessionChanged(second)
        assertEquals(0, support.unread(first.sessionId))
        client.complete(true)
        stale(5)
        assertEquals(0, support.unread(second.sessionId))
        client.update(2)
        assertEquals(2, support.unread(second.sessionId))
        support.sessionChanged(MobileAuthState.SignedOut())
        client.update(1)
        assertEquals(0, support.unread(second.sessionId))
        assertFalse(support.present(second.sessionId))
    }

    @Test
    fun failedLoginLeavesEmailAvailable() {
        support.sessionChanged(first)
        client.complete(false)
        assertFalse(support.present(first.sessionId))
        assertEquals(1, client.logouts)
        assertEquals(listOf(1L, 1L), client.users)
        assertFalse(support.present(first.sessionId))
        client.complete(true)
        assertTrue(support.present(first.sessionId))
        assertEquals(2, client.users.size)
    }

    @Test
    fun timeoutAllowsRetryWithoutTrustingTheOldCompletion() {
        support.sessionChanged(first)
        val stale = client.complete
        scope.testScheduler.advanceUntilIdle()
        assertEquals(30_000L, scope.testScheduler.currentTime)
        support.retryFailed(first.sessionId)
        stale(true)
        assertFalse(support.present(first.sessionId))
        client.complete(true)
        stale(false)
        assertTrue(support.present(first.sessionId))
        assertEquals(listOf(1L, 1L), client.users)
    }

    @Test
    fun aDroppedCallbackCannotBlockTheNextAccount() {
        support.sessionChanged(first)
        val stale = client.complete
        support.sessionChanged(second)
        scope.testScheduler.advanceUntilIdle()
        assertEquals(listOf(1L, 2L), client.users)
        support.retryFailed(first.sessionId)
        assertEquals(2, client.users.size)
        support.retryFailed(second.sessionId)
        stale(true)
        assertFalse(support.present(second.sessionId))
        client.complete(true)
        scope.testScheduler.advanceUntilIdle()
        assertTrue(support.present(second.sessionId))
        assertEquals(listOf(1L, 2L, 2L), client.users)
    }

    @Test
    fun aNewHashReplacesTheLoginWithinTheSameSession() {
        support.sessionChanged(first)
        client.complete(true)
        val refreshed = first.account.copy(supportHash = SupportHash.parse("b".repeat(64)))
        support.sessionChanged(first.copy(account = refreshed))
        assertFalse(support.present(first.sessionId))
        assertEquals(listOf(1L, 1L), client.users)
        client.complete(true)
        assertTrue(support.present(first.sessionId))
    }

    private fun signedIn(id: Long) = MobileAuthState.SignedIn(
        MobileAccount(id, "user", "user@example.org", supportHash = SupportHash.parse("a".repeat(64))),
        MobileAuthSessionId(id),
    )

    private class FakeClient : SupportClient {
        val users = mutableListOf<Long>()
        var logouts = 0
        lateinit var complete: (Boolean) -> Unit
        lateinit var update: (Int) -> Unit

        override fun login(userId: Long, hash: SupportHash, complete: (Boolean) -> Unit) {
            users += userId
            this.complete = complete
        }

        override fun listen(update: (Int) -> Unit) {
            this.update = update
        }

        override fun logout() {
            logouts++
        }

        override fun present() = true
    }
}
