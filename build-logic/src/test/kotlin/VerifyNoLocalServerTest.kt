import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.api.GradleException
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifyNoLocalServerTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun acceptsAReleaseThatOnlyKnowsPutio() {
        requireNoLocalServer(apk("classes.dex" to PUTIO_API_URL))
        requireNoCleartext(manifest("""<application android:label="put.io" />"""))
    }

    @Test
    fun rejectsEachPartOfTheSettingAndAnotherAddress() {
        for (marker in LOCAL_SERVER_MARKERS) {
            assertRejected(marker) { requireNoLocalServer(apk("classes.dex" to PUTIO_API_URL, "classes2.dex" to marker)) }
        }
        assertRejected("putio_local_server") {
            requireNoLocalServer(apk("classes.dex" to PUTIO_API_URL, "res/xml/putio_local_server.xml" to ""))
        }
        assertRejected(PUTIO_API_URL) { requireNoLocalServer(apk("classes.dex" to "http://api.put.io/v2/")) }
    }

    @Test
    fun rejectsAManifestThatMayAllowPlainHttp() {
        for (attribute in listOf("networkSecurityConfig", "usesCleartextTraffic")) {
            assertRejected(attribute) { requireNoCleartext(manifest("""<application android:$attribute="x" />""")) }
        }
    }

    @Test
    fun theSettingStillHasTheNamesThatTheCheckLooksFor() {
        val debug = File("../domain/auth/src/debug")
        val setting = debug.walkTopDown().filter { it.isFile }.joinToString("\n") { "${it.name}\n${it.readText()}" }
        for (marker in LOCAL_SERVER_MARKERS) assertTrue(marker, marker in setting)
    }

    private fun assertRejected(part: String, check: () -> Unit) {
        val error = assertThrows(GradleException::class.java) { check() }
        assertTrue(error.message, part in error.message.orEmpty())
    }

    private fun apk(vararg entries: Pair<String, String>): File =
        folder.newFile().also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                for ((name, content) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                }
            }
        }

    private fun manifest(application: String): File = folder.newFile().apply { writeText(application) }
}
