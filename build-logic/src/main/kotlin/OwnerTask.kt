import org.gradle.api.DefaultTask
import org.gradle.api.tasks.TaskAction

abstract class PlayRecoveryTask : DefaultTask() {
    @TaskAction
    fun recover() {
        val operation = env("PLAY_RECOVERY")
        val ledger = GitHubPlayLedger(env("GH_TOKEN"))
        val store = DistributionStore(ledger)
        val current = ledger.read()
        val state = Distribution.decode(current.value)
        if (operation == "inspect") {
            logger.lifecycle("Revision ${current.revision}: ${state.encode()}")
            return
        }
        check(current.revision == env("EXPECTED_REVISION")) { "Inspect the latest ledger before recovery" }
        check(env("OWNER_CONFIRMED").toBooleanStrict()) { "Verify Play state before recovery" }
        val next = when (operation) {
            "confirm-delivery" -> {
                check(state.pending?.progress == Progress.COMMITTING)
                val pair = checkNotNull(state.pending?.receipt)
                PlayDelivery(publisher(), store).confirm(pair)
                pair.report()
                return
            }
            "cancel-candidate" -> state.endCandidate(env("EXPECTED_TV_CODE").toInt())
            "confirm-release" -> {
                val candidate = checkNotNull(state.candidate)
                Weekly.checkPromotion(state, candidate.version)
                val released = state.endCandidate(env("EXPECTED_TV_CODE").toInt())
                val edits = publisher().edits()
                val id = requireNotNull(edits.insert(PLAY_PACKAGE, null).execute().id)
                val track = edits.tracks().get(PLAY_PACKAGE, id, "production").execute()
                check(track.track == "production")
                val codes = listOf(candidate.codes.mobile.toLong(), candidate.codes.tv.toLong())
                check(track.releases.single().let { it.status == "completed" && it.versionCodes.sorted() == codes })
                edits.delete(PLAY_PACKAGE, id).execute()
                released.copy(production = candidate.copy(channel = Channel.PRODUCTION))
            }
            "abandon-upload" -> state.abandon(env("EXPECTED_TV_CODE").toInt())
            "finish-inspection" -> state.release(env("EXPECTED_RUN"))
            else -> error("Unknown recovery operation")
        }
        ledger.replace(current, next.encode())
        if (operation == "confirm-release") checkNotNull(state.candidate).report(live = true)
    }
}
