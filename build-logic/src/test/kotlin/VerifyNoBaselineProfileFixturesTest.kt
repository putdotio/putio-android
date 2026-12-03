import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.api.GradleException
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifyNoBaselineProfileFixturesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun acceptsCleanReleaseClassesAndMapping() {
        val classesDir = temporaryFolder.newFolder("classes")
        classesDir.resolve("io/putdotio/android/MainActivity.class").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(0))
        }
        val jar = writeJar("app.jar", listOf("io/putdotio/android/auth/MobileHttpClientKt.class"))
        val mapping = writeMapping(
            """
            # compiler: R8
            io.putdotio.android.MainActivity -> a.a:
                void onCreate() -> a
            """.trimIndent(),
        )

        requireNoForbiddenClasses(
            projectClassesJars = listOf(jar),
            projectClassesDirs = listOf(classesDir),
            mappingFile = mapping,
            forbiddenPackagePrefixes = PREFIXES,
        )
    }

    @Test
    fun rejectsFixtureClassInClassesDirectory() {
        val classesDir = temporaryFolder.newFolder("classes-bad")
        classesDir.resolve("io/putdotio/android/baselineprofile/MobileBaselineProfileApiInterceptor.class").apply {
            parentFile.mkdirs()
            writeBytes(byteArrayOf(0))
        }
        val mapping = writeMapping("io.putdotio.android.MainActivity -> a.a:\n")

        val error = assertThrows(GradleException::class.java) {
            requireNoForbiddenClasses(
                projectClassesJars = emptyList(),
                projectClassesDirs = listOf(classesDir),
                mappingFile = mapping,
                forbiddenPackagePrefixes = PREFIXES,
            )
        }
        assertTrue(error.message.orEmpty().contains("MobileBaselineProfileApiInterceptor"))
    }

    @Test
    fun rejectsFixtureClassInClassesJar() {
        val jar = writeJar(
            "bad.jar",
            listOf("io/putdotio/android/baselineprofile/TvBaselineProfileApiInterceptor.class"),
        )
        val mapping = writeMapping("io.putdotio.android.MainActivity -> a.a:\n")

        val error = assertThrows(GradleException::class.java) {
            requireNoForbiddenClasses(
                projectClassesJars = listOf(jar),
                projectClassesDirs = emptyList(),
                mappingFile = mapping,
                forbiddenPackagePrefixes = PREFIXES,
            )
        }
        assertTrue(error.message.orEmpty().contains("TvBaselineProfileApiInterceptor"))
    }

    @Test
    fun rejectsFixtureClassInR8Mapping() {
        val mapping = writeMapping(
            """
            io.putdotio.android.MainActivity -> a.a:
            io.putdotio.android.baselineprofile.MobileBaselineProfileApiInterceptor -> a.b:
                1:2:okhttp3.Response intercept(okhttp3.Interceptor${'$'}Chain) -> a
            """.trimIndent(),
        )

        val error = assertThrows(GradleException::class.java) {
            requireNoForbiddenClasses(
                projectClassesJars = emptyList(),
                projectClassesDirs = emptyList(),
                mappingFile = mapping,
                forbiddenPackagePrefixes = PREFIXES,
            )
        }
        assertTrue(error.message.orEmpty().contains("MobileBaselineProfileApiInterceptor"))
    }

    @Test
    fun rejectsMissingMappingFile() {
        assertThrows(GradleException::class.java) {
            requireNoForbiddenClasses(
                projectClassesJars = emptyList(),
                projectClassesDirs = emptyList(),
                mappingFile = temporaryFolder.root.resolve("missing-mapping.txt"),
                forbiddenPackagePrefixes = PREFIXES,
            )
        }
    }

    private fun writeMapping(content: String): File =
        temporaryFolder.newFile("mapping.txt").apply { writeText(content) }

    private fun writeJar(name: String, entryNames: List<String>): File =
        temporaryFolder.newFile(name).also { jar ->
            ZipOutputStream(jar.outputStream()).use { zip ->
                entryNames.forEach { entryName ->
                    zip.putNextEntry(ZipEntry(entryName))
                    zip.write(byteArrayOf(0))
                    zip.closeEntry()
                }
            }
        }

    private companion object {
        val PREFIXES = listOf("io.putdotio.android.baselineprofile.")
    }
}
