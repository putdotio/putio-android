package io.putdotio.android

import io.putdotio.sdk.errors.PutioException
import java.util.concurrent.CancellationException

public sealed interface PutioResult<out T> {
    public data class Success<T>(
        val value: T,
    ) : PutioResult<T>

    public data class Failure(
        val failure: PutioFailure,
    ) : PutioResult<Nothing>
}

/**
 * [request] at the SDK boundary: its value, or its failure as [classify] reads it. Cancellation
 * still propagates.
 */
// Kotlin/JVM has no typed throws contract, so the SDK boundary converts
// unknown failures after preserving cancellation.
@Suppress("TooGenericExceptionCaught")
public suspend fun <T> putioRequest(
    classify: (PutioException) -> PutioFailure = PutioException::toPutioFailure,
    request: suspend () -> T,
): PutioResult<T> =
    try {
        PutioResult.Success(request())
    } catch (error: CancellationException) {
        throw error
    } catch (error: PutioException) {
        PutioResult.Failure(classify(error))
    } catch (unexpected: Exception) {
        unexpectedFailure(unexpected)
    }

private fun unexpectedFailure(error: Exception): PutioResult.Failure =
    PutioResult.Failure(PutioFailure.Unexpected(error))

// Injected repositories may throw anything; cancellation still has to propagate.
@Suppress("TooGenericExceptionCaught")
public suspend fun <T> catchingUnexpected(block: suspend () -> PutioResult<T>): PutioResult<T> =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unexpected: Exception) {
        unexpectedFailure(unexpected)
    }
