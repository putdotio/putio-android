import java.io.File
import java.nio.file.Files
import org.gradle.api.GradleException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SkillLinksTest {
    private val root: File = Files.createTempDirectory("skill-links").toFile()

    @After
    fun deleteRoot() {
        root.deleteRecursively()
    }

    @Test
    fun aLinkedSkillPassesAndFinderMetadataIsSkipped() {
        skill("demo")
        root.resolve(".claude/skills/.DS_Store").writeText("finder")
        SkillLinks.checkLinks(root)
    }

    @Test
    fun everySkillNeedsItsLink() {
        skill("demo")
        Files.delete(root.resolve(".claude/skills/demo").toPath())
        assertRejected(".claude/skills/demo is missing")
    }

    @Test
    fun aLinkMustPointAtItsSkill() {
        skill("demo")
        skill("other")
        val link = root.resolve(".claude/skills/demo").toPath()
        Files.delete(link)
        Files.createSymbolicLink(link, File("../../.agents/skills/other").toPath())
        assertRejected(".claude/skills/demo links to ../../.agents/skills/other, not ../../.agents/skills/demo")
    }

    @Test
    fun aBackslashLinkIsWrongWhereBackslashIsNotASeparator() {
        assumeTrue(File.separatorChar == '/')
        skill("demo")
        val link = root.resolve(".claude/skills/demo").toPath()
        Files.delete(link)
        Files.createSymbolicLink(link, File("..\\..\\.agents\\skills\\demo").toPath())
        assertRejected(".claude/skills/demo links to ..\\..\\.agents\\skills\\demo, not ../../.agents/skills/demo")
    }

    @Test
    fun aCopiedSkillIsNotALink() {
        skill("demo")
        val link = root.resolve(".claude/skills/demo")
        Files.delete(link.toPath())
        link.resolve("SKILL.md").apply { parentFile.mkdirs() }.writeText("# Demo\n")
        assertRejected(".claude/skills/demo is not a link to ../../.agents/skills/demo")
    }

    @Test
    fun aDanglingLinkFails() {
        skill("demo")
        Files.createSymbolicLink(root.resolve(".claude/skills/gone").toPath(), File("../../.agents/skills/gone").toPath())
        assertRejected(".claude/skills/gone links to a missing skill")
    }

    private fun skill(name: String) {
        val dir = root.resolve(".agents/skills/$name")
        dir.resolve("SKILL.md").apply { parentFile.mkdirs() }.writeText("# $name\n")
        val links = root.resolve(".claude/skills").apply { mkdirs() }
        Files.createSymbolicLink(links.resolve(name).toPath(), File("../../.agents/skills/$name").toPath())
    }

    private fun assertRejected(message: String) {
        val error = assertThrows(GradleException::class.java) { SkillLinks.checkLinks(root) }
        assertTrue(error.message, error.message!!.contains("- $message\n"))
    }
}
