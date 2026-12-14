package io.putdotio.android

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.auth.MobileAccount
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.design.PutioTheme
import io.putdotio.android.files.FilesContent
import io.putdotio.android.files.FilesCursor
import io.putdotio.android.files.FilesFolder
import io.putdotio.android.files.FilesFolderState
import io.putdotio.android.files.FilesPaging
import io.putdotio.android.files.filesBrowserState
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.history.HistoryContent
import io.putdotio.android.history.historyState
import io.putdotio.android.search.FakeRecentSearchStore
import io.putdotio.android.search.MOBILE_SEARCH_FIELD_TAG
import io.putdotio.android.search.SearchController
import io.putdotio.android.search.SearchFilter
import io.putdotio.android.search.SearchPage
import io.putdotio.android.search.SearchRepository
import io.putdotio.android.search.SearchScope
import io.putdotio.android.search.SearchTerm
import io.putdotio.android.transfers.TransfersContent
import io.putdotio.android.transfers.transfersState
import io.putdotio.sdk.files.PutioFileType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobileSearchRecoveryProofTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun showAllKeepsTheSearchAndRevealsTheFolder() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("putio.search.enabled") == "true")
        val scope = SearchScope(FilesItemId(42), "Archive")
        SearchController(FolderSearch, FakeRecentSearchStore(), CoroutineScope(Dispatchers.Main)).use { controller ->
            showSearch(controller)
            compose.onNodeWithTag(MOBILE_FILES_SEARCH_TAG).performClick()
            val editor = compose.onNodeWithTag(MOBILE_SEARCH_FIELD_TAG)
            editor.performTextInput("Movies")
            compose.onNodeWithText("Videos").performScrollTo().performClick()
            awaitText("No matching videos")
            compose.onNodeWithText("Videos").assertIsSelected()
            val action = compose.onNodeWithText("Show all results")
            action.performScrollTo().assertIsDisplayed()
            accessibilityProofScreenshot("filtered")
            action.performTouchInput { click() }
            awaitText("Movies archive")
            compose.onNodeWithText("All").assertIsSelected().assertIsDisplayed()
            editor.assertTextContains("Movies")
            assertEquals(scope, controller.scope)
            assertEquals(SearchFilter.All, controller.filter)
            accessibilityProofScreenshot("all")
        }
    }

    private fun showSearch(controller: SearchController) {
        val archive = FilesFolderState(
            FilesFolder(FilesItemId(42), "Archive"),
            FilesContent.Ready(listOf(FolderSearch.folder), FilesPaging.Complete),
        )
        val files = filesBrowserState(listOf(accessibilityFiles().current, archive), 2)
        val playerFactory = ShellProofPlayerFactory(null)
        compose.setContent {
            val search by controller.state.collectAsState()
            PutioTheme {
                Surface(Modifier.fillMaxSize()) {
                    MobileShell(
                        filesStates = rememberUpdatedState(files),
                        accountSettingsState = accessibilitySettings(),
                        appConfigState = accessibilityAppConfig(),
                        searchHistoryState = MobileSearchHistoryState(
                            search,
                            historyState(HistoryContent.Disabled), null,
                        ),
                        searchHistoryActions = MobileSearchHistoryActions(
                            onScopeChanged = { controller.scope = it },
                            onQueryChanged = { controller.updateQuery(it) },
                            onFilterSelected = { controller.filter = it },
                        ),
                        transfersStates = rememberUpdatedState(transfersState(TransfersContent.Empty)),
                        transfersSessionId = MobileAuthSessionId(147),
                        account = MobileAccount(147, "Search proof", "proof@example.invalid"),
                        playbackRepository = NoShellProofPlayback,
                        playbackPlayerFactory = playerFactory,
                        sessionId = MobileAuthSessionId(147),
                        onFilesEvent = { true },
                        onAccountSettingsEvent = { error("Unexpected settings mutation") },
                        onPlaybackAuthenticationRequired = { error("Unexpected authentication request") },
                        onSignOut = { error("Unexpected sign out") },
                    )
                }
            }
        }
    }

    private fun awaitText(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private object FolderSearch : SearchRepository {
        val folder = FilesItem(
            FilesItemId(70), FilesItemId(42), "Movies archive", PutioFileType.FOLDER, 0, "2026-09-08T12:00:00Z",
        )

        override suspend fun search(term: SearchTerm): PutioResult<SearchPage> {
            check(term.value == "Movies in:42")
            return PutioResult.Success(SearchPage(listOf(folder), null, 1))
        }

        override suspend fun loadNextPage(cursor: FilesCursor): PutioResult<SearchPage> = error("Unexpected page")
    }
}
