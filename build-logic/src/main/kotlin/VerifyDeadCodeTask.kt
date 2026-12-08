import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class VerifyDeadCodeTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val usageFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val packagePrefix: Property<String>

    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun verify() {
        val usage = usageFile.get().asFile
        if (!usage.isFile) throw GradleException("R8 usage file missing: ${usage.path}")
        val root = repositoryRoot.get().asFile
        val texts = sources.files.associate { file -> file.relativeTo(root).invariantSeparatorsPath to file.readText() }
        val dead = findDeadCode(usage.readLines(), texts, packagePrefix.get())
        if (dead.isNotEmpty()) {
            throw GradleException(
                "R8 removed these declarations and nothing in the repository references them; delete them:\n" +
                    dead.joinToString("\n"),
            )
        }
        stamp.get().asFile.writeText("passed\n")
    }
}

internal fun findDeadCode(usage: List<String>, sources: Map<String, String>, packagePrefix: String): List<String> {
    val removed = removedNames(usage, packagePrefix)
    val index = SourceIndex(sources)
    val candidates = removed.names + removed.facades.flatMap(index::topLevelNames)
    return candidates.toSortedSet()
        .filter { name -> index.declarationCount(name) > 0 && index.referenceCount(name) <= index.declarationCount(name) }
        .flatMap(index::reportableDeclarations)
        .sorted()
}

private class RemovedNames(val names: Set<String>, val facades: Set<String>)

private fun removedNames(usage: List<String>, packagePrefix: String): RemovedNames {
    val names = mutableSetOf<String>()
    val facades = mutableSetOf<String>()
    var owner: String? = null
    for (line in usage) {
        if (line.isBlank()) continue
        if (!line.startsWith(" ")) {
            val className = line.trim().removeSuffix(":")
            owner = className.takeIf { it.startsWith(packagePrefix) }
            if (owner != null && !line.trimEnd().endsWith(":")) {
                val segments = className.substringAfterLast('.').split('$')
                when {
                    segments.size == 1 && segments[0].endsWith("Kt") -> facades += className
                    segments.last().all(Char::isDigit) -> Unit
                    segments.first().startsWith("ComposableSingletons") -> Unit
                    else -> names += segments.last()
                }
            }
            continue
        }
        if (owner == null) continue
        val member = line.trim()
        val raw = if ('(' in member) member.substringBefore('(').substringAfterLast(' ') else member.substringAfterLast(' ')
        val name = raw.substringBefore('-').substringBefore('$')
        if (name.isEmpty() || name.startsWith("<") || name.startsWith("access")) continue
        names += name
        if ('(' in member) {
            ACCESSOR.matchEntire(name)?.let { match ->
                val property = match.groupValues[2]
                names += property
                names += property.replaceFirstChar(Char::lowercaseChar)
            }
        }
    }
    return RemovedNames(names, facades)
}

private class Declaration(
    val path: String,
    val line: Int,
    val name: String,
    val reportable: Boolean,
)

private class SourceIndex(sources: Map<String, String>) {
    private val references = HashMap<String, Int>()
    private val declarations = HashMap<String, MutableList<Declaration>>()
    private val topLevel = HashMap<String, MutableList<String>>()

    init {
        for ((path, text) in sources) {
            IDENTIFIER.findAll(text).forEach { references.merge(it.value, 1, Int::plus) }
            if (path.endsWith(".kt")) index(path, text)
        }
    }

    fun referenceCount(name: String): Int = references[name] ?: 0

    fun declarationCount(name: String): Int = declarations[name]?.size ?: 0

    fun topLevelNames(facade: String): List<String> = topLevel[facade].orEmpty()

    fun reportableDeclarations(name: String): List<String> =
        declarations[name].orEmpty().filter(Declaration::reportable).map { "${it.path}:${it.line}: ${it.name}" }

    private fun index(path: String, text: String) {
        val packageName = PACKAGE.find(text)?.groupValues?.get(1)
        val facade = listOfNotNull(packageName, path.substringAfterLast('/').removeSuffix(".kt") + "Kt").joinToString(".")
        val main = "/src/main/" in "/$path"
        val equalityHeaders = equalityHeaderLines(text)
        text.lines().forEachIndexed { index, line ->
            val lineNumber = index + 1
            val topLevelLine = line.firstOrNull()?.let { !it.isWhitespace() && it != '}' && it != ')' } == true
            DECLARATION.findAll(line).forEach { match ->
                val name = match.groupValues[3]
                val equalityProperty = match.groupValues[1] in PROPERTY_KEYWORDS && equalityHeaders.any { lineNumber in it }
                val declaration = Declaration(
                    path = path,
                    line = lineNumber,
                    name = name,
                    reportable = main && !OVERRIDE.containsMatchIn(line) && !equalityProperty,
                )
                declarations.getOrPut(name, ::mutableListOf) += declaration
                if (topLevelLine) topLevel.getOrPut(facade, ::mutableListOf) += name
            }
        }
    }
}

private fun equalityHeaderLines(text: String): List<IntRange> =
    EQUALITY_CLASS_HEADER.findAll(text).mapNotNull { match ->
        val open = match.range.last + 1
        if (open >= text.length || text[open] != '(') return@mapNotNull null
        var depth = 0
        val close = (open until text.length).firstOrNull { position ->
            when (text[position]) {
                '(' -> depth++
                ')' -> depth--
            }
            depth == 0
        } ?: return@mapNotNull null
        lineOf(text, open)..lineOf(text, close)
    }.toList()

private fun lineOf(text: String, offset: Int): Int = 1 + text.substring(0, offset).count { it == '\n' }

private val IDENTIFIER = Regex("""[A-Za-z_][A-Za-z0-9_]*""")
private val PACKAGE = Regex("""(?m)^package\s+([\w.]+)""")
private val ACCESSOR = Regex("""(get|set|is)([A-Z]\w*)""")
private val OVERRIDE = Regex("""\boverride\b""")
private val EQUALITY_CLASS_HEADER = Regex("""\b(?:data|value)\s+class\s+\w+(?:<[^>]*>)?\s*""")
private val PROPERTY_KEYWORDS = setOf("val", "var")
private val DECLARATION = Regex(
    """\b(fun|val|var|class|object|interface|typealias)\s+(<[^>]*>\s*)?(?:[\w.?<>, *]+?\.)?([A-Za-z_]\w*)(?=\s*[(:=<{]|\s*$|\s+(?:by|get|set|private|internal)\b)""",
)
