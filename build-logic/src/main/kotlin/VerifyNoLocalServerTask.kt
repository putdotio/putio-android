import java.io.File
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class VerifyNoLocalServerTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile
    abstract val stamp: RegularFileProperty

    @TaskAction
    fun verify() {
        val apks = apkDirectory.get().asFile.walkTopDown().filter { it.extension == "apk" }.toList()
        if (apks.isEmpty()) throw GradleException("No APK in ${apkDirectory.get()}")
        apks.forEach(::requireNoLocalServer)
        requireNoCleartext(mergedManifest.get().asFile)
        stamp.get().asFile.writeText("passed\n")
    }
}

internal val LOCAL_SERVER_MARKERS = listOf("debug.putio.local_server", "debug.putio.local_token", "putio_local_server")
internal const val PUTIO_API_URL = "https://api.put.io/v2/"

internal fun requireNoLocalServer(apk: File) {
    var talksToPutio = false
    ZipFile(apk).use { zip ->
        for (entry in zip.entries()) {
            val content = zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.ISO_8859_1)
            val found = LOCAL_SERVER_MARKERS.filter { it in content || it in entry.name }
            if (found.isNotEmpty()) throw GradleException("${apk.name} holds the debug setting $found in ${entry.name}")
            if (entry.name.endsWith(".dex") && PUTIO_API_URL in content) talksToPutio = true
        }
    }
    if (!talksToPutio) throw GradleException("${apk.name} does not hold $PUTIO_API_URL")
}

internal fun requireNoCleartext(manifest: File) {
    val text = manifest.readText()
    for (attribute in listOf("networkSecurityConfig", "usesCleartextTraffic")) {
        if ("android:$attribute" in text) throw GradleException("${manifest.name} sets $attribute; plain http must stay refused")
    }
}
