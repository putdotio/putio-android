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
    val release = track.releases?.singleOrNull()
    check(release?.status == "completed" && release.versionCodes.orEmpty().sorted() ==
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
    fun apply(candidate: Candidate, beforeCommit: () -> Unit) {
        val edits = api.edits()
        val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id?.takeIf(String::isNotBlank))
        val production = edits.tracks().get(PLAY_PACKAGE, id, "production").execute()
        production.requireCompletedBefore(candidate)
        val internal = edits.tracks().get(PLAY_PACKAGE, id, "internal").execute()
        val release = candidate.verifyTrack(internal, edits.bundles().list(PLAY_PACKAGE, id).execute().bundles.orEmpty())
        production.releases = listOf(release)
        edits.tracks().update(PLAY_PACKAGE, id, "production", production).execute()
        beforeCommit()
        edits.commit(PLAY_PACKAGE, id).execute()
    }
}

abstract class PlayPromotionTask : DefaultTask() {
    @TaskAction
    fun promote() {
        val candidate = Candidate.parse(env("CANDIDATE_RECEIPT"))
        val store = DistributionStore(GitHubPlayLedger(env("GH_TOKEN")))
        val run = runId()
        PlayPromotion(publisher()).apply(candidate) {
            store.change { state ->
                Weekly.checkPromotion(state, candidate.version)
                candidate.verifyTag(
                    env("CANDIDATE_TAG"), env("CANDIDATE_SHA"), env("VERSION"), env("PLAY_UPLOAD_CERT_SHA256"), state.candidate,
                )
                state.acquire(run)
            }
        }
        store.change { it.release(run) }
    }
}
