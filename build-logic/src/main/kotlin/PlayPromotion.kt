import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.androidpublisher.AndroidPublisher
import com.google.api.services.androidpublisher.model.Bundle
import com.google.api.services.androidpublisher.model.Track
import com.google.api.services.androidpublisher.model.TrackRelease
import com.google.auth.http.HttpCredentialsAdapter
import com.google.auth.oauth2.ServiceAccountCredentials
import org.gradle.api.DefaultTask
import org.gradle.api.tasks.TaskAction

internal fun publisher(): AndroidPublisher {
    val credentials = ServiceAccountCredentials.fromStream(requireNotNull(System.getenv("ANDROID_PUBLISHER_CREDENTIALS")).byteInputStream())
        .createScoped("https://www.googleapis.com/auth/androidpublisher")
    return publisherBuilder(HttpCredentialsAdapter(credentials)).build()
}

internal fun publisherBuilder(auth: HttpRequestInitializer): AndroidPublisher.Builder =
    AndroidPublisher.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance()) { request ->
        auth.initialize(request)
        request.readTimeout = 120_000
    }.setApplicationName("putio-android")

internal val Candidate.trackName get() = if (channel == Channel.PRODUCTION) "production" else "internal"

internal fun Candidate.verifyTrack(track: Track, bundles: List<Bundle>): TrackRelease {
    check(track.track == trackName)
    val release = track.releases.orEmpty().single()
    check(release.status == "completed" && release.versionCodes.orEmpty().sorted() ==
        listOf(codes.mobile.toLong(), codes.tv.toLong())) { "$trackName must contain exactly the expected pair" }
    for ((code, expected) in listOf(codes.mobile to mobileHash, codes.tv to tvHash)) {
        check(bundles.single { it.versionCode == code }.sha256 == expected) { "Unknown bundle hash for $code" }
    }
    return release
}

internal fun Candidate.verifyTag(tag: String, target: String, versionName: String, fingerprint: String, active: Candidate?) {
    check(tag == this.tag && sha == target && version == versionName && certificate == fingerprint) {
        "Candidate tag, commit, version or upload certificate changed"
    }
    check(active == this && channel == Channel.CHARCOAL) { "Stale or unresolved Play upload" }
}

internal class PlayPromotion(private val api: AndroidPublisher) {
    fun apply(candidate: Candidate?, percent: Int?, revalidate: () -> Unit) {
        if (percent == null) require(candidate == null) else require(percent in 1..100)
        revalidate()
        val edits = api.edits()
        val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id?.takeIf(String::isNotBlank))
        val production = edits.tracks().get(PLAY_PACKAGE, id, "production").execute()
        check(production.track == "production")
        check(production.releases.orEmpty().all { it.status in setOf("completed", "inProgress", "halted") }) {
            "Inspect the production release before changing this track"
        }
        val staged = production.releases.orEmpty().filter { it.status in setOf("inProgress", "halted") }
        val target = if (candidate == null) {
            staged.single().also {
                check(it.status == "inProgress" || percent != null)
                if (percent != null) require(percent / 100.0 >= requireNotNull(it.userFraction))
            }
        } else {
            check(staged.isEmpty()) { "Finish the current production rollout first" }
            val internal = edits.tracks().get(PLAY_PACKAGE, id, "internal").execute()
            val bundles = edits.bundles().list(PLAY_PACKAGE, id).execute().bundles.orEmpty()
            candidate.verifyTrack(internal, bundles).also { production.releases = listOf(it) }
        }
        when (percent) {
            null -> target.status = "halted"
            100 -> production.releases = listOf(target.setStatus("completed").setUserFraction(null))
            else -> target.setStatus("inProgress").setUserFraction(percent / 100.0)
        }
        edits.tracks().update(PLAY_PACKAGE, id, "production", production).execute()
        revalidate()
        edits.commit(PLAY_PACKAGE, id).execute()
    }
}

abstract class PlayPromotionTask : DefaultTask() {
    @TaskAction
    fun promote() {
        fun env(name: String) = requireNotNull(System.getenv(name)) { "Missing $name" }
        val candidate = when (env("FROM_TRACK")) {
            "internal" -> Candidate.parse(env("CANDIDATE_RECEIPT"))
            "production" -> null
            else -> error("Unsupported track")
        }
        val percent = if (env("HALT").toBooleanStrict()) null else env("ROLLOUT_PERCENT").toInt()
        val store = DistributionStore(GitHubPlayLedger(env("GH_TOKEN")))
        val run = runId()
        fun validate(state: Distribution) {
            if (candidate != null) Weekly.checkPromotion(state, candidate.version)
            candidate?.verifyTag(env("CANDIDATE_TAG"), env("CANDIDATE_SHA"), env("VERSION"), env("PLAY_UPLOAD_CERT_SHA256"), state.candidate)
        }
        store.change { state -> validate(state); state.acquire(run) }
        PlayPromotion(publisher()).apply(candidate, percent) {
            val current = store.current()
            check(current.writer == run)
            validate(current)
        }
        store.change { it.release(run) }
    }
}
