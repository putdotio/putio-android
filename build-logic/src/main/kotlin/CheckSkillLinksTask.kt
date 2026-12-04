import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

@UntrackedTask(because = "It reads symbolic links Gradle does not snapshot, and it is cheap")
abstract class CheckSkillLinksTask : DefaultTask() {
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @TaskAction
    fun check() {
        SkillLinks.checkLinks(repositoryRoot.get().asFile)
    }
}
