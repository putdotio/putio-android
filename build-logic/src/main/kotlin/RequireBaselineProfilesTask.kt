import java.io.File
import java.nio.file.Files
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class RequireBaselineProfilesTask : DefaultTask() {
    @get:Input
    abstract val appName: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val profileFiles: ConfigurableFileCollection

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun check() {
        requireBaselineProfileFiles(appName.get(), profileFiles.files)
        stamp.get().asFile.writeText("passed\n")
    }
}

internal val REQUIRED_BASELINE_PROFILE_FILES: List<String> = listOf(
    "baseline-prof.txt",
    "startup-prof.txt",
)

internal fun requireBaselineProfileFiles(appName: String, files: Set<File>) {
    val byName = files.associateBy(File::getName)
    val problems = REQUIRED_BASELINE_PROFILE_FILES.mapNotNull { name ->
        val file = byName[name]
        when {
            file == null || !file.exists() -> "$name is missing"
            Files.isSymbolicLink(file.toPath()) || !file.isFile -> "$name is not a regular file"
            file.length() == 0L || file.useLines { lines -> lines.none(String::isNotBlank) } -> "$name is empty"
            else -> null
        }
    }
    if (problems.isNotEmpty()) {
        throw GradleException(
            "$appName release requires generated baseline profiles (${problems.joinToString()}); " +
                "run :$appName:generateBaselineProfile or supply the CI artifact",
        )
    }
}
