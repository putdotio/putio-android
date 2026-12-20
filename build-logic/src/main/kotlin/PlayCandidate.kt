import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.jar.JarFile
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.TaskAction

internal const val PLAY_PACKAGE = "io.put.putio"
private val digest = Regex("[0-9a-f]{64}")
private val signatureFile = Regex("""META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))""", RegexOption.IGNORE_CASE)

internal data class Candidate(
    val sha: String,
    val version: String,
    val codes: PlayCodes,
    val mobileHash: String,
    val tvHash: String,
    val certificate: String,
    val channel: Channel = Channel.CHARCOAL,
) {
    init {
        require(sha.matches(Regex("[0-9a-f]{40}")))
        require(version.matches(Regex("""[1-9]\d{0,3}\.(0|[1-9]\d?)\.(0|[1-9]\d{0,2})""")))
        require(listOf(mobileHash, tvHash, certificate).all(digest::matches) && mobileHash != tvHash)
    }

    val tag get() = "play-candidate/${codes.tv}"
    val receipt get() = "${channel.name.lowercase()} $sha $version ${codes.mobile} $mobileHash ${codes.tv} $tvHash $certificate"

    fun notification(live: Boolean = false, notes: String? = null) = buildJsonObject {
        require(!live || channel == Channel.CHARCOAL)
        val event = when {
            channel == Channel.PRODUCTION -> "submitted"
            live -> "release-live"
            channel == Channel.STARFIELD -> "nightly-ready"
            else -> "candidate-ready"
        }
        put("event", event)
        put("sha", sha)
        put("version", version)
        put("build", "${codes.mobile} / ${codes.tv}")
        if (!live && notes != null) put("notes", notes)
    }

    fun report(live: Boolean = false, notes: String? = null) {
        File(env("GITHUB_OUTPUT")).appendText("receipt=${notification(live, notes)}\n")
    }

    companion object {
        fun parse(text: String, expected: Channel = Channel.CHARCOAL): Candidate {
            val fields = text.split(" ")
            require(fields.size == 8)
            val candidate = Candidate(fields[1], fields[2], PlayCodes(fields[3].toInt()), fields[4], fields[6], fields[7], expected)
            require(candidate.receipt == text) { "Expected a canonical $expected receipt" }
            return candidate
        }
    }
}

internal fun signedBundleHash(bundle: File, certificate: String): String {
    require(digest.matches(certificate)) { "Expected a lowercase SHA-256 upload certificate fingerprint" }
    JarFile(bundle, true).use { jar ->
        requireNotNull(jar.getJarEntry("base/manifest/AndroidManifest.xml"))
        val names = mutableSetOf<String>()
        for (entry in jar.entries()) {
            require(names.add(entry.name)) { "Duplicate bundle entry: ${entry.name}" }
            if (entry.isDirectory || entry.name.matches(signatureFile)) continue
            jar.getInputStream(entry).use { it.copyTo(OutputStream.nullOutputStream()) }
            val signer = requireNotNull(entry.codeSigners?.singleOrNull()) { "Unsigned or multiply signed entry: ${entry.name}" }
            check(DesignAssets.sha256(signer.signerCertPath.certificates.first().encoded) == certificate) {
                "Unexpected upload certificate for ${bundle.name}"
            }
        }
    }
    val hash = MessageDigest.getInstance("SHA-256")
    java.security.DigestInputStream(bundle.inputStream(), hash).use { it.copyTo(OutputStream.nullOutputStream()) }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

abstract class PlayUploadTask : DefaultTask() {
    @get:InputDirectory abstract val bundles: DirectoryProperty
    @get:Input abstract val artwork: Property<String>
    @get:Input abstract val mobileCode: Property<Int>
    @get:Input abstract val version: Property<String>

    @TaskAction
    fun upload() {
        val channel = Weekly.channel(artwork.get())
        val run = attempt(version.get())
        val notes = when (channel) {
            Channel.PRODUCTION -> env("PLAY_NOTES").trim()
            Channel.STARFIELD -> Nightly.notes(System.getenv("PLAY_NOTES").orEmpty(), env("PLAY_BASE"), run.sha)
            Channel.CHARCOAL -> env("PLAY_NOTES").trim()
        }
        require(notes.length in 1..500)
        val certificate = requireNotNull(System.getenv("PLAY_UPLOAD_CERT_SHA256"))
        val files = bundles.get().asFile.listFiles().orEmpty().filter { it.extension == "aab" }
        val codes = PlayCodes(mobileCode.get())
        require(files.size == 2)
        fun hash(app: String, code: Int): String {
            val file = files.single { it.name == "$app-production-release.aab" }
            requireBundleVersion(file, code, version.get())
            return signedBundleHash(file, certificate)
        }
        val candidate = Candidate(
            run.sha, version.get(), codes, hash("mobile", codes.mobile), hash("tv", codes.tv), certificate, channel,
        )
        val ci = PlayCI(env("CI_TOKEN"))
        val store = DistributionStore(GitHubPlayLedger(env("GH_TOKEN")))
        val state = store.current()
        if (channel == Channel.PRODUCTION) check(Weekly.base(state) == env("PLAY_BASE"))
        if (channel == Channel.STARFIELD) {
            check(Nightly.configured(run.sha) && state.baseline == env("PLAY_BASE") && state.candidate == null)
            if (!System.getenv("PLAY_NIGHTLY_FIRST_SHA").isNullOrEmpty()) check(state.firstAttempt == run.sha)
        }
        val pending = checkNotNull(state.pending)
        check(pending.attempt == run && pending.codes == codes && pending.channel == channel && pending.progress == Progress.RESERVED)
        PlayDelivery(publisher(), store).upload(
            run, candidate, files.single { it.name.startsWith("mobile-") }, files.single { it.name.startsWith("tv-") }, notes,
        ) { check(ci.green(run.sha)) { "Main moved or push CI is no longer green" } }
        candidate.report(notes = notes)
    }
}
