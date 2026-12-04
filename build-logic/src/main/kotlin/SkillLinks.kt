import java.io.File
import java.nio.file.Files
import org.gradle.api.GradleException

object SkillLinks {
    const val SKILLS_PATH = ".agents/skills"
    const val LINKS_PATH = ".claude/skills"

    fun checkLinks(root: File) {
        val problems = linkProblems(root)
        if (problems.isNotEmpty()) {
            throw GradleException(
                problems.joinToString("\n", prefix = "Skills are not linked from $LINKS_PATH:\n", postfix = "\n$LINK_FIX") { "- $it" },
            )
        }
    }

    private fun linkProblems(root: File): List<String> {
        val skills = root.resolve(SKILLS_PATH).listFiles(File::isDirectory).orEmpty().map { it.name }.toSet()
        val links = root.resolve(LINKS_PATH).listFiles().orEmpty().filter { it.name != FINDER_METADATA }.associateBy { it.name }
        val missing = (skills - links.keys).sorted().map { "$LINKS_PATH/$it is missing" }
        val wrong = links.toSortedMap().mapNotNull { (name, link) ->
            val expected = "../../$SKILLS_PATH/$name"
            val target = if (Files.isSymbolicLink(link.toPath())) {
                Files.readSymbolicLink(link.toPath()).toString().let { if (File.separatorChar == '\\') it.replace('\\', '/') else it }
            } else {
                null
            }
            when {
                target == null -> "$LINKS_PATH/$name is not a link to $expected"
                target != expected -> "$LINKS_PATH/$name links to $target, not $expected"
                name !in skills -> "$LINKS_PATH/$name links to a missing skill"
                else -> null
            }
        }
        return missing + wrong
    }

    private const val FINDER_METADATA = ".DS_Store"
    private const val LINK_FIX = "Link each skill as $LINKS_PATH/<name> -> ../../$SKILLS_PATH/<name>."
}
