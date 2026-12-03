package io.putdotio.android.tv.auth

import io.putdotio.android.baselineprofile.TvBaselineProfileApiInterceptor
import okhttp3.Interceptor

internal val tvBaselineProfileHttpInterceptor: Interceptor? = TvBaselineProfileApiInterceptor()
