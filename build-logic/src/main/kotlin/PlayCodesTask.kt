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
    @get:Input abstract val artwork: Property<String>

    @TaskAction
    fun reserve() {
        val store = DistributionStore(GitHubPlayLedger(env("GH_TOKEN")))
        val run = attempt(version.get())
        val channel = Weekly.channel(artwork.get())
        check(PlayCI(env("CI_TOKEN")).green(run.sha))
        val state = store.change {
            when (channel) {
                Channel.PRODUCTION -> {
                    check(Weekly.base(it) == env("PLAY_BASE") && run.sha != Weekly.base(it))
                    it.reserve(channel, run)
                }
                Channel.CHARCOAL -> {
                    Weekly.checkPromotion(it, run.version)
                    it.reserve(channel, run)
                }
                Channel.STARFIELD -> {
                    check(Nightly.configured(run.sha))
                    Nightly.reserve(it, run, env("PLAY_BASE"), System.getenv("PLAY_NIGHTLY_FIRST_SHA").orEmpty())
                }
            }
        }
        File(env("GITHUB_ENV")).appendText("PLAY_MOBILE_CODE=${checkNotNull(state.pending).codes.mobile}\n")
    }
}
