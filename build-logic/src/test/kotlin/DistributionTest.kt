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

    @Test fun onlyAnUnresolvedCommitBlocksOtherWriters() {
        for (kind in Channel.entries) {
            val pair = this.pair.copy(channel = kind)
            val reserved = start.reserve(kind, run)
            val committing = reserved.committing(run, pair)
            for (snapshot in listOf(reserved, committing)) {
                assertEquals(snapshot, Distribution.decode(snapshot.encode()))
                assertEquals(start.baseline, snapshot.baseline)
                assertThrows(IllegalStateException::class.java) { snapshot.committing(rival, pair) }
            }
            assertThrows(IllegalStateException::class.java) { reserved.distributed(pair) }
            assertThrows(IllegalStateException::class.java) { committing.committing(run, pair) }
            assertFalse(committing.nightlyAllowed)
            for (next in Channel.entries) {
                assertThrows(IllegalStateException::class.java) { committing.reserve(next, rival) }
                val replacement = reserved.reserve(next, rival)
                assertEquals(PlayCodes(pair.codes.tv + 1), replacement.pending?.codes)
                assertThrows(IllegalStateException::class.java) { replacement.committing(run, pair) }
            }
            assertThrows(IllegalStateException::class.java) { committing.acquire(rival.run) }
            assertThrows(IllegalStateException::class.java) { committing.endCandidate(pair.codes.tv) }
            assertEquals(null, reserved.acquire(rival.run).pending)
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
        }
    }

    @Test fun missingBaselineAndUnknownStateFailClosed() {
        for (bad in listOf("", "verified-through 4000000", "{}", start.encode().replace(start.baseline, "0".repeat(40)))) {
            assertThrows(RuntimeException::class.java) { Distribution.decode(bad) }
        }
    }

    @Test fun delayedWritesCannotUndoAReplacementOrCancelTheNextCandidate() {
        val active = start.reserve(Channel.CHARCOAL, run).committing(run, pair).distributed(pair)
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
