import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

internal fun env(key: String) = requireNotNull(System.getenv(key)?.takeIf(String::isNotBlank)) { "Missing $key" }
internal fun runId() = "${env("GITHUB_RUN_ID")}-${env("GITHUB_RUN_ATTEMPT")}"
internal fun attempt(version: String) = PlayAttempt(runId(), env("GITHUB_SHA"), version)

abstract class PlayCodesTask : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val channel: Property<String>

    @TaskAction
    fun reserve() {
        val store = DistributionStore(GitHubPlayLedger(env("GH_TOKEN")))
        val run = attempt(version.get())
        val target = Channel.parse(channel.get())
        if (target == Channel.CHARCOAL) {
            require(System.getenv("PLAY_BASE").isNullOrEmpty()) { "A manual candidate cannot have a scheduled base" }
            env("TAG_TOKEN")
        }
        val ci = PlayCI(env("CI_TOKEN"))
        check(ci.green(run.sha)) { "Full checks have not passed on ${run.sha}" }
        if (target == Channel.CHARCOAL) check(ci.isHead(run.sha)) { "Main moved; dispatch the candidate again" }
        val state = store.change {
            when (target) {
                Channel.PRODUCTION -> {
                    check(Weekly.base(it) == env("PLAY_BASE") && run.sha != Weekly.base(it))
                    it.reserve(target, run)
                }
                Channel.CHARCOAL -> {
                    Weekly.checkPromotion(it, run.version)
                    it.reserve(target, run)
                }
                Channel.STARFIELD -> {
                    Nightly.reserve(it, run, env("PLAY_BASE"))
                }
            }
        }
        File(env("GITHUB_ENV")).appendText("PLAY_MOBILE_CODE=${checkNotNull(state.pending).codes.mobile}\n")
    }
}
