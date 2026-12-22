import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WeeklyTest {
    private val head = "1".repeat(40)
    private val previous = Candidate(
        "2".repeat(40), "3.7.9", PlayCodes(3070004), "a".repeat(64), "b".repeat(64), "c".repeat(64), Channel.PRODUCTION,
    )
    private val state = Distribution(previous.codes.tv, head, production = previous)

    @Test fun manualPromotionCannotResetTheNextWeeklyVersion() {
        assertThrows(IllegalStateException::class.java) { Weekly.checkPromotion(state, "3.7.0") }
        Weekly.checkPromotion(state, "3.7.9")
        Weekly.checkPromotion(state, "3.7.10")
        Weekly.checkPromotion(state, "3.8.0")
    }

    @Test fun blockedWeeksHaveAnActionableReasonButIdleWeeksStayQuiet() {
        assertNull(Weekly.blocked(state))
        checkNotNull(Weekly.blocked(state.acquire("writer")))
        val run = PlayAttempt("1-1", head, "3.7.10")
        val reserved = state.reserve(Channel.PRODUCTION, run)
        assertNull(Weekly.blocked(reserved))
        val pair = previous.copy(sha = head, version = run.version, codes = PlayCodes(state.highest + 1))
        checkNotNull(Weekly.blocked(reserved.committing(run, pair)))
        checkNotNull(Weekly.blocked(state.copy(candidate = previous.copy(sha = head, channel = Channel.CHARCOAL))))
    }

    @Test fun firstWeekUsesTheExistingRelease() {
        val first = state.copy(production = null)
        assertEquals("3.7.1", Weekly.plan(first, head, "3.7.0") {
            assertEquals("c8a22ca8cc8b470f8b0be6483d2153b2e9eea050", it)
            listOf("tv/src/main/App.kt")
        })
    }

    @Test fun productionUsesItsOwnRangeEvenWhenInternalAlreadyShippedHead() {
        val restored = Distribution.decode(state.encode())
        assertEquals("3.7.10", Weekly.plan(restored, head, "3.7.0") {
            assertEquals(previous.sha, it)
            listOf("mobile/src/main/Player.kt")
        })
        assertEquals("3.8.0", Weekly.plan(state, head, "3.8.0") { listOf("gradle.properties") })
        assertNull(Weekly.plan(state, head, "3.7.0") { listOf("README.md", ".github/workflows/ci.yml") })
        assertNull(Weekly.plan(state, previous.sha, "3.7.0") { error("Already submitted") })
        assertNull(Weekly.plan(state.acquire("owner"), head, "3.7.0") { error("Busy") })
        assertThrows(IllegalStateException::class.java) {
            Weekly.plan(state.copy(production = previous.copy(version = "3.7.999")), head, "3.7.0") { listOf("app") }
        }
    }

    @Test fun anInternalUploadCannotAdvanceTheProductionCheckpoint() {
        val run = PlayAttempt("2-1", "3".repeat(40), "3.7.0")
        val pair = previous.copy(sha = run.sha, version = run.version, codes = PlayCodes(state.highest + 1), channel = Channel.STARFIELD)
        val next = state.reserve(pair.channel, run).committing(run, pair).distributed(pair)
        assertEquals(previous, next.production)
        assertEquals(run.sha, next.baseline)
    }
}
