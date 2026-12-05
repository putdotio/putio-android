package io.putdotio.android.files

import io.putdotio.android.PutioFailure
import io.putdotio.android.PutioResult
import io.putdotio.sdk.errors.PutioApiErrorEnvelope
import io.putdotio.sdk.errors.PutioApiException
import io.putdotio.sdk.errors.PutioRequestData
import io.putdotio.sdk.files.PutioFileType
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueWatchingTest {
    private val store = MemoryStore()
    private var now = 1_000L
    private val row = ContinueWatching(store, clock = { now++ })

    @Test
    fun aSavedPositionOfAnOpenedVideoJoinsNewestFirstAndFinishingRemovesIt() {
        row.opened(Tears, "Paper.Satellites.mkv", 734.0)
        row.opened(Northbound, "Northbound.mkv", 888.0)
        row.positionSaved(FilesItemId(99L), 30.0)
        row.positionSaved(Tears, 482.0)
        row.positionSaved(Northbound, 353.0)

        assertEquals(listOf(Northbound, Tears), row.entries.value.map { it.fileId })
        assertEquals(252L, row.entries.value.last().remainingSeconds)
        assertEquals(row.entries.value, store.saved)

        row.positionSaved(Tears, 698.0)
        assertEquals(listOf(Northbound), row.entries.value.map { it.fileId })
        row.positionSaved(Northbound, 0.0)
        assertTrue(row.entries.value.isEmpty())
    }

    @Test
    fun aVideoWithoutADurationNeverJoins() {
        row.opened(Tears, "Paper.Satellites.mkv", null)
        row.positionSaved(Tears, 60.0)

        assertTrue(row.entries.value.isEmpty())
    }

    @Test
    fun keepsTheTenMostRecent() {
        (1L..12L).forEach { id ->
            row.opened(FilesItemId(id), "video-$id.mkv", 600.0)
            row.positionSaved(FilesItemId(id), 60.0)
        }

        assertEquals((12L downTo 3L).toList(), row.entries.value.map { it.fileId.value })
    }

    @Test
    fun reconcileDropsGoneAndFinishedFilesKeepsOtherFailuresAndRunsOnce() = runBlocking {
        listOf(Tears, Northbound, Gone, Flaky).forEach { id ->
            row.opened(id, "video-${id.value}.mkv", 600.0)
            row.positionSaved(id, 60.0)
        }
        var reads = 0
        val resolve: suspend (FilesItemId) -> PutioResult<FilesItem> = { id ->
            reads++
            when (id) {
                Tears -> PutioResult.Success(video(Tears, "Tears renamed.mkv", startFrom = 300.0))
                Northbound -> PutioResult.Success(video(Northbound, "Northbound.mkv", startFrom = 0.0))
                Gone -> PutioResult.Failure(notFound())
                else -> PutioResult.Failure(PutioFailure.NetworkUnavailable(IllegalStateException("offline")))
            }
        }

        row.reconcile(resolve)
        row.reconcile(resolve)

        assertEquals(4, reads)
        assertEquals(listOf(Tears, Flaky), row.entries.value.map { it.fileId }.sortedBy { it.value })
        val tears = row.entries.value.single { it.fileId == Tears }
        assertEquals("Tears renamed.mkv", tears.name)
        assertEquals(300.0, tears.positionSeconds, 0.0)
    }

    @Test
    fun reconcileLeavesANewerSaveAloneAndReturnsARejectedSession() = runBlocking {
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)
        val stale = row.reconcile(resolve = { id ->
            row.positionSaved(id, 120.0)
            PutioResult.Success(video(Tears, "Paper.Satellites.mkv", startFrom = 0.0))
        })
        assertEquals(null, stale)
        assertEquals(120.0, row.entries.value.single().positionSeconds, 0.0)

        val rejected = ContinueWatching(MemoryStore(row.entries.value))
            .reconcile(resolve = { PutioResult.Failure(PutioFailure.AuthenticationRequired(apiException(401))) })
        assertTrue(rejected is PutioFailure.AuthenticationRequired)
    }

    @Test
    fun aServerPositionPastTheThresholdIsMarkedPlayedAndLeaves() = runBlocking {
        var percent = 90
        val row = ContinueWatching(MemoryStore(), clock = { now }, threshold = { PlayedThreshold(percent) })
        listOf(Tears, Northbound).forEach { id ->
            row.opened(id, "video-${id.value}.mkv", 600.0)
            row.positionSaved(id, 60.0)
        }
        val marked = mutableListOf<FilesItemId>()
        val resolve: suspend (FilesItemId) -> PutioResult<FilesItem> = { id ->
            PutioResult.Success(video(id, "video-${id.value}.mkv", startFrom = if (id == Tears) 560.0 else 500.0))
        }

        row.reconcile(resolve) { marked += it; PutioResult.Success(Unit) }

        assertEquals(listOf(Tears), marked)
        assertEquals(listOf(Northbound), row.entries.value.map { it.fileId })

        percent = 80
        now += 15 * 60 * 1_000L
        row.reconcile(resolve) { marked += it; PutioResult.Success(Unit) }
        assertEquals(listOf(Tears, Northbound), marked)
        assertTrue(row.entries.value.isEmpty())
    }

    @Test
    fun aFailedPlayedMarkKeepsTheCardForTheNextReconcile() = runBlocking {
        val row = ContinueWatching(MemoryStore(), clock = { now }, threshold = { PlayedThreshold(90) })
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)

        row.reconcile({ PutioResult.Success(video(it, "Paper.Satellites.mkv", startFrom = 560.0)) }) {
            PutioResult.Failure(PutioFailure.NetworkUnavailable(java.io.IOException("offline")))
        }

        assertEquals(listOf(Tears), row.entries.value.map { it.fileId })
    }

    @Test
    fun anUnloadedThresholdMarksNothingAndKeepsTheCard() = runBlocking {
        val row = ContinueWatching(MemoryStore(), clock = { now }, threshold = { null })
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)
        val marked = mutableListOf<FilesItemId>()

        row.reconcile({ PutioResult.Success(video(it, "Paper.Satellites.mkv", startFrom = 560.0)) }) {
            marked += it
            PutioResult.Success(Unit)
        }

        assertTrue(marked.isEmpty())
        assertEquals(560.0, row.entries.value.single().positionSeconds, 0.0)
    }

    @Test
    fun aSaveAtTheChosenThresholdTakesTheCardOff() {
        val row = ContinueWatching(MemoryStore(), clock = { now++ }, threshold = { PlayedThreshold(80) })
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 470.0)
        assertEquals(listOf(Tears), row.entries.value.map { it.fileId })

        row.positionSaved(Tears, 480.0)
        assertTrue(row.entries.value.isEmpty())

        row.opened(Northbound, "Northbound.mp3", 600.0, PutioFileType.AUDIO)
        row.positionSaved(Northbound, 60.0)
        assertEquals(PutioFileType.AUDIO, row.entries.value.single().type)
    }

    @Test
    fun aRemovedVideoStaysOffThisDeviceUntilItPlaysHereAgain() = runBlocking {
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)
        row.removed(Tears)
        row.positionSaved(Tears, 90.0)

        val reopened = ContinueWatching(MemoryStore(store.saved))
        reopened.reconcile(resolve = { PutioResult.Success(video(Tears, "Paper.Satellites.mkv", startFrom = 90.0)) })
        reopened.positionSaved(Tears, 120.0)
        assertTrue(reopened.entries.value.isEmpty())

        reopened.opened(Tears, "Paper.Satellites.mkv", 600.0)
        reopened.positionSaved(Tears, 150.0)
        assertEquals(listOf(Tears), reopened.entries.value.map { it.fileId })
    }

    @Test
    fun aSaveAnsweredAfterADeleteLeavesTheCardGone() {
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)
        row.removed(Tears)
        row.positionSaved(Tears, 75.0)

        assertTrue(row.entries.value.isEmpty())
    }

    @Test
    fun aPartlyFinishedBulkDeleteTakesOnlyTheVideosItRemoved() {
        listOf(Tears, Northbound, Flaky).forEach { id ->
            row.opened(id, "video-${id.value}.mkv", 600.0)
            row.positionSaved(id, 60.0)
        }
        val partly = deleted(1L, Tears).copy(
            intent = FilesFolderOperationIntent.Delete(listOf(Tears, Northbound, Flaky), FilesDeleteMode.TRASH),
            status = FilesDeleteStatus.STILL_PRESENT,
            remainingIds = setOf(Flaky),
        )
        row.removed(listOf(partly))

        assertEquals(listOf(Flaky), row.entries.value.map { it.fileId })
    }

    @Test
    fun aDeletedFolderTakesTheVideosPutioNoLongerHas() = runBlocking {
        listOf(Tears, Northbound, Flaky).forEach { id ->
            row.opened(id, "video-${id.value}.mkv", 600.0)
            row.positionSaved(id, 60.0)
        }
        val reads = mutableListOf<FilesItemId>()
        val resolve: suspend (FilesItemId) -> PutioResult<FilesItem> = { id ->
            reads += id
            if (id == Tears) PutioResult.Failure(notFound()) else PutioResult.Success(video(id, "kept.mkv", 60.0))
        }

        val recheck = launch { row.recheckAfterDeletes(resolve) }

        val video = deleted(1L, Flaky)
        row.removed(listOf(video))
        settle()
        assertTrue(reads.isEmpty())

        val folder = deleted(2L, Folder)
        row.removed(listOf(video, folder))
        settle()
        assertEquals(listOf(Tears, Northbound), reads.sortedBy { it.value })
        assertEquals(listOf(Northbound), row.entries.value.map { it.fileId })
        row.positionSaved(Tears, 90.0)
        assertEquals(listOf(Northbound), row.entries.value.map { it.fileId })

        row.removed(listOf(video, folder))
        settle()
        assertEquals(2, reads.size)
        recheck.cancel()

        row.removed(listOf(deleted(3L, Folder)))
        val rejected = row.recheckAfterDeletes {
            PutioResult.Failure(PutioFailure.AuthenticationRequired(apiException(401)))
        }
        assertTrue(rejected is PutioFailure.AuthenticationRequired)
    }

    @Test
    fun aFileGoneDuringItsReadLeavesEvenIfASaveArrivedMeanwhile() = runBlocking {
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.positionSaved(Tears, 60.0)

        row.reconcile(resolve = { id ->
            row.positionSaved(id, 120.0)
            PutioResult.Failure(notFound())
        })

        assertTrue(row.entries.value.isEmpty())
    }

    @Test
    fun aClosedRowWritesNothing() {
        row.opened(Tears, "Paper.Satellites.mkv", 600.0)
        row.close()
        row.positionSaved(Tears, 60.0)

        assertTrue(row.entries.value.isEmpty())
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun startsFromWhatTheStoreKept() {
        val kept = ContinueWatchingEntry(Tears, "Paper.Satellites.mkv", 60.0, 600.0, watchedAt = 5L)
        val restored = ContinueWatching(MemoryStore(listOf(kept)))

        assertEquals(listOf(kept), restored.entries.value)
        restored.positionSaved(Tears, 120.0)
        assertEquals(120.0, restored.entries.value.single().positionSeconds, 0.0)
    }

    private class MemoryStore(initial: List<ContinueWatchingEntry> = emptyList()) : ContinueWatchingStore {
        var saved: List<ContinueWatchingEntry> = initial

        override fun read(): List<ContinueWatchingEntry> = saved

        override fun write(entries: List<ContinueWatchingEntry>) {
            saved = entries
        }
    }

    private fun video(id: FilesItemId, name: String, startFrom: Double) = FilesItem(
        id = id,
        parentId = FilesItemId(0L),
        name = name,
        type = PutioFileType.VIDEO,
        sizeBytes = 1L,
        createdAt = "2026-10-20T00:00:00",
        playback = FilesPlaybackProgress(startFrom, null),
    )

    private suspend fun settle() = repeat(SETTLE_YIELDS) { yield() }

    private fun deleted(request: Long, id: FilesItemId) = FilesDeleteOutcome(
        requestId = FilesRequestId(request),
        intent = FilesFolderOperationIntent.Delete(id, FilesDeleteMode.TRASH),
        itemName = "item-${id.value}",
        status = FilesDeleteStatus.NO_LONGER_AVAILABLE,
    )

    private fun notFound(): PutioFailure =
        PutioFailure.ApiRejected(statusCode = 404, errorType = "NotFound", cause = apiException(404))

    private fun apiException(status: Int) = PutioApiException(
        request = PutioRequestData("GET", "https://api.put.io/v2/files/3"),
        resolvedStatusCode = status,
        httpStatusCode = status,
        resolvedErrorType = null,
        envelope = PutioApiErrorEnvelope(statusCode = status, errorType = null),
        responseBody = "{}",
        message = "Rejected",
    )

    private companion object {
        val Tears = FilesItemId(1L)
        val Northbound = FilesItemId(2L)
        val Gone = FilesItemId(3L)
        val Flaky = FilesItemId(4L)
        val Folder = FilesItemId(5L)
        const val SETTLE_YIELDS = 5
    }
}
