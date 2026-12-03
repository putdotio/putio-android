package io.putdotio.android.tv.auth

import io.putdotio.android.PutioHttpClient
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

internal fun tvHttpClient(pause: (millis: Long, canceled: () -> Boolean) -> Unit = ::pauseFor): OkHttpClient =
    PutioHttpClient.newBuilder()
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .addInterceptor(RateLimitRetry(pause))
        .apply { tvBaselineProfileHttpInterceptor?.let(::addInterceptor) }
        .build()

internal class RateLimitRetry(private val pause: (millis: Long, canceled: () -> Boolean) -> Unit) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val waitMillis = response.takeIf {
            it.code == HTTP_TOO_MANY_REQUESTS && request.method in IDEMPOTENT_METHODS
        }?.retryAfterMillis() ?: return response
        response.close()
        val call = chain.call()
        pause(waitMillis, call::isCanceled)
        if (call.isCanceled()) throw IOException("Canceled")
        return chain.proceed(request)
    }
}

private fun Response.retryAfterMillis(now: Long = System.currentTimeMillis()): Long? {
    val value = header(RETRY_AFTER)?.trim()
    val waitMillis = value?.toLongOrNull()?.let(TimeUnit.SECONDS::toMillis)
        ?: value?.let { headers.getDate(RETRY_AFTER) }?.let { (it.time - now).coerceAtLeast(0) }
        ?: DEFAULT_RETRY_WAIT_MILLIS
    return waitMillis.takeIf { it in 0..MAX_RETRY_WAIT_MILLIS }
}

private fun pauseFor(millis: Long, canceled: () -> Boolean) {
    try {
        var left = millis
        while (left > 0 && !canceled()) {
            val slice = minOf(left, PAUSE_SLICE_MILLIS)
            Thread.sleep(slice)
            left -= slice
        }
    } catch (interrupted: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException("Rate-limit wait interrupted").apply { initCause(interrupted) }
    }
}

private const val CALL_TIMEOUT_SECONDS = 10L
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val RETRY_AFTER = "Retry-After"
private const val DEFAULT_RETRY_WAIT_MILLIS = 1_000L
private const val MAX_RETRY_WAIT_MILLIS = 5_000L
private const val PAUSE_SLICE_MILLIS = 100L
private val IDEMPOTENT_METHODS = setOf("GET", "HEAD")
