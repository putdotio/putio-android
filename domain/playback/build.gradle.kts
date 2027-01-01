plugins {
    id("putio.android.library")
}

val media3Version = libs.versions.media3.get()
val ffmpegDecoderVersion = libs.versions.media3FfmpegDecoder.get()
val ffmpegVersion = libs.versions.ffmpeg.get()
val assMediaVersion = libs.versions.assMedia.get()
check(ffmpegDecoderVersion.startsWith("$media3Version+")) {
    "media3-ffmpeg-decoder $ffmpegDecoderVersion is built for another Media3 than $media3Version; bump them together"
}

android {
    namespace = "io.putdotio.android.playback"

    testFixtures.enable = true
    buildFeatures.buildConfig = true
    defaultConfig.buildConfigField("String", "FFMPEG_DECODER_VERSION", "\"$ffmpegDecoderVersion\"")
    defaultConfig.buildConfigField("String", "FFMPEG_VERSION", "\"$ffmpegVersion\"")
    defaultConfig.buildConfigField("String", "ASS_MEDIA_VERSION", "\"$assMediaVersion\"")
    defaultConfig.buildConfigField("String", "LIBASS_VERSION", "\"${libs.versions.libass.get()}\"")
    defaultConfig.buildConfigField("String", "FREETYPE_VERSION", "\"${libs.versions.freetype.get()}\"")
    defaultConfig.buildConfigField("String", "FRIBIDI_VERSION", "\"${libs.versions.fribidi.get()}\"")
    defaultConfig.buildConfigField("String", "HARFBUZZ_VERSION", "\"${libs.versions.harfbuzz.get()}\"")
    defaultConfig.buildConfigField("String", "FONTCONFIG_COMMIT", "\"${libs.versions.fontconfig.get()}\"")
    defaultConfig.buildConfigField("String", "LIBUNIBREAK_VERSION", "\"${libs.versions.libunibreak.get()}\"")
    defaultConfig.buildConfigField("String", "EXPAT_VERSION", "\"${libs.versions.expat.get()}\"")
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:telemetry"))
    implementation(project(":domain:account"))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.ass.kt)
    implementation(libs.ass.media)
    implementation(libs.media3.ffmpeg.decoder)
    implementation(libs.putio.sdk.kotlin)
    implementation(libs.kotlinx.coroutines.android)
    testFixturesImplementation(project(":core:common"))
    testFixturesImplementation(libs.androidx.media3.common)
    testFixturesImplementation(libs.androidx.media3.datasource)
    testFixturesImplementation(libs.putio.sdk.kotlin)
    testImplementation(testFixtures(project(":core:common")))
    testImplementation(testFixtures(project(":domain:account")))
    testImplementation(libs.okhttp)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
