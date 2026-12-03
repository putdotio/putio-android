import java.nio.file.Files
import org.gradle.api.GradleException
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RequireBaselineProfilesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun acceptsNonEmptyBaselineAndStartupProfiles() {
        val baseline = temporaryFolder.newFile("baseline-prof.txt").apply {
            writeText("Lio/putdotio/android/MainActivity;\n")
        }
        val startup = temporaryFolder.newFile("startup-prof.txt").apply {
            writeText("Lio/putdotio/android/MainActivity;\n")
        }
        requireBaselineProfileFiles("mobile", setOf(baseline, startup))
    }

    @Test
    fun rejectsMissingProfile() {
        val baseline = temporaryFolder.newFile("baseline-prof.txt").apply {
            writeText("Lio/putdotio/android/MainActivity;\n")
        }
        val missingStartup = temporaryFolder.root.resolve("startup-prof.txt")
        val error = assertThrows(GradleException::class.java) {
            requireBaselineProfileFiles("tv", setOf(baseline, missingStartup))
        }
        assertTrue(error.message.orEmpty().contains("startup-prof.txt is missing"))
    }

    @Test
    fun rejectsEmptyOrWhitespaceOnlyProfile() {
        val baseline = temporaryFolder.newFile("baseline-prof.txt").apply {
            writeText("   \n\t\n")
        }
        val startup = temporaryFolder.newFile("startup-prof.txt")
        val error = assertThrows(GradleException::class.java) {
            requireBaselineProfileFiles("mobile", setOf(baseline, startup))
        }
        assertTrue(error.message.orEmpty().contains("baseline-prof.txt is empty"))
        assertTrue(error.message.orEmpty().contains("startup-prof.txt is empty"))
    }

    @Test
    fun rejectsSymlinkProfile() {
        val target = temporaryFolder.newFile("real.txt").apply {
            writeText("Lio/putdotio/android/MainActivity;\n")
        }
        val baseline = temporaryFolder.root.resolve("baseline-prof.txt")
        Files.createSymbolicLink(baseline.toPath(), target.toPath())
        val startup = temporaryFolder.newFile("startup-prof.txt").apply {
            writeText("Lio/putdotio/android/MainActivity;\n")
        }
        val error = assertThrows(GradleException::class.java) {
            requireBaselineProfileFiles("mobile", setOf(baseline, startup))
        }
        assertTrue(error.message.orEmpty().contains("baseline-prof.txt is not a regular file"))
    }
}
