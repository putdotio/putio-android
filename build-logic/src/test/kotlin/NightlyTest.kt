import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyTest {
    private val base = "a".repeat(40)
    private val head = "b".repeat(40)
    private val state = Distribution(4000000, base)

    @Test fun reservesOnlyFromTheConfirmedBaselineAndRetriesAnUnsentCommitWithNewCodes() {
        val run = PlayAttempt("1-1", head, "3.0.0")
        assertThrows(IllegalStateException::class.java) { Nightly.reserve(state, run, head) }
        assertThrows(IllegalStateException::class.java) { Nightly.reserve(state.copy(baseline = head), run, head) }
        val failed = Nightly.reserve(state, run, base)
        assertEquals(Channel.STARFIELD, failed.pending?.channel)
        assertTrue(Nightly.eligible(failed, head) { listOf("settings.gradle.kts") })
        val retry = Nightly.reserve(failed, run.copy(run = "2-1"), base)
        assertEquals(PlayCodes(state.highest + 3), retry.pending?.codes)
    }

    @Test fun comparesTheConfirmedRangeAndIncludesUnknownChanges() {
        val skipped = listOf(
            "docs/architecture.md", "DESIGN.md", "README.md", ".github/workflows/ci.yml",
            "scripts/test-emulator.sh", ".github/zizmor.yml", "mobile/src/testDebug/kotlin/Example.kt",
            "mobile/src/test/java/Example.kt", "tv/src/androidTest/kotlin/Test.kt", "core/design/src/testFixtures/Fake.kt",
            "package.json", "pnpm-lock.yaml",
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
            val reserved = state.reserve(kind, owner)
            val pair = Candidate(
                head, owner.version, checkNotNull(reserved.pending).codes, "c".repeat(64), "d".repeat(64), "e".repeat(64), kind,
            )
            assertFalse(Nightly.eligible(reserved.committing(owner, pair), head) { error("Unresolved delivery") })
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
