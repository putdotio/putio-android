plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

val useConnectedDevicesForProfile = providers.gradleProperty("putioBaselineProfileUseConnectedDevices")
    .map(String::toBoolean)
    .orElse(false)
    .get()

android {
    namespace = "io.putdotio.android.baselineprofile.tv"
    PutioAndroidSdk.applyCompileSdk(this)

    defaultConfig {
        minSdk = 28
        targetSdk = PutioAndroidSdk.TARGET
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        missingDimensionStrategy("channel", "production")
    }

    targetProjectPath = ":tv"

    testOptions {
        managedDevices {
            localDevices {
                create("pixelTabletApi34") {
                    device = "Pixel Tablet"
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
        managedDevices += "pixelTabletApi34"
        useConnectedDevices = false
    }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
}
