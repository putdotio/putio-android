import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyTest {
    private val base = "a".repeat(40)
    private val head = "b".repeat(40)
    private val state = Distribution(4000000, base)

    @Test fun aFirstTickPinsOneUnshippedMainCommitAndCannotBeRetriedAfterAbandonment() {
        val run = PlayAttempt("1-1", head, "3.0.0")
        for (event in listOf("schedule", "workflow_dispatch")) {
            for (daily in listOf("", "false")) {
                assertFalse(Nightly.armed(head, daily, "", event))
                assertTrue(Nightly.armed(head, daily, head, event))
                assertFalse(Nightly.armed(head, daily, head.take(7), event))
            }
            assertFalse(Nightly.armed(head, "true", head, event))
        }
        assertFalse(Nightly.armed(head, "false", head, "push"))
        assertFalse(Nightly.armed(head, "true", "", "workflow_dispatch"))
        assertTrue(Nightly.armed(head, "true", "", "schedule"))
        assertThrows(IllegalStateException::class.java) { Nightly.reserve(state, run, base, base) }
        assertThrows(IllegalStateException::class.java) { Nightly.reserve(state.copy(baseline = head), run, head, head) }
        val reserved = Nightly.reserve(state, run, base, head)
        val abandoned = Distribution.decode(reserved.encode()).abandon(4000002)
        assertEquals(base, abandoned.baseline)
        assertFalse(Nightly.eligible(abandoned, head) { error("Already attempted") })
        for (pin in listOf("", head)) {
            assertThrows(IllegalStateException::class.java) { Nightly.reserve(abandoned, run, base, pin) }
        }
        val newer = "c".repeat(40)
        assertTrue(Nightly.eligible(abandoned, newer) { listOf("settings.gradle.kts") })
        assertFalse(Nightly.armed(newer, "false", head, "schedule"))
    }

    @Test fun comparesTheConfirmedRangeAndIncludesUnknownChanges() {
        val skipped = listOf(
            "docs/architecture.md", "DESIGN.md", "README.md", ".github/workflows/ci.yml",
            "scripts/test-emulator.sh", ".github/zizmor.yml", "mobile/src/testDebug/kotlin/Example.kt",
            "mobile/src/test/java/Example.kt", "tv/src/androidTest/kotlin/Test.kt", "core/design/src/testFixtures/Fake.kt",
        )
        assertFalse(Nightly.eligible(state, head) { skipped })
        for (path in listOf(
            "core/design/src/main/res/drawable/moonrise_mark.xml", "build-logic/src/main/kotlin/Plugin.kt",
            "tv/src/main/res/values-tr/strings.xml", "gradle/libs.versions.toml", "settings.gradle.kts",
            "design/assets.lock.json", "gradle.properties", "new\npath", "mobile/build.gradle.kts",
        )) {
            assertTrue(path, Nightly.eligible(state, head) { assertEquals(base, it); skipped + path })
        }
        assertThrows(IllegalStateException::class.java) { Nightly.eligible(state, head) { error("Unresolved base") } }
    }

    @Test fun retriesAndPendingOwnersSkipBeforeReadingTheDiff() {
        val owner = PlayAttempt("1-1", head, "3.0.0")
        assertFalse(Nightly.eligible(state, base) { error("Already shipped") })
        assertFalse(Nightly.eligible(state.acquire("2-1"), head) { error("Release in progress") })
        for (kind in Channel.entries) {
            assertFalse(Nightly.eligible(state.reserve(kind, owner), head) { error("Unresolved delivery") })
        }
    }

    @Test fun notesStayBoundedAndAvoidIdentifiers() {
        val valid = "• Faster playback\n• Fixed TV search"
        assertEquals(valid, Nightly.notes(valid, base, head))
        val fallback = "Updates since aaaaaaa through bbbbbbb."
        for (text in listOf("", "hello\u0000", "@user", "https://example.org", "api-key", "x".repeat(64), "a ".repeat(251))) {
            assertEquals(fallback, Nightly.notes(text, base, head))
        }
    }
}
