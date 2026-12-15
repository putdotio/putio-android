import com.android.aapt.Resources
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction

enum class Artwork(val directory: String) {
    BLUEPRINT("blueprint"),
    CHARCOAL("main"),
    STARFIELD("starfield");

    companion object {
        fun select(variant: String, requested: String?, distribution: Boolean): Artwork {
            require(requested == null || requested in setOf("charcoal", "starfield")) { "Unknown Play artwork" }
            if (variant != "productionRelease") return BLUEPRINT
            require(!distribution || requested != null) { "Select playArtwork=charcoal or starfield for Play bundles" }
            return if (requested == "starfield") STARFIELD else CHARCOAL
        }
    }
}

abstract class VerifyArtworkTask : DefaultTask() {
    @get:InputFile abstract val bundle: RegularFileProperty
    @get:Input abstract val identity: Property<Artwork>
    @get:Input abstract val mobile: Property<Boolean>
    @get:Internal abstract val root: DirectoryProperty

    @TaskAction
    fun verify() {
        ZipFile(bundle.get().asFile).use { zip ->
            BundleArtwork(zip).verify(root.get().asFile, identity.get(), mobile.get())
        }
        logger.lifecycle("${bundle.get().asFile.name}: ${identity.get()}")
    }
}

private class BundleArtwork(private val zip: ZipFile) {
    private fun bytes(path: String) = zip.getInputStream(requireNotNull(zip.getEntry("base/$path")) {
        "Missing $path in ${zip.name}"
    }).use { it.readBytes() }

    private val drawables = Resources.ResourceTable.parseFrom(bytes("resources.pb")).packageList.flatMap { pkg ->
        pkg.typeList.filter { it.name == "drawable" }.flatMap { type ->
            type.entryList.map { entry ->
                val id = (pkg.packageId.id shl 24) or (type.typeId.id shl 16) or entry.entryId.id
                id to entry.name
            }
        }
    }.toMap()

    private fun references(path: String): List<String> {
        fun collect(element: Resources.XmlElement): List<String> =
            element.attributeList.mapNotNull { drawables[it.compiledItem.ref.id] } +
                element.childList.flatMap { collect(it.element) }
        return collect(Resources.XmlNode.parseFrom(bytes("res/drawable/$path.xml")).element)
    }

    fun verify(root: File, artwork: Artwork, mobile: Boolean) {
        val manifest = Resources.XmlNode.parseFrom(bytes("manifest/AndroidManifest.xml")).element
        val app = manifest.childList.single { it.element.name == "application" }.element
        fun drawable(name: String) = drawables[app.attributeList.single { it.name == name }.compiledItem.ref.id]
        val module = if (mobile) "mobile" else "tv"
        val dir = "$module/src/${artwork.directory}/res"
        val square = if (artwork == Artwork.CHARCOAL) "core/design/src/main/res" else dir
        for (density in DesignAssets.LAUNCHER_ICON_DENSITIES.keys) {
            val path = "drawable-$density"
            compare(root.resolve("$square/$path/putio_icon.png"))
            if (mobile) compare(root.resolve("$dir/$path/putio_launcher_art.png"))
        }
        if (mobile) {
            check(drawable("icon") == "putio_launcher")
            check(references("putio_launcher") == listOf("putio_launcher_art", "putio_launcher_art", "putio_launcher_monochrome"))
        } else {
            check(drawable("icon") == "putio_icon" && drawable("banner") == "tv_banner")
            for (name in listOf("tv_launcher_card", "tv_banner")) {
                check(references(name) == listOf("tv_backdrop", "tv_mark"))
            }
            val layers = when (artwork) {
                Artwork.CHARCOAL -> emptyList()
                Artwork.BLUEPRINT -> listOf(DesignAssets.TV_LAYERS.getValue("blueprint-grid"))
                Artwork.STARFIELD -> DesignAssets.TV_LAYERS.filterKeys { it.startsWith("nightly-") }.values
            }
            layers.forEach { compare(root.resolve(it)) }
            check(references("tv_backdrop").toSet() == layers.map { File(it).nameWithoutExtension }.toSet())
            check(references("tv_mark") == if (artwork == Artwork.BLUEPRINT) emptyList() else listOf("putio_wordmark"))
        }
    }

    private fun compare(source: File) {
        val expected = ImageIO.read(source)
        val actual = ImageIO.read(bytes("res/${source.parentFile.name}-v4/${source.name}").inputStream())
        check(expected.width == actual.width && expected.height == actual.height &&
            (0 until actual.height).all { y ->
                (0 until actual.width).all { x ->
                    val pixel = expected.getRGB(x, y)
                    val other = actual.getRGB(x, y)
                    pixel == other || (pixel ushr 24 == 0 && other ushr 24 == 0)
                }
            }
        ) { "Packaged art differs from ${source.name} in ${source.parentFile.name}" }
    }
}
