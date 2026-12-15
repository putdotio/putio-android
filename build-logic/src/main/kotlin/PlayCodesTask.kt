import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

abstract class PlayCodesTask : DefaultTask() {
    enum class Operation { RESERVE, CLAIM, CONFIRM }

    @get:Input
    abstract val operation: Property<Operation>

    @get:Input
    abstract val version: Property<String>

    @get:Input
    @get:Optional
    abstract val mobileCode: Property<Int>

    @TaskAction
    fun update() {
        fun env(key: String) = requireNotNull(System.getenv(key)?.takeIf(String::isNotBlank)) { "Missing $key" }
        val attempt = PlayAttempt("${env("GITHUB_RUN_ID")}-${env("GITHUB_RUN_ATTEMPT")}", env("GITHUB_SHA"), version.get())
        val allocator = PlayAllocator(GitHubPlayLedger(env("GH_TOKEN")), attempt)
        when (operation.get()) {
            Operation.RESERVE -> {
                val environment = File(env("GITHUB_ENV"))
                val codes = allocator.reserve()
                environment.appendText("PLAY_MOBILE_CODE=${codes.mobile}\n")
            }
            Operation.CLAIM -> allocator.claim(PlayCodes(mobileCode.get()))
            Operation.CONFIRM -> allocator.confirm(PlayCodes(mobileCode.get()))
        }
    }
}
