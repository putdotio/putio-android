import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.work.DisableCachingByDefault

internal val Project.quickChecks: Boolean
    get() = providers.gradleProperty("quickChecks").map(String::toBoolean).getOrElse(false)

private val CLASS = Regex("""\bclass (\w+)""")

/** Every class in a file that names a runner. Plain tests keep to their own files. */
internal fun robolectricTestClasses(sources: Iterable<File>): List<String> =
    sources.map(File::readText).filter { "@RunWith(" in it }
        .flatMap { text -> CLASS.findAll(text).map { it.groupValues[1] } }
        .flatMap { listOf("**/$it.class", "**/$it\$*.class") }

fun Project.useOfflineRobolectric() {
    if (quickChecks) {
        val sources = fileTree("src") { include("test*/**/*.kt") }
        tasks.withType<Test>().configureEach { exclude(robolectricTestClasses(sources)) }
        return
    }
    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
    val androidAll = files(
        listOf(
            "robolectricAndroidAll" to libs.findLibrary("robolectric-android-all"),
            "robolectricAndroidAllApi26" to libs.findLibrary("robolectric-android-all-api26"),
        ).map { (name, library) ->
            configurations.create(name) {
                isCanBeConsumed = false
                isCanBeResolved = true
            }.also { dependencies.add(it.name, library.get()) }
        },
    )
    val linked = tasks.register<LinkRobolectricAndroidAll>("linkRobolectricAndroidAll") {
        jars.from(androidAll)
        directory.set(layout.buildDirectory.dir("robolectric-android-all"))
    }
    tasks.withType<Test>().configureEach {
        dependsOn(linked)
        jvmArgumentProviders.add(RobolectricOfflineArguments(androidAll, linked.flatMap { it.directory }))
    }
}

@DisableCachingByDefault(because = "Links files from Gradle's dependency cache; nothing to store")
abstract class LinkRobolectricAndroidAll : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val jars: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val directory: DirectoryProperty

    @TaskAction
    fun link() {
        val target = directory.get().asFile.toPath()
        target.toFile().listFiles()?.forEach { Files.deleteIfExists(it.toPath()) }
        jars.forEach { jar ->
            val link = target.resolve(jar.name)
            try {
                Files.createLink(link, jar.toPath())
            } catch (_: IOException) {
                Files.copy(jar.toPath(), link)
            } catch (_: UnsupportedOperationException) {
                Files.copy(jar.toPath(), link)
            }
        }
    }
}

class RobolectricOfflineArguments(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    val androidAll: FileCollection,
    @get:Internal
    val directory: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf(
        "-Drobolectric.offline=true",
        "-Drobolectric.dependency.dir=${directory.get().asFile}",
    )
}
