import com.android.aapt.Resources
import java.io.File
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

object PlayBundles {
    const val USAGE = "putio-play-bundle"
}

abstract class SyncPlayBundlesTask : DefaultTask() {
    @get:Input
    abstract val mobileCode: Property<Int>

    @get:Input
    abstract val versionName: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val mobileBundle: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val tvBundle: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun sync() {
        val bundles = requirePlayBundles(mapOf("mobile" to mobileBundle.files, "TV" to tvBundle.files))
        val codes = PlayCodes(mobileCode.get())
        requireBundleVersion(bundles.first(), codes.mobile, versionName.get())
        requireBundleVersion(bundles.last(), codes.tv, versionName.get())
        fileSystem.sync {
            from(bundles)
            into(outputDirectory)
        }
    }
}

internal fun requireBundleVersion(bundle: File, code: Int, version: String) {
    val manifest = ZipFile(bundle).use { zip ->
        val entry = requireNotNull(zip.getEntry("base/manifest/AndroidManifest.xml"))
        Resources.XmlNode.parseFrom(zip.getInputStream(entry)).element
    }
    fun android(name: String) = manifest.attributeList.single {
        it.name == name && it.namespaceUri == "http://schemas.android.com/apk/res/android"
    }
    check(manifest.attributeList.single { it.name == "package" }.value == PLAY_PACKAGE) { "Unexpected Play package" }
    val actual = android("versionCode").compiledItem.prim.intDecimalValue
    val actualName = android("versionName").value
    check(actual == code && actualName == version) {
        "${bundle.name}: expected $version ($code), found $actualName ($actual)"
    }
    println("${bundle.name}: $actualName ($actual)")
}

internal fun requirePlayBundles(bundlesByApp: Map<String, Set<File>>): List<File> =
    bundlesByApp.map { (app, files) ->
        val bundles = files.filter { it.isFile && it.extension == "aab" }
        bundles.singleOrNull()
            ?: throw GradleException("A Google Play release needs one $app .aab, found ${bundles.size} in $files")
    }
