import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RobolectricOfflineTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun quickChecksLeaveOutEveryClassInAFileWithARunner() {
        val plain = folder.newFile("PlainTest.kt").apply { writeText("class PlainTest { @Test fun works() = Unit }") }
        val screens = folder.newFile("Screens.kt").apply {
            writeText("@RunWith(AndroidJUnit4::class)\nclass ListTest\n\n@RunWith(AndroidJUnit4::class)\nclass GridTest")
        }
        assertEquals(
            listOf("**/ListTest.class", "**/ListTest\$*.class", "**/GridTest.class", "**/GridTest\$*.class"),
            robolectricTestClasses(listOf(plain, screens)),
        )
    }
}
