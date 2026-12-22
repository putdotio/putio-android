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
                val production = candidate.copy(channel = Channel.PRODUCTION)
                publisher().edits().published(production)
                released.copy(production = production)
            }
            "abandon-upload" -> state.abandon(env("EXPECTED_TV_CODE").toInt())
            "finish-inspection" -> state.release(env("EXPECTED_RUN"))
            else -> error("Unknown recovery operation")
        }
        ledger.replace(current, next.encode())
        if (operation == "confirm-release") checkNotNull(state.candidate).report(live = true)
    }
}
