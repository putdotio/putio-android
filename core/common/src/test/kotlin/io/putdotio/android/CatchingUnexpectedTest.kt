package io.putdotio.android

import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class CatchingUnexpectedTest {
    @Test
    fun cancellationPropagatesInsteadOfBecomingAFailure() {
        val cancellation = CancellationException("screen closed")
        try {
            runBlocking { catchingUnexpected<Unit> { throw cancellation } }
            fail("Expected cancellation")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
    }

    @Test
    fun thrownExceptionBecomesUnexpectedFailure() = runBlocking {
        val unexpected = IllegalStateException("broken repository")

        assertEquals(
            PutioResult.Failure(PutioFailure.Unexpected(unexpected)),
            catchingUnexpected<Unit> { throw unexpected },
        )
    }

    @Test
    fun returnedResultPassesThrough() = runBlocking {
        val failure = PutioResult.Failure(PutioFailure.Unexpected(IllegalArgumentException("typed")))

        assertEquals(PutioResult.Success(7), catchingUnexpected { PutioResult.Success(7) })
        assertSame(failure, catchingUnexpected { failure })
    }
}
