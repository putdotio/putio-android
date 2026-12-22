import com.google.api.client.http.FileContent
import com.google.api.services.androidpublisher.AndroidPublisher
import com.google.api.services.androidpublisher.model.LocalizedText
import com.google.api.services.androidpublisher.model.Track
import com.google.api.services.androidpublisher.model.TrackRelease
import java.io.File
import java.io.IOException

internal fun AndroidPublisher.Edits.discardReadback(id: String) {
    try {
        delete(PLAY_PACKAGE, id).execute()
    } catch (error: IOException) {
        System.err.println("Play kept read-only edit $id after verification: ${error.message}")
    }
}

internal class PlayDelivery(
    private val api: AndroidPublisher,
    private val store: DistributionStore,
    private val tag: (Candidate) -> Unit = ::tagCandidate,
) {
    fun upload(run: PlayAttempt, pair: Candidate, mobile: File, tv: File, notes: String, green: () -> Boolean) {
        val edits = api.edits()
        fun reject(reason: String): Nothing {
            val pending = checkNotNull(store.current().pending)
            check(pending.attempt == run && pending.channel == pair.channel && pending.codes == pair.codes)
            check(pending.progress != Progress.COMMITTING && (pending.receipt == null || pending.receipt == pair))
            pending.edit?.let { edits.delete(PLAY_PACKAGE, it).execute() }
            store.change {
                check(it.pending == pending)
                it.abandon(pair.codes.tv)
            }
            error(reason)
        }
        fun checkHead() {
            if (!green()) reject("Main moved or push CI is no longer green")
        }
        checkHead()
        val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id)
        store.change { it.claim(run, pair, id) }
        if (pair.channel == Channel.PRODUCTION) {
            val current = edits.tracks().get(PLAY_PACKAGE, id, pair.trackName).execute()
            val safe = current.track == pair.trackName && current.releases.orEmpty().all { release ->
                release.status == "completed" && release.versionCodes.orEmpty().all { it < pair.codes.mobile }
            }
            if (!safe) reject("Inspect the existing production release before submitting another")
        }
        fun send(file: File, code: Int, hash: String, step: Progress) {
            checkHead()
            val pending = checkNotNull(store.current().pending)
            check(pending.attempt == run && pending.edit == id && pending.progress == step && pending.receipt == pair)
            val request = edits.bundles().upload(PLAY_PACKAGE, id, FileContent("application/octet-stream", file))
            request.mediaHttpUploader.isDirectUploadEnabled = true
            val bundle = request.execute()
            check(bundle.versionCode == code && bundle.sha256 == hash) { "Play returned an unexpected bundle" }
            store.change { it.advance(run, step) }
        }
        send(mobile, pair.codes.mobile, pair.mobileHash, Progress.READY)
        send(tv, pair.codes.tv, pair.tvHash, Progress.MOBILE)
        val release = TrackRelease().setStatus("completed")
            .setVersionCodes(listOf(pair.codes.mobile.toLong(), pair.codes.tv.toLong()))
            .setReleaseNotes(listOf(LocalizedText().setLanguage("en-US").setText(notes)))
        val track = Track().setTrack(pair.trackName).setReleases(listOf(release))
        edits.tracks().update(PLAY_PACKAGE, id, pair.trackName, track).execute()
        checkHead()
        store.change { it.advance(run, Progress.TV) }
        edits.commit(PLAY_PACKAGE, id).execute()
        confirm(pair)
    }

    fun confirm(pair: Candidate) {
        val pending = checkNotNull(store.current().pending)
        check(pending.progress == Progress.COMMITTING && pending.receipt == pair)
        val edits = api.edits()
        val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id)
        val track = edits.tracks().get(PLAY_PACKAGE, id, pair.trackName).execute()
        pair.verifyTrack(track, edits.bundles().list(PLAY_PACKAGE, id).execute().bundles.orEmpty())
        edits.discardReadback(id)
        if (pair.channel == Channel.CHARCOAL) tag(pair)
        store.change { it.distributed(pair) }
    }
}
