package io.putdotio.android.playback

import io.putdotio.android.PutioFailure
import io.putdotio.android.files.PlayedThreshold
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPositionWriterTest {
    @Test
    fun serializesWritesAndKeepsOnlyTheLatestPendingPosition() = runTest {
        val calls = mutableListOf<Pair<Long, Double>>()
        val first = CompletableDeferred<Unit>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            calls += fileId to seconds
            if (calls.size == 1) first.await()
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, 15_000L)
        runCurrent()
        repeat(100) { writer.offer(lease, 16_000L + it * 1_000L) }
        runCurrent()
        assertEquals(listOf(1L to 15.0), calls)
        first.complete(Unit)
        runCurrent()
        assertEquals(listOf(1L to 15.0, 1L to 115.0), calls)
        writer.offer(lease, 115_000L)
        writer.offer(lease, 115_999L)
        writer.offer(lease, -1L)
        writer.offer("unknown", 25_000L)
        runCurrent()
        assertEquals(2, calls.size)
        writer.close()
    }

    @Test
    fun aSessionEndingPastTheThresholdWritesThePlayedMark() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L, { PlayedThreshold(80) }) { true }
        writer.offer(lease, PlaybackPositionReport(85_000L, durationMillis = 100_000L))
        runCurrent()
        writer.offer(lease, PlaybackPositionReport(85_000L, 100_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        writer.offer(lease, PlaybackPositionReport(79_000L, 100_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        assertEquals(listOf(85.0, 1.0, 79.0), calls)
        writer.close()
    }

    @Test
    fun aThresholdLoadedAfterTheLeaseDecidesTheSessionEnd() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        var threshold = PlayedThreshold.DEFAULT
        val lease = writer.register(1L, { threshold }) { true }
        threshold = PlayedThreshold(95)
        writer.offer(lease, PlaybackPositionReport(92_000L, 100_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        assertEquals(listOf(92.0), calls)
        writer.close()
    }

    @Test
    fun anEndedSessionIsPlayedWhateverTheThreshold() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L, { PlayedThreshold(0) }) { true }
        writer.offer(lease, PlaybackPositionReport(3_000L, null, PlaybackSessionEnd.Stopped))
        runCurrent()
        writer.offer(lease, PlaybackPositionReport(3_000L, null, PlaybackSessionEnd.Ended))
        runCurrent()
        assertEquals(listOf(0.0, 1.0), calls)
        writer.close()
    }

    @Test
    fun aRewatchKeepsThePlayedMarkUntilAMinuteIn() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L, playedAtOpen = true) { true }
        writer.offer(lease, 30_000L)
        writer.offer(lease, PlaybackPositionReport(40_000L, 600_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        assertTrue(calls.isEmpty())
        writer.offer(lease, 61_000L)
        runCurrent()
        writer.offer(lease, 20_000L)
        runCurrent()
        assertEquals(listOf(61.0, 20.0), calls)
        writer.close()
    }

    @Test
    fun aReplayAfterThePlayedMarkKeepsItUntilAMinuteIn() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, PlaybackPositionReport(600_000L, 600_000L, PlaybackSessionEnd.Ended))
        runCurrent()
        writer.offer(lease, 0L)
        runCurrent()
        writer.offer(lease, PlaybackPositionReport(30_000L, 600_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        assertEquals(listOf(1.0), calls)
        writer.offer(lease, 61_000L)
        runCurrent()
        assertEquals(listOf(1.0, 61.0), calls)
        writer.close()
    }

    @Test
    fun aReplayRetriesAPlayedMarkThatFailedToSave() = runTest {
        val failure = PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IllegalStateException("offline")))
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            if (calls.size == 1) PlaybackRepositoryResult.Failure(failure) else PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, PlaybackPositionReport(600_000L, 600_000L, PlaybackSessionEnd.Ended))
        runCurrent()
        writer.offer(lease, 0L)
        runCurrent()
        writer.offer(lease, PlaybackPositionReport(30_000L, 600_000L, PlaybackSessionEnd.Stopped))
        runCurrent()
        assertEquals(listOf(1.0, 1.0), calls)
        writer.close()
    }

    @Test
    fun aWatchedChangeDuringARewatchEndsIt() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L, playedAtOpen = true) { true }
        writer.offer(lease, 10_000L)
        runCurrent()
        writer.supersede(1L) { calls += 0.0 }
        writer.offer(lease, 20_000L)
        runCurrent()
        assertEquals(listOf(0.0, 20.0), calls)
        writer.close()
    }

    @Test
    fun aPositionAtTheStartIsWrittenOnceAsZero() = runTest {
        val calls = mutableListOf<Pair<Long, Double>>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            calls += fileId to seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, 42_000L)
        runCurrent()
        repeat(5) { writer.offer(lease, 0L) }
        runCurrent()
        writer.offer(lease, 0L)
        runCurrent()
        writer.offer(lease, 999L)
        runCurrent()
        writer.offer(lease, 30_000L)
        runCurrent()
        writer.offer(lease, 400L)
        runCurrent()
        assertEquals(listOf(1L to 42.0, 1L to 0.0, 1L to 30.0, 1L to 0.0), calls)
        writer.close()
    }

    @Test
    fun anExclusiveBlockHoldsRequestsWithoutSpendingTheirTimeout() = runTest {
        val calls = mutableListOf<Pair<Long, Double>>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            calls += fileId to seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        val release = CompletableDeferred<Unit>()
        backgroundScope.launch { writer.exclusive { release.await() } }
        runCurrent()

        writer.offer(lease, 15_000L)
        advanceTimeBy(20_000L)
        runCurrent()
        assertTrue(calls.isEmpty())

        release.complete(Unit)
        runCurrent()
        assertEquals(listOf(1L to 15.0), calls)
        assertNull(writer.failure.value)
        writer.close()
    }

    @Test
    fun aSupersedingWriteLandsAfterTheSentPositionAndDropsTheQueuedOne() = runTest {
        val sent = mutableListOf<Pair<Long, Double>>()
        val inFlight = CompletableDeferred<Unit>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            sent += fileId to seconds
            if (sent.size == 1) inFlight.await()
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        val other = writer.register(2L) { true }
        writer.offer(lease, 15_000L)
        runCurrent()
        writer.offer(lease, 42_000L)

        backgroundScope.launch { writer.supersede(1L) { sent += 1L to 3_000.0 } }
        runCurrent()
        assertEquals(listOf(1L to 15.0), sent)

        inFlight.complete(Unit)
        runCurrent()
        assertEquals(listOf(1L to 15.0, 1L to 3_000.0), sent)

        writer.offer(other, 9_000L)
        writer.offer(lease, 43_000L)
        runCurrent()
        assertEquals(listOf(1L to 15.0, 1L to 3_000.0, 2L to 9.0, 1L to 43.0), sent)
        writer.close()
    }

    @Test
    fun rechecksAuthorizationBeforeTheRequestAndDiscardsRevokedSnapshots() = runTest {
        var allowed = true
        var calls = 0
        var cancelled = false
        val writer = PlaybackPositionWriter(backgroundScope) { _, _ ->
            calls++
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val lease = writer.register(1L) { allowed }
        writer.offer(lease, 15_000L)
        allowed = false
        runCurrent()
        assertEquals(0, calls)
        writer.reconcile()
        allowed = true
        writer.offer(lease, 30_000L)
        runCurrent()
        writer.offer(lease, 45_000L)
        allowed = false
        writer.reconcile()
        runCurrent()
        assertTrue(cancelled)
        assertEquals(1, calls)
        allowed = true
        runCurrent()
        assertEquals(1, calls)
        writer.close()
    }

    @Test
    fun reopeningTheSameFileInvalidatesItsPreviousWriter() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            PlaybackRepositoryResult.Success(Unit)
        }
        val old = writer.register(1L) { true }
        writer.offer(old, 90_000L)
        val current = writer.register(1L) { true }
        writer.offer(current, 12_000L)
        writer.offer(old, 91_000L)
        runCurrent()
        assertEquals(listOf(12.0), calls)
        writer.close()
    }

    @Test
    fun aFailedPositionIsSentAgainWhenTheSameFlushRepeatsAfterTheFailure() = runTest {
        val cause = IllegalStateException("offline")
        val failure = PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(cause))
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            if (calls.size == 1) PlaybackRepositoryResult.Failure(failure) else PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        repeat(3) { writer.offer(lease, 15_000L) }
        runCurrent()
        assertEquals(listOf(15.0), calls)
        assertEquals(failure, writer.failure.value)

        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(listOf(15.0), calls)
        writer.offer(lease, 15_000L)
        runCurrent()
        assertEquals(listOf(15.0, 15.0), calls)
        assertNull(writer.failure.value)

        writer.offer(lease, 15_500L)
        runCurrent()
        assertEquals(2, calls.size)
        writer.close()
    }

    @Test
    fun anOlderFailedRequestDoesNotReopenTheSamePositionQueuedAfterIt() = runTest {
        val failure = PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IllegalStateException("offline")))
        val gates = List(2) { CompletableDeferred<Unit>() }
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            gates[calls.size - 1].await()
            if (calls.size == 1) PlaybackRepositoryResult.Failure(failure) else PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, 15_000L)
        runCurrent()
        writer.offer(lease, 30_000L)
        writer.offer(lease, 15_000L)
        gates[0].complete(Unit)
        runCurrent()
        assertEquals(listOf(15.0, 15.0), calls)

        writer.offer(lease, 15_000L)
        gates[1].complete(Unit)
        runCurrent()
        assertEquals(listOf(15.0, 15.0), calls)
        writer.close()
    }

    @Test
    fun hungRequestTimesOutAndReleasesTheLatestPosition() = runTest {
        val calls = mutableListOf<Double>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, seconds ->
            calls += seconds
            if (calls.size == 1) awaitCancellation()
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }
        writer.offer(lease, 15_000L)
        runCurrent()
        writer.offer(lease, 30_000L)
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(listOf(15.0, 30.0), calls)
        writer.close()
        writer.offer(lease, 45_000L)
        runCurrent()
        assertEquals(2, calls.size)
    }

    @Test
    fun supersedeHoldsRequestLockAgainstConcurrentExclusiveWrite() = runTest {
        var inFlight = 0
        var maxConcurrent = 0
        var exclusiveRan = false
        val supersedeEntered = CompletableDeferred<Unit>()
        val releaseSupersede = CompletableDeferred<Unit>()
        val writer = PlaybackPositionWriter(backgroundScope) { _, _ -> PlaybackRepositoryResult.Success(Unit) }

        val supersedeJob = backgroundScope.launch {
            writer.supersede(1L) {
                inFlight++
                if (inFlight > maxConcurrent) maxConcurrent = inFlight
                supersedeEntered.complete(Unit)
                releaseSupersede.await()
                inFlight--
            }
        }
        runCurrent()
        assertTrue(supersedeEntered.isCompleted)

        val exclusiveJob = backgroundScope.launch {
            writer.exclusive {
                inFlight++
                if (inFlight > maxConcurrent) maxConcurrent = inFlight
                exclusiveRan = true
                inFlight--
            }
        }
        runCurrent()

        assertFalse(exclusiveRan)
        assertEquals(1, maxConcurrent)

        releaseSupersede.complete(Unit)
        runCurrent()
        supersedeJob.join()
        exclusiveJob.join()

        assertTrue(exclusiveRan)
        assertEquals(1, maxConcurrent)
        writer.close()
    }

    @Test
    fun supersedeHoldsRequestLockAgainstNewPlayerOffer() = runTest {
        var inFlight = 0
        var maxConcurrent = 0
        val calls = mutableListOf<Pair<Long, Double>>()
        val supersedeEntered = CompletableDeferred<Unit>()
        val releaseSupersede = CompletableDeferred<Unit>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            inFlight++
            if (inFlight > maxConcurrent) maxConcurrent = inFlight
            calls += fileId to seconds
            inFlight--
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease = writer.register(1L) { true }

        val supersedeJob = backgroundScope.launch {
            writer.supersede(1L) {
                inFlight++
                if (inFlight > maxConcurrent) maxConcurrent = inFlight
                supersedeEntered.complete(Unit)
                releaseSupersede.await()
                inFlight--
            }
        }
        runCurrent()
        assertTrue(supersedeEntered.isCompleted)

        writer.offer(lease, 43_000L)
        runCurrent()

        assertTrue(calls.isEmpty())
        assertEquals(1, maxConcurrent)

        releaseSupersede.complete(Unit)
        runCurrent()
        supersedeJob.join()

        assertEquals(listOf(1L to 43.0), calls)
        assertEquals(1, maxConcurrent)
        writer.close()
    }

    @Test
    fun supersedingMultipleFilesDropsPendingWritesForAllBeforeAcquiringLock() = runTest {
        val sent = mutableListOf<Pair<Long, Double>>()
        val holdInFlight = CompletableDeferred<Unit>()
        val inFlightStarted = CompletableDeferred<Unit>()
        val writer = PlaybackPositionWriter(backgroundScope) { fileId, seconds ->
            sent += fileId to seconds
            if (fileId == 3L) {
                inFlightStarted.complete(Unit)
                holdInFlight.await()
            }
            PlaybackRepositoryResult.Success(Unit)
        }
        val lease1 = writer.register(1L) { true }
        val lease2 = writer.register(2L) { true }
        val lease3 = writer.register(3L) { true }

        writer.offer(lease3, 30_000L)
        runCurrent()
        assertTrue(inFlightStarted.isCompleted)

        writer.offer(lease1, 10_000L)
        writer.offer(lease2, 20_000L)
        val supersedeJob = backgroundScope.launch {
            writer.supersede(listOf(1L, 2L)) { sent += 0L to 0.0 }
        }
        runCurrent()
        assertEquals(listOf(3L to 30.0), sent)

        holdInFlight.complete(Unit)
        runCurrent()
        supersedeJob.join()

        assertEquals(listOf(3L to 30.0, 0L to 0.0), sent)
        assertFalse(sent.any { it.first == 1L || it.first == 2L })
        writer.close()
    }
}

private fun PlaybackPositionWriter.offer(token: String, offeredMillis: Long) =
    offer(token, PlaybackPositionReport(offeredMillis))
