import com.google.api.client.http.FileContent
import com.google.api.services.androidpublisher.AndroidPublisher
import com.google.api.services.androidpublisher.model.LocalizedText
import com.google.api.services.androidpublisher.model.Track
import com.google.api.services.androidpublisher.model.TrackRelease
import java.io.File
import java.io.IOException
import java.time.Duration

private const val READ_ATTEMPTS = 3

internal fun AndroidPublisher.Edits.discard(id: String) {
    try {
        delete(PLAY_PACKAGE, id).execute()
    } catch (error: IOException) {
        System.err.println("Play kept uncommitted edit $id: ${error.message}")
    }
}

internal fun Track.requireCompletedBefore(pair: Candidate) {
    check(track == "production" && releases.orEmpty().all { release ->
        release.status == "completed" && release.versionCodes.orEmpty().all { it < pair.codes.mobile }
    }) { "Inspect the existing production release before submitting another" }
}

internal class PlayDelivery(
    private val api: AndroidPublisher,
    private val store: DistributionStore,
    private val readRetryDelay: Duration = Duration.ofSeconds(10),
    private val tag: (Candidate) -> Unit = ::tagCandidate,
) {
    fun upload(run: PlayAttempt, pair: Candidate, mobile: File, tv: File, notes: String) {
        val edits = api.edits()
        val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id)
        if (pair.channel == Channel.PRODUCTION) {
            edits.tracks().get(PLAY_PACKAGE, id, pair.trackName).execute().requireCompletedBefore(pair)
        }
        fun send(file: File, code: Int, hash: String) {
            val request = edits.bundles().upload(PLAY_PACKAGE, id, FileContent("application/octet-stream", file))
            request.mediaHttpUploader.isDirectUploadEnabled = true
            val bundle = request.execute()
            check(bundle.versionCode == code && bundle.sha256 == hash) { "Play returned an unexpected bundle" }
        }
        send(mobile, pair.codes.mobile, pair.mobileHash)
        send(tv, pair.codes.tv, pair.tvHash)
        val release = TrackRelease().setStatus("completed")
            .setVersionCodes(listOf(pair.codes.mobile.toLong(), pair.codes.tv.toLong()))
            .setReleaseNotes(listOf(LocalizedText().setLanguage("en-US").setText(notes)))
        val track = Track().setTrack(pair.trackName).setReleases(listOf(release))
        edits.tracks().update(PLAY_PACKAGE, id, pair.trackName, track).execute()
        store.change { it.committing(run, pair) }
        try {
            edits.commit(PLAY_PACKAGE, id).execute()
        } catch (error: IOException) {
            System.err.println("Play did not acknowledge the commit; checking the track: ${error.message}")
        }
        confirm(pair)
    }

    fun confirm(pair: Candidate) {
        check(store.current().pending?.receipt == pair)
        verifyPublished(pair)
        if (pair.channel == Channel.CHARCOAL) tag(pair)
        store.change { it.distributed(pair) }
    }

    private fun verifyPublished(pair: Candidate) {
        repeat(READ_ATTEMPTS) { attempt ->
            try {
                val edits = api.edits()
                val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id)
                val track = edits.tracks().get(PLAY_PACKAGE, id, pair.trackName).execute()
                pair.verifyTrack(track, edits.bundles().list(PLAY_PACKAGE, id).execute().bundles.orEmpty())
                edits.discard(id)
                return
            } catch (error: IOException) {
                if (attempt == READ_ATTEMPTS - 1) throw error
                Thread.sleep(readRetryDelay.toMillis())
            }
        }
    }
}
