package io.putdotio.android

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.design.LocalBuildDispatcher
import io.putdotio.android.design.PutioTheme
import io.putdotio.android.files.FilesCursor
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.history.HistoryClearing
import io.putdotio.android.history.HistoryContent
import io.putdotio.android.history.HistoryEvent
import io.putdotio.android.history.HistoryEventId
import io.putdotio.android.history.HistoryEventKind
import io.putdotio.android.history.HistoryFileId
import io.putdotio.android.history.CountingHistoryItems
import io.putdotio.android.history.HistoryItem
import io.putdotio.android.history.HistoryNoticeType
import io.putdotio.android.history.HistoryPaging
import io.putdotio.android.history.HistoryRequestId
import io.putdotio.android.history.HistoryState
import io.putdotio.android.history.historyState
import io.putdotio.android.search.RecentSearchEdit
import io.putdotio.android.search.SearchContent
import io.putdotio.android.search.SearchFilter
import io.putdotio.android.search.SearchPaging
import io.putdotio.android.search.SearchRequestId
import io.putdotio.android.search.SearchState
import io.putdotio.android.search.SearchTerm
import io.putdotio.android.search.SearchTotal
import io.putdotio.android.search.searchState
import io.putdotio.sdk.files.PutioFileType
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.putdotio.android.search.MOBILE_HISTORY_LIST_TAG
import io.putdotio.android.search.MOBILE_SEARCH_FIELD_TAG
import io.putdotio.android.search.MOBILE_SEARCH_FILTERS_TAG
import io.putdotio.android.search.MobileSearchBar
import io.putdotio.android.search.MobileSearchFieldText
import io.putdotio.android.search.MOBILE_SEARCH_RESULTS_TAG
import io.putdotio.android.search.MobileHistoryOverflow
import io.putdotio.android.search.MobileHistoryScreen
import io.putdotio.android.search.MobileSearchScreen

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS")
class MobileSearchFilterTest {
    @get:Rule
    val compose = createComposeRule()

    private val chosen = mutableListOf<SearchFilter>()
    private var search by mutableStateOf(searchState("", SearchContent.Idle, emptyList(), 1L))
    private var retries = 0
    private val term = SearchTerm("cassini ring scans")
    private val firstPage = SearchContent.Empty(term, SearchPaging.Available(FilesCursor("next")))
    private val empty = SearchContent.Empty(term, SearchPaging.Complete)

    @org.junit.Before
    fun showSearch() {
        compose.setBuiltContent {
            PutioTheme {
                MobileSearchScreen(
                    searchState = search,
                    recentSearchFailure = null,
                    onSearchResult = {},
                    onSearchNextPage = {},
                    onSearchRetry = { retries++ },
                    onRecentSearch = {},
                    onRecentEdit = {},
                    onRecentRetry = {},
                    onFilterSelected = chosen::add,
                )
            }
        }
    }

    @Test
    fun incompletePagesOfferRecoveryOnlyForTheFailedRequest() {
        val cursor = FilesCursor("next")
        val failure = PutioFailure.NetworkUnavailable(java.io.IOException("offline"))
        val pending = listOf(
            SearchContent.Loading(term, SearchRequestId(1L)),
            firstPage,
            empty.copy(paging = SearchPaging.Loading(cursor, SearchRequestId(2L))),
            empty.copy(paging = SearchPaging.Failed(cursor, failure)),
        )
        for (content in pending) {
            search = searchState(term.value, content, emptyList(), 3L, filter = SearchFilter.Videos)
            compose.onNodeWithText("Show all results").assertDoesNotExist()
            compose.onNodeWithText("Nothing matches").assertDoesNotExist()
        }
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun aTypeChipSearchesThatTypeAndNothingFoundAtAllDropsTheChips() {
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Videos").performClick()
        assertEquals(listOf(SearchFilter.Videos), chosen)

        search = searchState(term.value, firstPage, emptyList(), 1L)
        compose.onNodeWithTag(MOBILE_SEARCH_FILTERS_TAG).assertExists()
        val titles = mapOf(
            SearchFilter.Folders to "No matching folders",
            SearchFilter.Videos to "No matching videos",
            SearchFilter.Audio to "No matching audio",
            SearchFilter.Images to "No matching images",
            SearchFilter.Documents to "No matching documents",
            SearchFilter.Subtitles to "No matching subtitles",
        )
        for ((filter, title) in titles) {
            search = searchState(term.value, empty, emptyList(), 4L, filter = filter)
            compose.onNodeWithTag(MOBILE_SEARCH_FILTERS_TAG).assertExists()
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithText("Try searching all file types.").assertIsDisplayed()
            compose.onNodeWithText("Show all results").performClick()
        }
        assertEquals(listOf(SearchFilter.Videos) + List(titles.size) { SearchFilter.All }, chosen)
        search = searchState("cassini ring scans", empty, emptyList(), 1L)
        compose.onNodeWithTag(MOBILE_SEARCH_FILTERS_TAG).assertDoesNotExist()
        compose.onNodeWithText("Show all results").assertDoesNotExist()
        compose.onNodeWithText("Nothing matches").assertIsDisplayed()
        compose.onNodeWithText("No files or folders named “cassini ring scans”. Try fewer words.").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS")
class MobileSearchScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun searchResultUsesTheSharedFileRowAndOpens() {
        val item = fileItem()
        val opened = mutableListOf<FilesItem>()
        setScreen(
            search = searchState(SearchContent.Ready(SearchTerm("movie"), listOf(item), SearchPaging.Complete)),
            actions = MobileSearchHistoryActions(onResult = opened::add),
        )

        compose.onNodeWithText(item.name).assertIsDisplayed().performClick()

        assertEquals(listOf(item), opened)
    }

    @Test
    fun resultsShowTheMatchTotalOnceGroupIntoFoldersAndFilesAndNameTheirFolderOnceKnown() {
        val items = listOf(
            fileItem().copy(id = FilesItemId(1L), name = "Low Tide.mp4", parentId = FilesItemId(30L)),
            fileItem().copy(
                id = FilesItemId(30L),
                name = "Low Tide",
                type = PutioFileType.FOLDER,
                parentId = FilesItemId(0L),
            ),
            fileItem().copy(id = FilesItemId(2L), name = "Low Tide.en.srt", parentId = FilesItemId(40L)),
        )
        setScreen(
            search = searchState(
                SearchContent.Ready(
                    SearchTerm("tide"),
                    items,
                    SearchPaging.Available(FilesCursor("next")),
                    SearchTotal.AtLeast(1000),
                ),
            ),
            folderNames = mapOf(FilesItemId(30L) to "Low Tide"),
        )

        val labels = compose.onAllNodes(isHeading()).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].joinToString() }
        assertEquals(listOf("Folders", "Files"), labels)
        compose.onNodeWithText("1,000+ results").assertIsDisplayed()
        compose.onAllNodesWithText("2").assertCountEquals(0)
        compose.onAllNodesWithText("Files", useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithText("Low Tide", useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun theBarSendsTypingUpTakesAQuerySetElsewhereAndClears() {
        val sent = mutableListOf<String>()
        var replacement by mutableStateOf<MobileSearchFieldText?>(null)
        compose.setBuiltContent {
            PutioTheme {
                MobileSearchBar(
                    query = "",
                    scope = null,
                    onQueryChanged = { sent += it },
                    onSubmit = {},
                    onBack = {},
                    focusRequested = false,
                    onFocused = {},
                    replacement = replacement,
                    onReplaced = { replacement = null },
                )
            }
        }

        compose.onNodeWithTag(MOBILE_SEARCH_FIELD_TAG).performTextInput("tide")
        compose.runOnIdle { assertEquals("tide", sent.last()) }
        replacement = MobileSearchFieldText("northbound")
        compose.onNodeWithTag(MOBILE_SEARCH_FIELD_TAG).assertTextEquals("northbound")
        compose.runOnIdle {
            assertEquals("tide", sent.last())
            assertEquals(null, replacement)
        }
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.runOnIdle { assertEquals("", sent.last()) }
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun recentSearchCanRunAndBeCleared() {
        val searches = mutableListOf<SearchTerm>()
        val edits = mutableListOf<RecentSearchEdit>()
        setScreen(
            search = searchState(SearchContent.Idle, listOf(SearchTerm("documentary"))),
            actions = MobileSearchHistoryActions(onRecentSearch = searches::add, onRecentEdit = edits::add),
        )

        compose.onNodeWithText("documentary").performClick()
        compose.onNodeWithText("Clear").performClick()

        assertEquals(listOf(SearchTerm("documentary")), searches)
        assertEquals(listOf(RecentSearchEdit.Clear), edits)
    }

    @Test
    fun recentSearchRemovalIdentifiesTheTermToAccessibilityServices() {
        val edits = mutableListOf<RecentSearchEdit>()
        val first = SearchTerm("documentary")
        val second = SearchTerm("concert")
        setScreen(
            search = searchState(SearchContent.Idle, listOf(first, second)),
            actions = MobileSearchHistoryActions(onRecentEdit = edits::add),
        )

        compose.onAllNodesWithText("Remove").assertCountEquals(0)
        compose.onNodeWithContentDescription("Remove documentary from recent searches").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove concert from recent searches").performClick()
        assertEquals(listOf(RecentSearchEdit.Remove(second)), edits)
    }

    @Test
    fun searchResultsLoadTheNextPageNearTheEndWithoutATap() {
        val items = (1L..60L).map { fileItem().copy(id = FilesItemId(it), name = "Sample $it.mp4") }
        var loads = 0
        setScreen(
            search = searchState(
                SearchContent.Ready(SearchTerm("sample"), items, SearchPaging.Available(FilesCursor("next"))),
            ),
            actions = MobileSearchHistoryActions(onNextPage = { loads++ }),
        )

        compose.runOnIdle { assertEquals("the top of a long page asks for nothing", 0, loads) }
        compose.onNodeWithTag(MOBILE_SEARCH_RESULTS_TAG).performScrollToIndex(40)
        compose.runOnIdle { assertEquals(1, loads) }
    }

    @Test
    fun historyLoadsTheNextPageNearTheEndWithoutATap() {
        val events = mutableListOf<HistoryEvent>()
        val items = (1L..60L).map {
            HistoryItem(
                HistoryEventId(it),
                "2026-08-30T10:00:00Z",
                HistoryEventKind.File(HistoryFileId(it), "Sample $it"),
            )
        }
        setHistoryScreen(
            history = historyState(HistoryContent.Ready(items, HistoryPaging.Available(HistoryEventId(60L)))),
            actions = MobileSearchHistoryActions(onHistoryEvent = { if (it != HistoryEvent.Refresh) events += it }),
        )

        compose.runOnIdle { assertEquals(emptyList<HistoryEvent>(), events) }
        compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToIndex(45)
        compose.runOnIdle { assertEquals(listOf<HistoryEvent>(HistoryEvent.LoadNextPage), events) }
    }

    @Test
    fun pullingHistoryDownReloadsIt() {
        val events = mutableListOf<HistoryEvent>()
        val items = listOf(
            HistoryItem(HistoryEventId(1L), "2026-08-30T10:00:00Z", HistoryEventKind.File(HistoryFileId(1L), "Sample")),
        )
        setHistoryScreen(
            history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)),
            actions = MobileSearchHistoryActions(onHistoryEvent = { if (it != HistoryEvent.Refresh) events += it }),
        )

        compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(listOf<HistoryEvent>(HistoryEvent.Reload), events) }
    }

    @Test
    fun historyGroupsEventsAndConfirmsClear() {
        val events = mutableListOf<HistoryEvent>()
        val history =
            historyState(
                content =
                    HistoryContent.Ready(
                        listOf(
                            HistoryItem(
                                HistoryEventId(1L),
                                "2026-08-30T10:00:00Z",
                                HistoryEventKind.File(HistoryFileId(7L), "movie.mkv"),
                            ),
                        ),
                        HistoryPaging.Complete,
                    ),
                clearing = HistoryClearing.AwaitingConfirmation,
            )
        setHistoryScreen(
            history = history,
            actions = MobileSearchHistoryActions(onHistoryEvent = { if (it != HistoryEvent.Refresh) events += it }),
        )

        compose.onNodeWithText("movie.mkv").assertIsDisplayed()
        compose.onNodeWithText("Clear history?").assertIsDisplayed()
        compose.onNodeWithText("Clear").performClick()

        assertEquals(listOf(HistoryEvent.ConfirmClear), events)
    }

    @Test
    fun clearHistorySitsInTheOverflowAndWaitsWhileAClearRuns() {
        val events = mutableListOf<HistoryEvent>()
        var clearing by mutableStateOf<HistoryClearing>(HistoryClearing.Idle)
        compose.setBuiltContent { PutioTheme { MobileHistoryOverflow(clearing, events::add) } }

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Clear history").performClick()
        assertEquals(listOf<HistoryEvent>(HistoryEvent.RequestClear), events)

        clearing = HistoryClearing.Clearing(HistoryRequestId(1L))
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Clear history").assertIsNotEnabled()
    }

    @Test
    fun zoneLessStampsFromOneDayShareADateHeaderAndShowTimes() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val history =
                historyState(
                    content =
                        HistoryContent.Ready(
                            listOf(
                                HistoryItem(
                                    HistoryEventId(1L),
                                    "2026-09-09T15:25:32",
                                    HistoryEventKind.File(HistoryFileId(7L), "movie.mkv"),
                                ),
                                HistoryItem(
                                    HistoryEventId(2L),
                                    "2026-09-09T09:05:00",
                                    HistoryEventKind.File(HistoryFileId(8L), "show.mkv"),
                                ),
                            ),
                            HistoryPaging.Complete,
                        ),
                )
            setHistoryScreen(history = history)

            compose.onAllNodesWithText("Sep 9").assertCountEquals(1)
            compose.onAllNodesWithText("2026-09-09", substring = true).assertCountEquals(0)
            compose.onNodeWithText("3:25", substring = true).assertIsDisplayed()
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun dateHeadersReadTodayYesterdayThenTheDate() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val stamps = listOf("2026-10-25", "2026-10-24", "2026-10-20", "2025-12-31").map { "${it}T09:00:00" }
            val items = stamps
                .mapIndexed { index, stamp ->
                    HistoryItem(
                        HistoryEventId(index + 1L),
                        stamp,
                        HistoryEventKind.File(HistoryFileId(index + 1L), "file-$index.mkv"),
                    )
                }
            setHistoryScreen(history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))

            listOf("Today", "Yesterday", "Oct 20", "Dec 31, 2025").forEach { header ->
                compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToNode(hasText(header))
                compose.onNodeWithText(header).assertIsDisplayed()
            }
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun aLandingPageGroupsItsDaysOffTheMainThread() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            fun event(id: Long, stamp: String) =
                HistoryItem(HistoryEventId(id), stamp, HistoryEventKind.File(HistoryFileId(id), "file-$id.mkv"))
            val firstPage = listOf(event(1, "2026-10-25T09:00:00"))
            var history by mutableStateOf(
                historyState(HistoryContent.Ready(firstPage, HistoryPaging.Available(HistoryEventId(1)))),
            )
            val events = mutableListOf<HistoryEvent>()
            val build = StandardTestDispatcher()
            compose.setBuiltContent {
                CompositionLocalProvider(LocalBuildDispatcher provides build) {
                    PutioTheme {
                        MobileHistoryScreen(historyState = history, onHistoryEvent = events::add, today = TODAY)
                    }
                }
            }
            compose.runOnIdle { build.scheduler.advanceUntilIdle() }
            compose.onNodeWithText("Today").assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, events.count { it == HistoryEvent.LoadNextPage }) }

            history = historyState(
                HistoryContent.Ready(
                    firstPage + event(2, "2026-10-24T09:00:00"),
                    HistoryPaging.Available(HistoryEventId(2)),
                ),
            )
            compose.onAllNodesWithText("Yesterday").assertCountEquals(0)
            compose.runOnIdle { assertEquals(1, events.count { it == HistoryEvent.LoadNextPage }) }

            compose.runOnIdle { build.scheduler.advanceUntilIdle() }
            compose.onNodeWithText("Yesterday").assertIsDisplayed()
            compose.runOnIdle { assertEquals(2, events.count { it == HistoryEvent.LoadNextPage }) }

            history = historyState(
                HistoryContent.Ready(
                    listOf(event(1, "2026-10-25T09:00:00"), event(2, "2026-10-24T09:00:00")),
                    HistoryPaging.Available(HistoryEventId(3)),
                ),
            )
            compose.runOnIdle { build.scheduler.advanceUntilIdle() }
            compose.runOnIdle { assertEquals(3, events.count { it == HistoryEvent.LoadNextPage }) }
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun anUnchangedRefreshComparesItsEventsOnlyOffTheMainThread() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val comparisons = CountingHistoryItems.Comparisons()
            val event = historyEvent(1, "2026-10-25T09:00:00", "file-1.mkv")
            val firstPage = CountingHistoryItems(listOf(event), comparisons)
            var history by mutableStateOf(
                historyState(HistoryContent.Ready(firstPage, HistoryPaging.Available(HistoryEventId(1)))),
                neverEqualPolicy(),
            )
            val events = mutableListOf<HistoryEvent>()
            val build = StandardTestDispatcher()
            compose.setBuiltContent {
                CompositionLocalProvider(LocalBuildDispatcher provides build) {
                    PutioTheme {
                        MobileHistoryScreen(historyState = history, onHistoryEvent = events::add, today = TODAY)
                    }
                }
            }
            compose.runOnIdle { build.scheduler.advanceUntilIdle() }
            compose.runOnIdle { assertEquals(1, events.count { it == HistoryEvent.LoadNextPage }) }

            val refreshed = CountingHistoryItems(listOf(event.copy()), comparisons)
            compose.runOnIdle {
                comparisons.count = 0
                history = historyState(HistoryContent.Ready(refreshed, HistoryPaging.Available(HistoryEventId(2))))
            }
            compose.runOnIdle { assertEquals(0, comparisons.count) }

            compose.runOnIdle { build.scheduler.advanceUntilIdle() }
            compose.runOnIdle { assertEquals(2, events.count { it == HistoryEvent.LoadNextPage }) }
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    private fun historyEvent(id: Long, stamp: String, name: String) =
        HistoryItem(HistoryEventId(id), stamp, HistoryEventKind.File(HistoryFileId(id), name))

    @Test
    fun anUploadedFileOpensFromItsHistoryRow() {
        val events = mutableListOf<HistoryEvent>()
        val upload = HistoryItem(
            HistoryEventId(1L),
            "2026-09-09T15:25:32",
            HistoryEventKind.Notice(HistoryNoticeType.Upload, "Harbor film.mp4", HistoryFileId(7L)),
        )
        setHistoryScreen(
            history = historyState(HistoryContent.Ready(listOf(upload), HistoryPaging.Complete)),
            actions = MobileSearchHistoryActions(onHistoryEvent = { if (it != HistoryEvent.Refresh) events += it }),
        )

        compose.onNodeWithText("Harbor film.mp4").performClick()

        assertEquals(listOf<HistoryEvent>(HistoryEvent.OpenFile(HistoryFileId(7L))), events)
    }

    @Test
    fun eachEventNamesItsSubjectThenWhatHappenedAndWhen() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val kinds = listOf(
                HistoryEventKind.Notice(HistoryNoticeType.Upload, "Harbor film.mp4"),
                HistoryEventKind.Notice(HistoryNoticeType.TransferError, "Sample transfer"),
                HistoryEventKind.Notice(HistoryNoticeType.RssFileDeleted, "Old episode.mkv"),
                HistoryEventKind.Notice(HistoryNoticeType.RssFilterPaused, "Sample feed"),
                HistoryEventKind.Notice(HistoryNoticeType.RssTransferError, "Feed item"),
                HistoryEventKind.Notice(HistoryNoticeType.TransferCallbackError, "Callback transfer"),
                HistoryEventKind.Other("zip_created"),
            )
            val items = kinds.mapIndexed { index, kind ->
                HistoryItem(HistoryEventId(index + 1L), "2026-09-09T15:25:32", kind)
            }
            setHistoryScreen(history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))

            listOf(
                "Harbor film.mp4" to "Uploaded",
                "Sample transfer" to "Transfer failed",
                "Old episode.mkv" to "Deleted to free space",
                "Sample feed" to "RSS filter paused",
                "Feed item" to "RSS transfer failed",
                "Callback transfer" to "Callback failed",
            ).forEach { (title, kind) ->
                compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToNode(hasText(title))
                compose.awaitText(kind, substring = true)
                compose.onNodeWithText(title).assertIsDisplayed()
                compose.onNodeWithText(kind).assertIsDisplayed()
            }
            compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToNode(hasText("No title"))
            compose.onNodeWithText("No title").assertIsDisplayed()
            compose.onAllNodesWithText(" · ", substring = true, useUnmergedTree = true).assertCountEquals(0)
            compose.onAllNodesWithText("zip_created", substring = true).assertCountEquals(0)
            compose.onAllNodesWithText("Activity", substring = true).assertCountEquals(0)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun namelessSharedFilesAndTransfersReadNoTitle() {
        val items = listOf(
            HistoryEventKind.File(id = null, name = null),
            HistoryEventKind.Transfer(transferId = null, fileId = null, name = null),
        ).mapIndexed { index, kind -> HistoryItem(HistoryEventId(index + 1L), "2026-09-09T15:25:32", kind) }
        setHistoryScreen(history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))

        compose.onAllNodesWithText("No title").assertCountEquals(2)
        compose.onNodeWithText("Shared with you").assertIsDisplayed()
        compose.onNodeWithText("Transfer completed").assertIsDisplayed()
    }

    @Test
    fun eventsShowSharerAndSizeWhenPresent() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val kinds = listOf(
                HistoryEventKind.File(
                    HistoryFileId(1L),
                    "shared.mkv",
                    sharedBy = "alice",
                    fileSizeBytes = 1_500_000_000L,
                ),
                HistoryEventKind.Transfer(
                    null,
                    HistoryFileId(2L),
                    "movie.mkv",
                    transferSizeBytes = 3_100_000_000L,
                ),
                HistoryEventKind.Notice(
                    HistoryNoticeType.Upload,
                    "clip.mp4",
                    HistoryFileId(3L),
                    fileSizeBytes = 42_000_000L,
                ),
                HistoryEventKind.Notice(HistoryNoticeType.RssFileDeleted, "old.mkv", fileSizeBytes = 850_000_000L),
            )
            val items = kinds.mapIndexed { index, kind ->
                HistoryItem(HistoryEventId(index + 1L), "2026-09-09T15:25:32", kind)
            }
            setHistoryScreen(history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))

            listOf(
                Triple("shared.mkv", "Shared by alice", "1.5 GB"),
                Triple("movie.mkv", "Transfer completed", "3.1 GB"),
                Triple("clip.mp4", "Uploaded", "42 MB"),
                Triple("old.mkv", "Deleted to free space", "850 MB"),
            ).forEach { (title, kind, size) ->
                compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToNode(hasText(title))
                compose.awaitText(size, substring = true)
                compose.onNodeWithText(title).assertIsDisplayed()
                compose.onNodeWithText(kind, useUnmergedTree = true).assertIsDisplayed()
                compose.onNodeWithText(size, useUnmergedTree = true).assertIsDisplayed()
            }
            compose.onAllNodesWithText("Shared with you", substring = true, useUnmergedTree = true).assertCountEquals(0)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun missingBlankAndNegativeSharerOrSizeOmitThoseSegments() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val kinds = listOf(
                HistoryEventKind.File(HistoryFileId(1L), "shared.mkv", sharedBy = " ", fileSizeBytes = -1L),
                HistoryEventKind.Transfer(null, HistoryFileId(2L), "transfer.mkv", transferSizeBytes = -100L),
                HistoryEventKind.Notice(
                    HistoryNoticeType.Upload,
                    "upload.mp4",
                    HistoryFileId(3L),
                    fileSizeBytes = null,
                ),
                HistoryEventKind.Notice(HistoryNoticeType.RssFileDeleted, "rss.mkv", fileSizeBytes = -5L),
            )
            val items = kinds.mapIndexed { index, kind ->
                HistoryItem(HistoryEventId(index + 1L), "2026-09-09T15:25:32", kind)
            }
            setHistoryScreen(history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))

            listOf(
                "shared.mkv" to "Shared with you",
                "transfer.mkv" to "Transfer completed",
                "upload.mp4" to "Uploaded",
                "rss.mkv" to "Deleted to free space",
            ).forEach { (title, kind) ->
                compose.onNodeWithTag(MOBILE_HISTORY_LIST_TAG).performScrollToNode(hasText(title))
                compose.awaitText(kind, substring = true)
                compose.onNodeWithText(kind, useUnmergedTree = true).assertIsDisplayed()
            }
            compose.onAllNodesWithText("Shared by", substring = true, useUnmergedTree = true).assertCountEquals(0)
            listOf("GB", "MB", "kB", " B").forEach { unit ->
                compose.onAllNodesWithText(unit, substring = true, useUnmergedTree = true).assertCountEquals(0)
            }
            compose.onAllNodesWithText(" · ", substring = true, useUnmergedTree = true).assertCountEquals(0)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun historyRowSizesFollowConfigurationLocale() {
        val previous = Locale.getDefault()
        val previousZone = TimeZone.getDefault()
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val item = HistoryItem(
                HistoryEventId(1L),
                "2026-09-09T15:25:32",
                HistoryEventKind.File(HistoryFileId(1L), "shared.mkv", fileSizeBytes = 1_500_000_000L),
            )
            val history = historyState(HistoryContent.Ready(listOf(item), HistoryPaging.Complete))
            compose.setBuiltContent {
                val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.GERMANY) }
                CompositionLocalProvider(LocalConfiguration provides config) {
                    PutioTheme {
                        MobileHistoryScreen(historyState = history, onHistoryEvent = {}, today = TODAY)
                    }
                }
            }
            compose.awaitText("1,5 GB", substring = true)
            compose.onNodeWithText("1,5 GB", useUnmergedTree = true).assertIsDisplayed()
            compose.onAllNodesWithText("1.5 GB", substring = true, useUnmergedTree = true).assertCountEquals(0)
        } finally {
            Locale.setDefault(previous)
            TimeZone.setDefault(previousZone)
        }
    }

    private fun setHistoryScreen(
        history: HistoryState,
        actions: MobileSearchHistoryActions = MobileSearchHistoryActions(),
    ) {
        compose.setBuiltContent {
            PutioTheme {
                MobileHistoryScreen(historyState = history, onHistoryEvent = actions.onHistoryEvent, today = TODAY)
            }
        }
        val rows = (history.content as? HistoryContent.Ready)?.items.orEmpty()
        if (rows.isNotEmpty()) compose.awaitText(":", substring = true)
    }

    private fun setScreen(
        search: SearchState = searchState(SearchContent.Idle),
        actions: MobileSearchHistoryActions = MobileSearchHistoryActions(),
        folderNames: Map<FilesItemId, String> = emptyMap(),
    ) {
        compose.setBuiltContent {
            PutioTheme {
                MobileSearchScreen(
                    searchState = search,
                    recentSearchFailure = null,
                    onSearchResult = actions.onResult,
                    onSearchNextPage = actions.onNextPage,
                    onSearchRetry = {},
                    onRecentSearch = actions.onRecentSearch,
                    onRecentEdit = actions.onRecentEdit,
                    onRecentRetry = actions.onRecentRetry,
                    onFilterSelected = actions.onFilterSelected,
                    folderNames = folderNames,
                )
            }
        }
    }

    private fun searchState(
        content: SearchContent,
        recentTerms: List<SearchTerm> = emptyList(),
    ) = searchState("", content, recentTerms, 1L)

    private fun fileItem() =
        FilesItem(
            id = FilesItemId(7L),
            parentId = FilesItemId(0L),
            name = "movie.mkv",
            type = PutioFileType.VIDEO,
            sizeBytes = 1_024L,
            createdAt = "2026-08-30T10:00:00Z",
        )

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 10, 25)
    }
}
