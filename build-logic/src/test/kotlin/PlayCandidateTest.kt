import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlayCandidateTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun rejectsUnsignedBundleEvenWithAPlausibleFingerprint() {
        val file = folder.newFile("mobile.aab")
        JarOutputStream(file.outputStream()).use {
            it.putNextEntry(JarEntry("base/manifest/AndroidManifest.xml"))
            it.write("unsigned".encodeToByteArray())
            it.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) { signedBundleHash(file, "0".repeat(64)) }
    }
}
