import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DistributionTest {
    private val start = Distribution(4000000, "0".repeat(39) + "1")
    private val run = PlayAttempt("1-1", "a".repeat(40), "3.0.0")
    private val rival = run.copy(run = "2-1", sha = "b".repeat(40))
    private val pair = Candidate(run.sha, run.version, PlayCodes(4000001), "c".repeat(64), "d".repeat(64), "e".repeat(64))

    @Test fun crashAtEveryBoundaryKeepsTheOldBaselineAndBlocksCompetingWriters() {
        for (kind in Channel.entries) {
            val pair = this.pair.copy(channel = kind)
            val reserved = start.reserve(kind, run)
            val ready = reserved.claim(run, pair, "first")
            val mobile = ready.advance(run, Progress.READY)
            val tv = mobile.advance(run, Progress.MOBILE)
            val committing = tv.advance(run, Progress.TV)
            for (snapshot in listOf(reserved, ready, mobile, tv, committing)) {
                val restored = Distribution.decode(snapshot.encode())
                assertEquals(snapshot, restored)
                assertEquals(start.baseline, restored.baseline)
                assertFalse(restored.nightlyAllowed)
                Channel.entries.forEach {
                    assertThrows(IllegalStateException::class.java) { restored.reserve(it, rival) }
                }
                assertThrows(IllegalStateException::class.java) { restored.acquire(rival.run) }
                assertThrows(IllegalStateException::class.java) { restored.endCandidate(pair.codes.tv) }
                assertThrows(IllegalStateException::class.java) { restored.advance(rival, Progress.READY) }
                if (snapshot != committing) assertThrows(IllegalStateException::class.java) { restored.distributed(pair) }
            }
            val delivered = committing.distributed(pair)
            assertEquals(if (kind == Channel.PRODUCTION) start.baseline else pair.sha, delivered.baseline)
            assertEquals(pair.takeIf { kind == Channel.PRODUCTION }, delivered.production)
            assertEquals(kind != Channel.CHARCOAL, delivered.nightlyAllowed)
            if (kind == Channel.CHARCOAL) {
                val replacement = delivered.reserve(Channel.CHARCOAL, rival)
                assertEquals(pair, replacement.candidate)
                assertThrows(IllegalStateException::class.java) { replacement.abandon(pair.codes.tv) }
                val abandoned = replacement.abandon(pair.codes.tv + 2)
                assertEquals(pair, abandoned.candidate)
                assertEquals(pair.codes.tv + 2, abandoned.highest)
                assertFalse(abandoned.nightlyAllowed)
                assertFalse(replacement.nightlyAllowed)
                assertThrows(IllegalStateException::class.java) { delivered.reserve(Channel.STARFIELD, rival) }
                assertThrows(IllegalStateException::class.java) { delivered.endCandidate(pair.codes.tv + 2) }
                val submitted = delivered.acquire(rival.run).release(rival.run)
                assertFalse(submitted.nightlyAllowed)
                assertTrue(submitted.endCandidate(pair.codes.tv).nightlyAllowed)
            }
        }
    }

    @Test fun conflictingWritesCannotSupersedeAnAcceptedIntent() {
        val writers = listOf<(Distribution) -> Distribution>(
            { it.reserve(Channel.PRODUCTION, run) },
            { it.reserve(Channel.STARFIELD, run) },
            { it.reserve(Channel.CHARCOAL, rival) },
            { it.acquire("promotion") },
        )
        for (first in writers) for (second in writers) {
            var state = start
            val ledger = object : PlayLedger {
                override fun read() = PlayLedger.Entry(state.encode(), state.encode())
                override fun replace(previous: PlayLedger.Entry, value: String) {
                    check(previous == read())
                    state = Distribution.decode(value)
                }
            }
            val store = DistributionStore(ledger)
            assertThrows(IllegalStateException::class.java) {
                store.change { observed ->
                    store.change(first)
                    second(observed)
                }
            }
            assertEquals(first(start), store.current())
            assertThrows(IllegalStateException::class.java) { store.change(second) }
        }
    }

    @Test fun missingBaselineAndUnknownStateFailClosed() {
        for (bad in listOf("", "verified-through 4000000", "{}", start.encode().replace(start.baseline, "0".repeat(40)))) {
            assertThrows(RuntimeException::class.java) { Distribution.decode(bad) }
        }
    }

    @Test fun delayedWritesCannotUndoAReplacementOrCancelTheNextCandidate() {
        val active = start.reserve(Channel.CHARCOAL, run).claim(run, pair, "edit")
            .advance(run, Progress.READY).advance(run, Progress.MOBILE).advance(run, Progress.TV).distributed(pair)
        val actions = listOf<(Distribution) -> Distribution>(
            { it.endCandidate(pair.codes.tv) },
            { it.reserve(Channel.CHARCOAL, rival) },
            { it.reserve(Channel.STARFIELD, run) },
            { it.acquire(rival.run) },
        )
        data class Write(val before: Distribution, val after: Distribution)
        data class Race(val state: Distribution, val unread: Set<Int>, val writes: List<Write>)
        val visited = mutableSetOf<Race>()
        val outcomes = mutableSetOf<Distribution>()
        fun explore(race: Race) {
            if (!visited.add(race)) return
            val state = race.state
            if (race.unread.isEmpty() && race.writes.isEmpty()) outcomes.add(state)
            for (index in race.unread) {
                val change = try {
                    listOf(Write(state, actions[index](state)))
                } catch (_: IllegalStateException) {
                    emptyList()
                }
                explore(race.copy(unread = race.unread - index, writes = race.writes + change))
            }
            for (write in race.writes) {
                var current = state
                val ledger = object : PlayLedger {
                    override fun read() = PlayLedger.Entry(current.encode(), current.encode())
                    override fun replace(previous: PlayLedger.Entry, value: String) {
                        if (previous == read()) current = Distribution.decode(value)
                    }
                }
                ledger.replace(PlayLedger.Entry(write.before.encode(), write.before.encode()), write.after.encode())
                if (!state.idle) assertEquals(state, current)
                if (state.candidate == null) assertEquals(null, current.candidate)
                assertTrue(current.highest >= state.highest)
                assertEquals(active.baseline, current.baseline)
                explore(race.copy(state = current, writes = race.writes - write))
            }
        }
        explore(Race(active, actions.indices.toSet(), emptyList()))
        assertTrue(outcomes.any { it.pending?.channel == Channel.STARFIELD })
        assertTrue(outcomes.any { it.pending?.channel == Channel.CHARCOAL && it.candidate == pair })
        assertTrue(outcomes.any { it.writer == rival.run })
        assertTrue(outcomes.any { it.nightlyAllowed })
    }
}
