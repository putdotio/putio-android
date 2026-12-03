plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

val useConnectedDevicesForProfile = providers.gradleProperty("putioBaselineProfileUseConnectedDevices")
    .map(String::toBoolean)
    .orElse(false)
    .get()

android {
    namespace = "io.putdotio.android.baselineprofile.mobile"
    PutioAndroidSdk.applyCompileSdk(this)

    defaultConfig {
        minSdk = 28
        targetSdk = PutioAndroidSdk.TARGET
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        missingDimensionStrategy("channel", "production")
    }

    targetProjectPath = ":mobile"

    testOptions {
        managedDevices {
            localDevices {
                create("pixel6Api34") {
                    device = "Pixel 6"
                    apiLevel = 34
                    systemImageSource = "aosp"
                }
            }
        }
    }
}

baselineProfile {
    if (useConnectedDevicesForProfile) {
        useConnectedDevices = true
    } else {
        managedDevices += "pixel6Api34"
        useConnectedDevices = false
    }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
}
