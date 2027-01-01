import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.HostTestBuilder
import com.android.build.api.variant.ScopedArtifacts
import com.mikepenz.aboutlibraries.plugin.AboutLibrariesExtension
import com.mikepenz.aboutlibraries.plugin.DuplicateMode
import com.mikepenz.aboutlibraries.plugin.StrictMode
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import io.sentry.android.gradle.extensions.SentryPluginExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

class PutioAndroidApplicationPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.apply("io.gitlab.arturbosch.detekt")
        pluginManager.apply("com.mikepenz.aboutlibraries.plugin.android")

        extensions.configure<ApplicationExtension> {
            namespace = "io.putdotio.android"
            PutioAndroidSdk.applyCompileSdk(this)

            defaultConfig {
                minSdk = PutioAndroidSdk.MIN
                targetSdk = PutioAndroidSdk.TARGET
                val version = putioVersionName()
                versionCode = putioVersionCode(version)
                versionName = version
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }

            flavorDimensions += "channel"
            productFlavors {
                create("production") {
                    dimension = "channel"
                    isDefault = true
                }
                create("nightly") {
                    dimension = "channel"
                    applicationIdSuffix = ".nightly"
                    versionNameSuffix = "-nightly"
                }
            }

            defaultConfig.buildConfigField("String", "PUTIO_SENTRY_DSN", "\"\"")
            defaultConfig.buildConfigField("String", "PUTIO_POSTHOG_TOKEN", "\"\"")

            providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull?.let { keystore ->
                val upload = signingConfigs.create("upload") {
                    storeFile = file(keystore)
                    storePassword = requiredEnvironment("ANDROID_KEYSTORE_PASSWORD")
                    keyAlias = requiredEnvironment("ANDROID_KEY_ALIAS")
                    keyPassword = requiredEnvironment("ANDROID_KEY_PASSWORD")
                }
                buildTypes.getByName("release").signingConfig = upload
            }

            buildTypes.configureEach {
                optimization { keepRules { ignoreFrom("com.posthog:posthog-android") } }
            }

            buildTypes {
                getByName("debug") {
                    applicationIdSuffix = ".debug"
                    proguardFiles(
                        getDefaultProguardFile("proguard-android-optimize.txt"),
                        "proguard-rules.pro",
                    )
                }
                getByName("release") {
                    buildConfigField("String", "PUTIO_SENTRY_DSN", "\"${sentryDsn()}\"")
                    buildConfigField("String", "PUTIO_POSTHOG_TOKEN", "\"$POSTHOG_TOKEN\"")
                    isMinifyEnabled = true
                    isShrinkResources = true
                    proguardFiles(
                        getDefaultProguardFile("proguard-android-optimize.txt"),
                        "proguard-rules.pro",
                    )
                }
            }

            lint {
                warningsAsErrors = true
                abortOnError = true
                lintConfig = rootProject.file("lint.xml")
                ignoreTestSources = quickChecks
                checkReleaseBuilds = false
            }

            packaging.jniLibs.excludes += listOf(
                "**/libc++_shared.so",
                "lib/armeabi-v7a/libass*.so",
                "lib/x86/libass*.so",
            )

            testOptions.unitTests.isIncludeAndroidResources = true

            buildFeatures.buildConfig = true

            androidResources.localeFilters += "en"
        }

        extensions.configure<AboutLibrariesExtension> {
            offlineMode.set(true)
            export.excludeFields.addAll("description", "developers", "organization", "funding", "Scm.connection", "Scm.developerConnection")
            library.duplicationMode.set(DuplicateMode.MERGE)
            license.strictMode.set(StrictMode.FAIL)
            license.allowedLicenses.addAll(ALLOWED_LICENSES)
        }

        useOfflineRobolectric()
        tasks.withType<Test>().configureEach {
            maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
        }
        uploadDebugFilesToSentry()

        extensions.configure<DetektExtension> {
            config.setFrom(rootProject.file("detekt.yml"))
            buildUponDefaultConfig = true
            source.setFrom("src")
        }

        val app = path.removePrefix(":")
        val requireBaselineProfiles = tasks.register<RequireBaselineProfilesTask>("requireBaselineProfiles") {
            group = "verification"
            description = "Require non-empty generated baseline and startup profiles for a Google Play release"
            appName.set(app)
            profileFiles.from(
                REQUIRED_BASELINE_PROFILE_FILES.map { name ->
                    layout.projectDirectory.file("src/main/generated/baselineProfiles/$name")
                },
            )
            stamp.set(layout.buildDirectory.file("verification/requireBaselineProfiles.stamp"))
        }

        extensions.configure<ApplicationAndroidComponentsExtension> {
            beforeVariants(selector().withFlavor("channel" to "nightly")) { variant ->
                variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = false
            }
            beforeVariants(selector().withFlavor("channel" to "nightly").withBuildType("debug")) { variant ->
                variant.isMinifyEnabled = true
                variant.shrinkResources = true
                variant.debuggable = false
                variant.profileable = true
            }

            onVariants { variant ->
                val artwork = Artwork.select(
                    variant.name, providers.gradleProperty("playChannel").orNull, providers.gradleProperty("playMobileCode").isPresent,
                )
                if (artwork != Artwork.CHARCOAL) {
                    variant.sources.res?.addStaticSourceDirectory("src/${artwork.directory}/res")
                }
                checkNotNull(variant.buildConfigFields).put("ARTWORK", BuildConfigField("String", "\"${artwork.name}\"", null))
                tasks.register<VerifyArtworkTask>("verify${variant.name.replaceFirstChar(Char::titlecase)}Artwork") {
                    dependsOn(":checkDesignAssets", "bundle${variant.name.replaceFirstChar(Char::titlecase)}")
                    bundle.set(variant.artifacts.get(SingleArtifact.BUNDLE))
                    identity.set(artwork)
                    mobile.set(target.path == ":mobile")
                    root.set(rootProject.layout.projectDirectory)
                }
                if (variant.name == "productionRelease") {
                    providers.gradleProperty("playMobileCode").orNull?.let { value ->
                        val codes = PlayCodes(value.toInt())
                        variant.outputs.single().versionCode.set(if (path == ":mobile") codes.mobile else codes.tv)
                    }
                }
                val launcherManifest = tasks.register<VerifyLauncherManifestTask>(
                    "verify${variant.name.replaceFirstChar(Char::titlecase)}LauncherManifest",
                ) {
                    group = "verification"
                    description = "Require launcher entries for MainActivity in the ${variant.name} merged manifest"
                    mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                    activity.set("io.putdotio.android.MainActivity")
                    launcherCategories.add("android.intent.category.LAUNCHER")
                }
                tasks.named("check") { dependsOn(launcherManifest) }

                if (variant.buildType == "release") {
                    val bundle = "bundle${variant.name.replaceFirstChar(Char::titlecase)}"
                    tasks.matching { it.name == bundle }.configureEach {
                        dependsOn(":core:design:requireBrandFonts")
                        mustRunAfter(requireBaselineProfiles)
                    }

                    tasks.register<VerifyR8KeepTask>(
                        "verify${variant.name.replaceFirstChar(Char::titlecase)}R8Keep",
                    ) {
                        group = "verification"
                        description = "Require R8 to keep PostHog event classes and fields in ${variant.name}"
                        seedsFile.set(
                            layout.file(
                                variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE)
                                    .map { it.asFile.parentFile.resolve("seeds.txt") },
                            ),
                        )
                        requiredClasses.addAll(REQUIRED_R8_KEPT_CLASSES)
                        stamp.set(layout.buildDirectory.file("verification/${variant.name}R8Keep.stamp"))
                    }

                    tasks.register<VerifyDeadCodeTask>(
                        "verify${variant.name.replaceFirstChar(Char::titlecase)}DeadCode",
                    ) {
                        group = "verification"
                        description = "Fail on declarations R8 removed from ${variant.name} that no repository source references"
                        usageFile.set(
                            layout.file(
                                variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE)
                                    .map { it.asFile.parentFile.resolve("usage.txt") },
                            ),
                        )
                        sources.from(
                            rootProject.fileTree(rootProject.projectDir) {
                                include("**/src/**/*.kt", "**/src/**/*.xml", "**/*.kts", "**/*.pro")
                                exclude(REPOSITORY_SCAN_EXCLUDES)
                                exclude("build-logic/**")
                            },
                        )
                        packagePrefix.set("io.putdotio.")
                        repositoryRoot.set(rootProject.layout.projectDirectory)
                        stamp.set(layout.buildDirectory.file("verification/${variant.name}DeadCode.stamp"))
                    }

                    tasks.register<VerifyNoLocalServerTask>(
                        "verify${variant.name.replaceFirstChar(Char::titlecase)}NoLocalServer",
                    ) {
                        group = "verification"
                        description = "Require put.io over https and no local server setting in ${variant.name}"
                        apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
                        mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                        stamp.set(layout.buildDirectory.file("verification/${variant.name}NoLocalServer.stamp"))
                    }

                    val noFixtures = tasks.register<VerifyNoBaselineProfileFixturesTask>(
                        "verify${variant.name.replaceFirstChar(Char::titlecase)}NoBaselineProfileFixtures",
                    ) {
                        group = "verification"
                        description = "Require zero baseline-profile fixture classes in ${variant.name}"
                        mappingFile.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
                        forbiddenPackagePrefixes.addAll(FORBIDDEN_RELEASE_FIXTURE_PREFIXES)
                        stamp.set(layout.buildDirectory.file("verification/${variant.name}NoBaselineProfileFixtures.stamp"))
                    }
                    variant.artifacts.forScope(ScopedArtifacts.Scope.PROJECT)
                        .use(noFixtures)
                        .toGet(
                            ScopedArtifact.CLASSES,
                            VerifyNoBaselineProfileFixturesTask::projectClassesJars,
                            VerifyNoBaselineProfileFixturesTask::projectClassesDirs,
                        )
                }
            }
        }
    }

    private fun Project.uploadDebugFilesToSentry() {
        val token = providers.environmentVariable("SENTRY_AUTH_TOKEN").filter(String::isNotBlank)
        if (!token.isPresent) return
        pluginManager.apply("io.sentry.android.gradle")
        extensions.configure<SentryPluginExtension> {
            authToken.set(token)
            org.set("putio")
            projectName.set(providers.environmentVariable("SENTRY_PROJECT"))
            ignoredBuildTypes.set(setOf("debug"))
            uploadNativeSymbols.set(true)
            includeDependenciesReport.set(false)
            includeSourceContext.set(false)
            telemetry.set(false)
            tracingInstrumentation.enabled.set(false)
            autoInstallation.enabled.set(false)
            runtimeOptimizations.enabled.set(false)
        }
    }

    private fun Project.putioVersionCode(versionName: String): Int {
        val (major, minor, patch) = versionName.split('.').map(String::toInt)
        val app = when (path) {
            ":mobile" -> 0
            ":tv" -> 1
            else -> error("No version code slot for $path")
        }
        return major * 1_000_000 + minor * 10_000 + patch * 10 + app
    }

    private fun Project.putioVersionName(): String {
        val value = providers.gradleProperty("putioVersionName").get().trim()
        require(VERSION_NAME.matches(value) && value.substringBefore('.').toInt() <= MAX_MAJOR) {
            "putioVersionName must look like 3.0.0, with major up to $MAX_MAJOR, minor up to 99 " +
                "and patch up to 999, got '$value'"
        }
        return value
    }

    private fun Project.requiredEnvironment(name: String): String =
        providers.environmentVariable(name).orNull?.takeIf { it.isNotEmpty() }
            ?: error("ANDROID_KEYSTORE_PATH is set, so $name must be too")

    private fun Project.sentryDsn(): String {
        val dsn = providers.environmentVariable("PUTIO_SENTRY_DSN").getOrElse("").trim()
        require(dsn.isEmpty() || SENTRY_DSN.matches(dsn)) {
            "PUTIO_SENTRY_DSN must be empty or https://<key>@<host>/<project id>"
        }
        return dsn
    }

    private companion object {
        val ALLOWED_LICENSES = listOf("Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "ISC", "ASDKL")
        val REQUIRED_R8_KEPT_CLASSES = listOf("com.posthog.PostHogEvent", "com.posthog.internal.PostHogBatchEvent")
        val FORBIDDEN_RELEASE_FIXTURE_PREFIXES = listOf("io.putdotio.android.baselineprofile.")
        const val POSTHOG_TOKEN = "phc_DcWvN8MzbwTfNxki3GhGuBBBDHY5sfvtxfaKZQ3iRDvm"
        const val MAX_MAJOR = 2_099
        val VERSION_NAME = Regex("""[1-9]\d{0,3}\.(0|[1-9]\d?)\.(0|[1-9]\d{0,2})""")
        val SENTRY_DSN = Regex("""https://[A-Za-z0-9]+@[A-Za-z0-9.-]+/[0-9]+""")
    }
}
