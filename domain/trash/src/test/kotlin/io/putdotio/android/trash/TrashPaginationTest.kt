package io.putdotio.android.trash

import io.putdotio.android.PutioFailure
import io.putdotio.android.PutioResult
import io.putdotio.android.files.FilesCursor
import io.putdotio.android.files.FilesItemId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashPaginationTest {
    @Test
    fun openIsLazyAndDoesNotReloadTheSessionOnReentry() = runBlocking {
        val repository = FakeTrashRepository()
        TrashController(repository, this).use { controller ->
            assertEquals(0, repository.loadCount)
            controller.openLoaded()
            assertFalse(controller.dispatch(TrashEvent.Open))
            assertEquals(1, repository.loadCount)
        }
    }

    @Test
    fun overlappingEmptyPagesPreserveFirstSeenItemsAndInitialAggregatesAndStopCursorCycles() = runBlocking {
        val original = trashItem()
        val repository = FakeTrashRepository().apply {
            onLoad = {
                PutioResult.Success(TrashPage(listOf(original, original), FilesCursor("a"), 20, 123L))
            }
            onPage = { cursor ->
                val items = if (cursor.value == "a") {
                    listOf(original.copy(name = "stale"), trashItem(8L))
                } else emptyList()
                PutioResult.Success(TrashPage(items, FilesCursor(if (cursor.value == "a") "b" else "a")))
            }
        }
        TrashController(repository, this).use { controller ->
            controller.openLoaded()
            repeat(2) {
                assertTrue(controller.dispatch(TrashEvent.LoadNextPage))
                assertFalse(controller.dispatch(TrashEvent.LoadNextPage))
                controller.awaitState { state -> (state.content as? TrashContent.Loaded)?.isLoadingMore == false }
            }
            val content = controller.state.value.content as TrashContent.Loaded
            assertEquals(listOf(original, trashItem(8L)), content.items)
            assertEquals(20, content.total)
            assertEquals(123L, content.trashSizeBytes)
            assertNull(content.nextCursor)
            assertFalse(controller.dispatch(TrashEvent.LoadNextPage))
            assertEquals(listOf(FilesCursor("a"), FilesCursor("b")), repository.pageCursors)
        }
    }

    @Test
    fun pageFailureRetriesTheSameCursorAndRefreshReplacesAggregates() = runBlocking {
        val repository = FakeTrashRepository().apply {
            onLoad = { PutioResult.Success(TrashPage(listOf(trashItem()), FilesCursor("a"), 20, 123L)) }
            onPage = { PutioResult.Failure(offlineFailure()) }
        }
        TrashController(repository, this).use { controller ->
            controller.openLoaded()
            controller.dispatch(TrashEvent.LoadNextPage)
            controller.awaitState { (it.content as? TrashContent.Loaded)?.pageFailure != null }
            repository.onPage = { page(trashItem(8L)) }
            assertTrue(controller.dispatch(TrashEvent.Retry))
            controller.awaitState { (it.content as? TrashContent.Loaded)?.items?.size == 2 }
            assertEquals(listOf(FilesCursor("a"), FilesCursor("a")), repository.pageCursors)
            repository.onLoad = { PutioResult.Success(TrashPage(emptyList(), null, 0, 0L)) }
            controller.dispatch(TrashEvent.Refresh)
            val state = controller.awaitState { (it.content as? TrashContent.Loaded)?.total == 0 }
            val content = state.content as TrashContent.Loaded
            assertTrue(content.items.isEmpty())
            assertEquals(0L, content.trashSizeBytes)
        }
    }

    @Test
    fun initialFailureHasReadOnlyRetryAndARefreshFailurePreservesContent() = runBlocking {
        val repository = FakeTrashRepository().apply { onLoad = { PutioResult.Failure(offlineFailure()) } }
        TrashController(repository, this).use { controller ->
            controller.dispatch(TrashEvent.Open)
            controller.awaitState { it.content is TrashContent.Error }
            repository.onLoad = { page(trashItem()) }
            controller.dispatch(TrashEvent.Retry)
            controller.awaitState { it.content is TrashContent.Loaded }
            repository.onLoad = { PutioResult.Failure(offlineFailure()) }
            controller.dispatch(TrashEvent.Refresh)
            val state = controller.awaitState { (it.content as? TrashContent.Loaded)?.refreshFailure != null }
            assertEquals(listOf(trashItem()), (state.content as TrashContent.Loaded).items)
            assertTrue(repository.restoredIds.isEmpty())
        }
    }

    @Test
    fun aDeleteWhoseRefreshFailsNeverPagesFromTheOldCursor() = runBlocking {
        val trash = OffsetTrash()
        TrashController(trash.repository, this).use { controller ->
            controller.openLoaded()
            trash.offline = true
            controller.confirmAction(TrashEvent.SelectDelete(FilesItemId(7L)))
            val unread = controller.awaitState { it.actionOutcome?.checkFailure != null }
            assertEquals(TrashActionSubmission.ACKNOWLEDGED, unread.actionOutcome?.submission)
            controller.assertOldCursorStaysUnused(trash)
            trash.offline = false
            assertTrue(controller.dispatch(TrashEvent.CheckAction))
            controller.awaitState { it.actionOutcome?.check == TrashActionCheck.VERIFIED }
            assertEquals(listOf(8L, 9L, 10L, 11L), controller.loadToEnd())
            assertEquals(listOf(FilesItemId(7L)), trash.repository.deletedIds)
        }
    }

    @Test
    fun anUncertainDeleteWhoseRefreshFailsNeverPagesFromTheOldCursor() = runBlocking {
        for (applied in listOf(true, false)) {
            val trash = OffsetTrash()
            trash.repository.onDelete = { ids ->
                if (applied) trash.remove(ids)
                error("lost response")
            }
            TrashController(trash.repository, this).use { controller ->
                controller.openLoaded()
                trash.offline = true
                controller.confirmAction(TrashEvent.SelectDelete(FilesItemId(7L)))
                val unread = controller.awaitState { it.actionOutcome?.checkFailure != null }
                assertEquals(TrashActionSubmission.UNCERTAIN, unread.actionOutcome?.submission)
                controller.assertOldCursorStaysUnused(trash)
                trash.offline = false
                assertTrue(controller.dispatch(TrashEvent.CheckAction))
                val answer = if (applied) TrashActionCheck.INCONCLUSIVE else TrashActionCheck.FAILED
                controller.awaitState { it.actionOutcome?.check == answer && it.actionOutcome.checkFailure == null }
                val left = if (applied) listOf(8L, 9L, 10L, 11L) else listOf(7L, 8L, 9L, 10L, 11L)
                assertEquals(left, controller.loadToEnd())
                assertEquals(listOf(FilesItemId(7L)), trash.repository.deletedIds)
            }
        }
    }

    @Test
    fun aRestoreWhoseRefreshFailsNeverPagesFromTheOldCursor() = runBlocking {
        val trash = OffsetTrash()
        trash.repository.onResolve = { PutioResult.Success(liveItem(trashItem(it.value))) }
        TrashController(trash.repository, this).use { controller ->
            controller.openLoaded()
            trash.offline = true
            controller.restore(FilesItemId(7L))
            controller.awaitState { (it.content as? TrashContent.Loaded)?.refreshFailure != null }
            assertEquals(TrashRestoreCheck.AVAILABLE, controller.state.value.restoreOutcome?.check)
            controller.assertOldCursorStaysUnused(trash)
            trash.offline = false
            assertTrue(controller.dispatch(TrashEvent.Retry))
            controller.awaitIdle()
            assertEquals(listOf(8L, 9L, 10L, 11L), controller.loadToEnd())
            assertEquals(listOf(FilesItemId(7L)), trash.repository.restoredIds)
        }
    }

    @Test
    fun aSelectedRestoreWhoseRefreshFailsNeverPagesFromTheOldCursor() = runBlocking {
        val trash = OffsetTrash()
        TrashController(trash.repository, this).use { controller ->
            controller.openLoaded()
            trash.offline = true
            assertTrue(controller.dispatch(TrashEvent.RestoreSelected(setOf(FilesItemId(7L), FilesItemId(8L)))))
            controller.awaitState { it.actionOutcome?.checkFailure != null }
            controller.assertOldCursorStaysUnused(trash)
            trash.offline = false
            assertTrue(controller.dispatch(TrashEvent.CheckAction))
            controller.awaitIdle()
            assertEquals(listOf(9L, 10L, 11L), controller.loadToEnd())
            assertEquals(1, trash.repository.bulkRestores.size)
        }
    }

    @Test
    fun anUncertainRestoreThatCannotBeFoundNeverPagesFromTheOldCursor() = runBlocking {
        val trash = OffsetTrash()
        trash.repository.onRestore = { id ->
            trash.remove(listOf(id))
            error("lost response")
        }
        TrashController(trash.repository, this).use { controller ->
            controller.openLoaded()
            trash.offline = true
            controller.restore(FilesItemId(7L))
            val pending = controller.awaitState { it.restoreOutcome?.check == TrashRestoreCheck.UNAVAILABLE }
            assertEquals(TrashRestoreSubmission.UNCERTAIN, pending.restoreOutcome?.submission)
            assertTrue(controller.awaitIdle().refreshFailure != null)
            assertEquals(2, trash.repository.loadCount)
            assertFalse(controller.dispatch(TrashEvent.LoadNextPage))
            trash.offline = false
            assertTrue(controller.dispatch(TrashEvent.Retry))
            assertEquals(listOf(8L, 9L), controller.awaitIdle().items.map { it.id.value })
            assertTrue(controller.awaitIdle().nextCursor != null)
            trash.repository.onResolve = { PutioResult.Success(liveItem(trashItem(it.value))) }
            trash.offline = true
            assertTrue(controller.dispatch(TrashEvent.CheckRestore))
            controller.awaitState { (it.content as? TrashContent.Loaded)?.refreshFailure != null }
            controller.assertOldCursorStaysUnused(trash)
            trash.offline = false
            assertTrue(controller.dispatch(TrashEvent.Retry))
            controller.awaitIdle()
            assertEquals(listOf(8L, 9L, 10L, 11L), controller.loadToEnd())
            assertEquals(listOf(FilesItemId(7L)), trash.repository.restoredIds)
        }
    }

    @Test
    fun aRejectedDeleteOrAFailedRefreshAloneKeepsPagingFromTheSameCursor() = runBlocking {
        for (rejectsDelete in listOf(true, false)) {
            val trash = OffsetTrash()
            val denied = PutioFailure.AccessDenied(apiFailure(403, "forbidden").cause)
            trash.repository.onDelete = { PutioResult.Failure(denied) }
            TrashController(trash.repository, this).use { controller ->
                controller.openLoaded()
                val cursor = checkNotNull(controller.awaitIdle().nextCursor)
                if (rejectsDelete) {
                    controller.confirmAction(TrashEvent.SelectDelete(FilesItemId(7L)))
                    controller.awaitState { it.actionOutcome?.submission == TrashActionSubmission.REJECTED }
                } else {
                    trash.offline = true
                    assertTrue(controller.dispatch(TrashEvent.Refresh))
                    controller.awaitState { (it.content as? TrashContent.Loaded)?.refreshFailure != null }
                }
                assertEquals(listOf(7L, 8L, 9L, 10L, 11L), controller.loadToEnd())
                assertEquals(cursor, trash.repository.pageCursors.first())
            }
        }
    }

    private suspend fun TrashController.assertOldCursorStaysUnused(trash: OffsetTrash) {
        repeat(2) {
            dispatch(TrashEvent.LoadNextPage)
            val listed = awaitIdle().items.map { it.id.value }
            assertTrue("Paged from the old cursor, listing $listed", trash.repository.pageCursors.isEmpty())
            assertTrue(dispatch(TrashEvent.Refresh))
            awaitIdle()
        }
    }

    private suspend fun TrashController.awaitIdle(): TrashContent.Loaded =
        awaitState { (it.content as? TrashContent.Loaded)?.isBusy == false }.content as TrashContent.Loaded

    private suspend fun TrashController.loadToEnd(): List<Long> {
        repeat(3) {
            if (!dispatch(TrashEvent.LoadNextPage)) return awaitIdle().items.map { it.id.value }
            awaitIdle()
        }
        error("Five rows should fit in three pages")
    }

    /** Two rows a page. A cursor is an offset into the current rows, so removing a listed row makes it skip one. */
    private class OffsetTrash {
        private val rows = (7L..11L).map(::trashItem).toMutableList()
        var offline = false
        val repository = FakeTrashRepository().apply {
            onLoad = {
                if (offline) PutioResult.Failure(apiFailure(503, "SERVICE_UNAVAILABLE")) else rowsFrom(0, loadCount)
            }
            onPage = { cursor ->
                val (load, offset) = cursor.value.split(":").map(String::toInt)
                rowsFrom(offset, load)
            }
            onDelete = { ids -> remove(ids); PutioResult.Success(Unit) }
            onRestore = { id -> remove(listOf(id)); PutioResult.Success(Unit) }
            onRestoreAll = { selection -> remove(selection.itemIds); PutioResult.Success(Unit) }
        }

        fun remove(ids: List<FilesItemId>) {
            rows.removeAll { it.id in ids }
        }

        private fun rowsFrom(offset: Int, load: Int): PutioResult<TrashPage> {
            val end = offset + 2
            val next = FilesCursor("$load:$end").takeIf { end < rows.size }
            return PutioResult.Success(TrashPage(rows.drop(offset).take(2), next, rows.size, 12L))
        }
    }
}
