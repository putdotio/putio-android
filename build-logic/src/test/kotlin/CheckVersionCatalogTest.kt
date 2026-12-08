import org.junit.Assert.assertEquals
import org.junit.Test

class CheckVersionCatalogTest {
    private val catalog = """
        [versions]
        junit = "4.13.2"
        orphanVersion = "1.0"
        playPublisher = "4.1.2"

        [libraries]
        junit = { module = "junit:junit", version.ref = "junit" }
        androidx-compose-ui = { module = "androidx.compose.ui:ui" }
        androidx-compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
        robolectric-android-all = { module = "org.robolectric:android-all-instrumented", version = "15" }
        play-publisher-gradle-plugin = { module = "com.github.triplet.gradle:play-publisher", version.ref = "playPublisher" }

        [plugins]
        play-publisher = { id = "com.github.triplet.play", version.ref = "playPublisher" }
    """.trimIndent()

    @Test
    fun reportsUnusedAliasesAndHardCodedCatalogCoordinates() {
        val sources = mapOf(
            "build-logic/build.gradle.kts" to "dependencies {\n    testImplementation(\"junit:junit:4.13.2\")\n}\n",
            "mobile/build.gradle.kts" to "debugImplementation(libs.androidx.compose.ui.tooling)\nplugins { alias(libs.plugins.play.publisher) }\n",
            "build-logic/src/main/kotlin/Robolectric.kt" to "libs.findLibrary(\"robolectric-android-all\").get()\n",
            "build-logic/src/main/kotlin/Serialization.kt" to "implementation(\"org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0\")\n",
        )

        assertEquals(
            listOf(
                "Unused version catalog alias: [versions] orphanVersion",
                "Unused version catalog alias: [libraries] junit",
                "Unused version catalog alias: [libraries] androidx-compose-ui",
                "Unused version catalog alias: [libraries] play-publisher-gradle-plugin",
                "Hard-coded junit:junit at build-logic/build.gradle.kts:2; use its version catalog alias",
            ),
            versionCatalogProblems(catalog, sources),
        )
    }

    @Test
    fun acceptsCatalogUseThroughAccessorsLookupsAndProviders() {
        val sources = mapOf(
            "build-logic/build.gradle.kts" to """
                testImplementation(libs.junit)
                compileOnly(libs.play.publisher.gradle.plugin)
                implementation(libs.androidx.compose.ui.get())
                debugImplementation(libs.androidx.compose.ui.tooling)
                val orphan = libs.versions.orphanVersion.get()
                plugins { alias(libs.plugins.play.publisher) }
                libs.findLibrary("robolectric-android-all")
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), versionCatalogProblems(catalog, sources))
    }
}
