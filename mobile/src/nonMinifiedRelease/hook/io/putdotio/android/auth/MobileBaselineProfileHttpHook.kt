package io.putdotio.android.auth

import io.putdotio.android.baselineprofile.MobileBaselineProfileApiInterceptor
import okhttp3.Interceptor

internal val mobileBaselineProfileHttpInterceptor: Interceptor? = MobileBaselineProfileApiInterceptor()
