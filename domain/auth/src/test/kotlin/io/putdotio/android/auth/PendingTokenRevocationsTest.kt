package io.putdotio.android.auth

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PendingTokenRevocationsTest {
    @Test
    fun `retries stop after the backoff schedule and keep the token for the next trigger`() = runTest {
        val store = InMemoryAuthTokenStore()
        val revoker = ScriptedTokenRevoker(TokenRevocationResult.UNAVAILABLE)
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)

        revocations.revoke(TOKEN)
        testScheduler.advanceUntilIdle()

        assertEquals(DEFAULT_REVOCATION_RETRY_DELAYS.size, revoker.attempts.size)
        assertEquals(TOKEN.reveal(), store.token?.reveal())

        revocations.resume()
        testScheduler.advanceUntilIdle()

        assertEquals(2 * DEFAULT_REVOCATION_RETRY_DELAYS.size, revoker.attempts.size)
    }

    @Test
    fun `a failed revocation retries on the backoff schedule and clears the record once put io confirms it`() =
        runTest {
            val store = InMemoryAuthTokenStore()
            val revoker = ScriptedTokenRevoker(
                TokenRevocationResult.UNAVAILABLE,
                TokenRevocationResult.UNAVAILABLE,
                TokenRevocationResult.REVOKED,
            )
            val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)
            fun assertNextAttemptAfter(retryDelay: Duration) {
                val attempts = revoker.attempts.size
                testScheduler.advanceTimeBy(retryDelay - 1.milliseconds)
                testScheduler.runCurrent()
                assertEquals(attempts, revoker.attempts.size)
                testScheduler.advanceTimeBy(1.milliseconds)
                testScheduler.runCurrent()
                assertEquals(attempts + 1, revoker.attempts.size)
            }

            assertEquals(
                listOf(Duration.ZERO, 15.seconds, 1.minutes, 5.minutes, 15.minutes),
                DEFAULT_REVOCATION_RETRY_DELAYS,
            )

            revocations.revoke(TOKEN)
            assertTrue(revoker.attempts.isEmpty())
            testScheduler.runCurrent()
            assertEquals(1, revoker.attempts.size)
            assertEquals(TOKEN.reveal(), store.token?.reveal())

            assertNextAttemptAfter(15.seconds)
            assertEquals(TOKEN.reveal(), store.token?.reveal())
            assertNextAttemptAfter(1.minutes)
            assertNull(store.token)

            testScheduler.advanceUntilIdle()
            assertEquals(listOf(TOKEN.reveal(), TOKEN.reveal(), TOKEN.reveal()), revoker.attempts)
        }

    @Test
    fun `a revocation put io rejects drops the record after one attempt`() = runTest {
        val store = InMemoryAuthTokenStore()
        val revoker = ScriptedTokenRevoker(TokenRevocationResult.REJECTED)
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)

        revocations.revoke(TOKEN)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(TOKEN.reveal()), revoker.attempts)
        assertNull(store.token)

        revocations.resume()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(TOKEN.reveal()), revoker.attempts)
    }

    @Test
    fun `a second sign-out queues its token beside an unconfirmed one and a third replaces the oldest`() = runTest {
        val stores = listOf(InMemoryAuthTokenStore(), InMemoryAuthTokenStore())
        val revoker = ScriptedTokenRevoker(TokenRevocationResult.UNAVAILABLE)
        val revocations = PendingTokenRevocations(stores, InMemoryAuthTokenStore(), revoker, this)

        revocations.revoke(TOKEN)
        testScheduler.advanceUntilIdle()
        revocations.revoke(SECOND)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(TOKEN.reveal(), SECOND.reveal()), stores.map { it.token?.reveal() })

        revocations.revoke(THIRD)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(THIRD.reveal(), SECOND.reveal()), stores.map { it.token?.reveal() })

        val restarted = PendingTokenRevocations(stores, InMemoryAuthTokenStore(), ScriptedTokenRevoker(), this)
        restarted.resume()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(null, null), stores.map { it.token })
    }

    @Test
    fun `an unwritable store still revokes for the life of the process`() = runTest {
        val store = InMemoryAuthTokenStore().apply { failWrite = true }
        val revoker = ScriptedTokenRevoker(TokenRevocationResult.UNAVAILABLE, TokenRevocationResult.REVOKED)
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)

        assertFalse(revocations.revoke(TOKEN))
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(TOKEN.reveal(), TOKEN.reveal()), revoker.attempts)
        assertNull(store.token)
    }

    @Test
    fun `a signed-out token stays signed out across a restart until a sign-in keeps it`() = runTest {
        val store = InMemoryAuthTokenStore()
        val revoker = ScriptedTokenRevoker(TokenRevocationResult.UNAVAILABLE)
        PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this).revoke(TOKEN)
        testScheduler.advanceUntilIdle()

        val restarted = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)

        assertTrue(restarted.isSignedOut(TOKEN))
        assertFalse(restarted.isSignedOut(SECOND))
        assertTrue(restarted.keep(TOKEN) {})
        assertFalse(restarted.isSignedOut(TOKEN))
        assertNull(store.token)
    }

    @Test
    fun `a revoked token stays signed out for the life of the process`() = runTest {
        val store = InMemoryAuthTokenStore()
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), ScriptedTokenRevoker(), this)

        revocations.revoke(TOKEN)
        testScheduler.advanceUntilIdle()

        assertNull(store.token)
        assertTrue(revocations.isSignedOut(TOKEN))
    }

    @Test
    fun `a keep that cannot clear the record fails instead of leaving it beside the session`() = runTest {
        val store = InMemoryAuthTokenStore(TOKEN).apply { failClear = true }
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), ScriptedTokenRevoker(), this)

        assertTrue(runCatching { revocations.keep(TOKEN) {} }.exceptionOrNull() is AuthTokenStorageException)

        assertEquals(TOKEN.reveal(), store.token?.reveal())
        assertTrue(revocations.isSignedOut(TOKEN))
    }

    @Test
    fun `a sign-in whose store fails puts back the record it dropped`() = runTest {
        val store = InMemoryAuthTokenStore(TOKEN)
        val revoker = ScriptedTokenRevoker()
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this)
        val failingStore: suspend () -> Unit = { throw AuthTokenStorageException("write") }
        suspend fun keepFails(token: AccessToken) =
            runCatching { revocations.keep(token, failingStore) }.exceptionOrNull() is AuthTokenStorageException

        assertTrue(keepFails(TOKEN))
        assertTrue(keepFails(SECOND))
        assertEquals(TOKEN.reveal(), store.token?.reveal())
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(TOKEN.reveal()), revoker.attempts)
        assertNull(store.token)
    }

    @Test
    fun `a sign-in that cannot read every record keeps the one it matched`() = runTest {
        val stores = listOf(InMemoryAuthTokenStore(TOKEN), InMemoryAuthTokenStore(SECOND).apply { failedReads = 1 })
        val revocations = PendingTokenRevocations(stores, InMemoryAuthTokenStore(), ScriptedTokenRevoker(), this)

        assertTrue(runCatching { revocations.keep(TOKEN) {} }.exceptionOrNull() is AuthTokenStorageException)

        assertEquals(listOf(TOKEN.reveal(), SECOND.reveal()), stores.map { it.token?.reveal() })
    }

    @Test
    fun `a confirmed revocation keeps its record until the session no longer holds the token`() = runTest {
        val store = InMemoryAuthTokenStore()
        val session = InMemoryAuthTokenStore(TOKEN)
        val revoker = ScriptedTokenRevoker()
        val revocations = PendingTokenRevocations(listOf(store), session, revoker, this)

        revocations.revoke(TOKEN)
        testScheduler.runCurrent()
        assertEquals(TOKEN.reveal(), store.token?.reveal())
        assertTrue(PendingTokenRevocations(listOf(store), session, revoker, this).isSignedOut(TOKEN))

        session.token = null
        testScheduler.advanceUntilIdle()
        assertNull(store.token)
        assertEquals(listOf(TOKEN.reveal()), revoker.attempts)
    }

    @Test
    fun `an unreadable record is not read as no sign-out`() = runTest {
        val store = InMemoryAuthTokenStore(TOKEN).apply { failedReads = 1 }
        val revocations = PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), ScriptedTokenRevoker(), this)

        assertTrue(runCatching { revocations.isSignedOut(TOKEN) }.exceptionOrNull() is AuthTokenStorageException)
        assertTrue(revocations.isSignedOut(TOKEN))
    }

    @Test
    fun `an unreadable record is read again on the next attempt`() = runTest {
        val store = InMemoryAuthTokenStore(TOKEN).apply { failedReads = 1 }
        val revoker = ScriptedTokenRevoker()

        PendingTokenRevocations(listOf(store), InMemoryAuthTokenStore(), revoker, this).resume()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(TOKEN.reveal()), revoker.attempts)
        assertNull(store.token)
    }

    private companion object {
        val TOKEN = checkNotNull(AccessToken.parse("signed-out-token"))
        val SECOND = checkNotNull(AccessToken.parse("second-signed-out-token"))
        val THIRD = checkNotNull(AccessToken.parse("third-signed-out-token"))
    }
}
