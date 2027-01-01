plugins {
    id("putio.android.library")
}

android {
    namespace = "io.putdotio.android.telemetry"
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
    buildFeatures.buildConfig = true
    defaultConfig.buildConfigField("String", "SENTRY_NATIVE_VERSION", "\"${libs.versions.sentryNative.get()}\"")

    testFixtures.enable = true
}

dependencies {
    implementation(project(":core:common"))
    implementation(libs.posthog.android)
    implementation(libs.sentry.android.core)
    implementation(libs.sentry.android.ndk)
    implementation(libs.okhttp)
    testFixturesImplementation(libs.robolectric)
    testImplementation(libs.putio.sdk.kotlin)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
