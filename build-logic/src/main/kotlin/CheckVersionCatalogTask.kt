import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class CheckVersionCatalogTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val catalog: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildSources: ConfigurableFileCollection

    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun check() {
        val root = repositoryRoot.get().asFile
        val sources = buildSources.files.associate { file -> file.relativeTo(root).invariantSeparatorsPath to file.readText() }
        val problems = versionCatalogProblems(catalog.get().asFile.readText(), sources)
        if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n"))
        stamp.get().asFile.writeText("passed\n")
    }
}

internal fun versionCatalogProblems(catalog: String, sources: Map<String, String>): List<String> {
    val entries = catalogEntries(catalog)
    val accessors = entries.associateBy { it.accessor }
    val used = mutableSetOf<CatalogEntry>()
    for (text in sources.values) {
        CATALOG_ACCESSOR.findAll(text).forEach { match ->
            var accessor = match.groupValues[1]
            while (accessor !in accessors && '.' in accessor) accessor = accessor.substringBeforeLast('.')
            accessors[accessor]?.let(used::add)
        }
        CATALOG_LOOKUP.findAll(text).forEach { match ->
            val section = CATALOG_LOOKUP_SECTIONS.getValue(match.groupValues[1])
            entries.firstOrNull { it.section == section && it.alias == match.groupValues[2] }?.let(used::add)
        }
    }
    val versionRefs = VERSION_REF.findAll(catalog).map { it.groupValues[1] }.toSet()
    val unused = entries.filter { entry ->
        entry !in used && !(entry.section == "versions" && entry.alias in versionRefs)
    }.map { "Unused version catalog alias: [${it.section}] ${it.alias}" }

    val modules = entries.mapNotNull(CatalogEntry::module).toSet()
    val hardCoded = sources.toSortedMap().flatMap { (path, text) ->
        COORDINATE.findAll(text)
            .filter { match -> "${match.groupValues[1]}:${match.groupValues[2]}" in modules }
            .map { match ->
                val line = 1 + text.substring(0, match.range.first).count { it == '\n' }
                "Hard-coded ${match.groupValues[1]}:${match.groupValues[2]} at $path:$line; use its version catalog alias"
            }
            .toList()
    }
    return unused + hardCoded
}

private data class CatalogEntry(val section: String, val alias: String, val module: String?) {
    val accessor: String
        get() {
            val dotted = alias.replace('-', '.').replace('_', '.')
            return if (section == "libraries") dotted else "$section.$dotted"
        }
}

private fun catalogEntries(catalog: String): List<CatalogEntry> {
    var section: String? = null
    return catalog.lines().mapNotNull { line ->
        SECTION.matchEntire(line.trim())?.let { match ->
            section = match.groupValues[1]
            return@mapNotNull null
        }
        val current = section?.takeIf { it in CATALOG_SECTIONS } ?: return@mapNotNull null
        val entry = ENTRY.find(line) ?: return@mapNotNull null
        val module = if (current == "libraries") {
            MODULE.find(line)?.groupValues?.get(1) ?: SHORTHAND.find(line)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }
        } else {
            null
        }
        CatalogEntry(current, entry.groupValues[1], module)
    }
}

private val CATALOG_SECTIONS = setOf("versions", "libraries", "plugins")
private val CATALOG_LOOKUP_SECTIONS = mapOf("Library" to "libraries", "Plugin" to "plugins", "Version" to "versions")
private val SECTION = Regex("""\[(\w+)]""")
private val ENTRY = Regex("""^([\w-]+)\s*=""")
private val MODULE = Regex("""\bmodule\s*=\s*"([^":]+:[^":]+)"""")
private val SHORTHAND = Regex("""=\s*"([^":]+):([^":]+):[^"]+"""")
private val VERSION_REF = Regex("""\bversion\.ref\s*=\s*"([\w-]+)"""")
private val CATALOG_ACCESSOR = Regex("""\blibs\.([\w.]+)""")
private val CATALOG_LOOKUP = Regex("""\bfind(Library|Plugin|Version)\(\s*"([\w-]+)"\s*\)""")
private val COORDINATE = Regex(""""([\w.-]+):([\w.-]+):[^"\s:]+"""")
