import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

internal object Nightly {
    fun reserve(state: Distribution, run: PlayAttempt, base: String): Distribution {
        check(state.baseline == base && base != run.sha)
        return state.reserve(Channel.STARFIELD, run)
    }

    private val testTree = Regex("""(?:^|/)src/(?:testFixtures|(?:test|androidTest)(?:Production|Nightly)?(?:Debug|Release)?)/""")
    private val scriptTest = Regex("""scripts/test[-_][^/]+\.(?:sh|py)""")
    private val docs = Regex("""(?:^|/)(?:README|AGENTS|CLAUDE|DESIGN|CONTRIBUTING|SECURITY|CODE_OF_CONDUCT)\.md$""")

    fun relevant(path: String): Boolean = when {
        path.startsWith("docs/") || path.startsWith(".agents/") -> false
        path.startsWith(".github/workflows/") || path.startsWith(".github/ISSUE_TEMPLATE/") -> false
        path in setOf(".github/actionlint.yaml", ".github/zizmor.yml", ".github/dependabot.yml", ".github/pull_request_template.md") -> false
        path == "package.json" || path == "pnpm-lock.yaml" -> false
        docs.containsMatchIn(path) -> false
        testTree.containsMatchIn(path) || scriptTest.matches(path) -> false
        else -> true
    }

    fun eligible(state: Distribution, head: String, changes: (String) -> List<String>): Boolean {
        if (!state.nightlyAllowed || state.baseline == head) return false
        return changes(state.baseline).any(::relevant)
    }

    fun notes(raw: String, base: String, head: String): String {
        val fallback = "Updates since ${base.take(7)} through ${head.take(7)}."
        val text = raw.trim()
        if (text.length !in 1..500 || text.any { it.isISOControl() && it != '\n' }) return fallback
        val risky = Regex("""https?://|@|[/\\]|(?:secret|password|token|credential|api.key)|\S{40}""", RegexOption.IGNORE_CASE)
        return if (risky.containsMatchIn(text)) fallback else text
    }
}

abstract class PlanPlayTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal abstract val root: DirectoryProperty
    @get:Input abstract val version: Property<String>
    @get:Input abstract val channel: Property<String>

    @TaskAction
    fun plan() {
        val head = env("GITHUB_SHA")
        val weekly = Channel.parse(channel.get()) == Channel.PRODUCTION
        val token = env("GH_TOKEN")
        val output = File(env("GITHUB_OUTPUT"))
        if (!PlayCI(token).green(head)) {
            if (weekly) output.appendText("blocked=Push CI has not passed on this commit.\n")
            return
        }
        val state = Distribution.decode(env("DELIVERY_STATE"))
        fun git(vararg args: String): String {
            val bytes = ByteArrayOutputStream()
            exec.exec {
                workingDir = root.get().asFile
                commandLine("git", *args)
                standardOutput = bytes
            }
            return bytes.toString(Charsets.UTF_8)
        }
        fun changes(base: String): List<String> {
            git("merge-base", "--is-ancestor", base, head)
            return git("diff", "--no-renames", "--name-only", "-z", base, head, "--").split('\u0000').filter(String::isNotEmpty)
        }
        val target = if (weekly) {
            Weekly.blocked(state)?.let {
                output.appendText("blocked=$it\n")
                return
            }
            Weekly.plan(state, head, version.get(), ::changes) ?: return
        } else {
            check(state.idle) { "Another Play operation is unresolved. Inspect the delivery checkpoint." }
            if (!Nightly.eligible(state, head, ::changes)) return
            version.get()
        }
        val base = if (weekly) Weekly.base(state) else state.baseline
        output.appendText("base=$base\nversion=$target\n")
    }
}
