package io.putdotio.android.telemetry

import io.putdotio.android.OpenSourceNotice

public val telemetryNotices: List<OpenSourceNotice> = listOf(
    OpenSourceNotice(
        name = "sentry-native",
        version = BuildConfig.SENTRY_NATIVE_VERSION,
        license = "MIT",
        copyright = "Copyright © 2019 Sentry and individual contributors",
        sourceUrl = "https://github.com/getsentry/sentry-native/tree/${BuildConfig.SENTRY_NATIVE_VERSION}",
        licenseUrl = "https://github.com/getsentry/sentry-native/blob/${BuildConfig.SENTRY_NATIVE_VERSION}/LICENSE",
    ),
)
