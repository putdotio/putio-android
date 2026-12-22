package io.putdotio.android.tv.auth

import io.putdotio.android.baselineprofile.TvBaselineProfileApiInterceptor
import okhttp3.Interceptor

internal val tvBaselineProfileHttpInterceptor: Interceptor? =
    TvBaselineProfileApiInterceptor(linkApproved = ::generatorApprovedLink)

private fun generatorApprovedLink(): Boolean =
    ProcessBuilder("getprop", "debug.putio.link_approved").start()
        .inputStream.bufferedReader().use { it.readText().trim() == "true" }
