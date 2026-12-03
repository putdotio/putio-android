import java.io.File
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class VerifyNoBaselineProfileFixturesTask : DefaultTask() {
    @get:InputFiles
    @get:Classpath
    abstract val projectClassesJars: ListProperty<RegularFile>

    @get:InputFiles
    @get:Classpath
    abstract val projectClassesDirs: ListProperty<Directory>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingFile: RegularFileProperty

    @get:Input
    abstract val forbiddenPackagePrefixes: ListProperty<String>

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun verify() {
        requireNoForbiddenClasses(
            projectClassesJars = projectClassesJars.get().map { it.asFile },
            projectClassesDirs = projectClassesDirs.get().map { it.asFile },
            mappingFile = mappingFile.get().asFile,
            forbiddenPackagePrefixes = forbiddenPackagePrefixes.get(),
        )
        stamp.get().asFile.writeText("passed\n")
    }
}

internal fun requireNoForbiddenClasses(
    projectClassesJars: List<File>,
    projectClassesDirs: List<File>,
    mappingFile: File,
    forbiddenPackagePrefixes: List<String>,
) {
    require(forbiddenPackagePrefixes.isNotEmpty()) { "forbiddenPackagePrefixes must not be empty" }
    if (!mappingFile.isFile) throw GradleException("R8 mapping file missing: ${mappingFile.path}")

    val matches = linkedSetOf<String>()

    fun recordIfForbidden(className: String) {
        if (forbiddenPackagePrefixes.any { prefix -> className.startsWith(prefix) }) {
            matches += className
        }
    }

    for (dir in projectClassesDirs) {
        if (!dir.isDirectory) continue
        dir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".class") }
            .forEach { file ->
                val relative = file.relativeTo(dir).invariantSeparatorsPath
                recordIfForbidden(relative.removeSuffix(".class").replace('/', '.'))
            }
    }

    for (jar in projectClassesJars) {
        if (!jar.isFile) continue
        ZipFile(jar).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".class")) {
                    recordIfForbidden(entry.name.removeSuffix(".class").replace('/', '.'))
                }
            }
        }
    }

    mappingFile.useLines { lines ->
        lines.forEach { line ->
            if (line.isNotEmpty() && !line[0].isWhitespace() && !line.startsWith('#')) {
                val arrow = line.indexOf(" -> ")
                if (arrow > 0) {
                    recordIfForbidden(line.substring(0, arrow).trim())
                }
            }
        }
    }

    if (matches.isNotEmpty()) {
        throw GradleException(
            "Release build contains forbidden baseline-profile fixture classes: ${matches.sorted().joinToString()}",
        )
    }
}
