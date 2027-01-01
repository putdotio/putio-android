import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RobolectricOfflineTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun quickChecksLeaveOutOnlyClassesWithARunner() {
        val plain = folder.newFile("PlainTest.kt").apply { writeText("class PlainTest { @Test fun works() = Unit }") }
        val screen = folder.newFile("ScreenTest.kt").apply { writeText("@RunWith(AndroidJUnit4::class)\nclass ScreenTest") }
        assertEquals(listOf("**/ScreenTest.class", "**/ScreenTest\$*.class"), robolectricTestClasses(listOf(plain, screen)))
    }
}
