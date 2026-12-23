package io.putdotio.android.telemetry

import io.sentry.SentryEvent

internal class SentryReportLimit {
    private val reportsByError = mutableMapOf<List<Any?>, Int>()

    fun admits(event: SentryEvent): Boolean {
        val error = listOf(
            event.exceptions?.map { it.type to it.value },
            event.message?.formatted,
            event.fingerprints,
            event.getTag("file_id"),
        )
        val sameError = reportsByError[error] ?: 0
        if (sameError >= MAX_REPORTS_PER_ERROR || reportsByError.values.sum() >= MAX_REPORTS_PER_PROCESS) return false
        reportsByError[error] = sameError + 1
        return true
    }

    fun reset() = reportsByError.clear()

    private companion object {
        const val MAX_REPORTS_PER_ERROR = 3
        const val MAX_REPORTS_PER_PROCESS = 20
    }
}
