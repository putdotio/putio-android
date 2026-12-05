package io.putdotio.android

import androidx.compose.ui.test.assertCountEquals
import io.putdotio.android.tv.setTvContent
import io.putdotio.android.tv.pressCenter
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import io.putdotio.android.search.SearchContent
import io.putdotio.android.search.SearchTerm
import io.putdotio.android.tv.TvDestination
import io.putdotio.android.tv.TvLinkRoute
import io.putdotio.android.tv.TvLinkScreen
import io.putdotio.android.tv.auth.TvAuthState
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import io.putdotio.android.tv.TvOfflineScreen
import io.putdotio.android.tv.search.TV_SEARCH_FIELD_TAG
import io.putdotio.android.tv.search.TvRecentSearchActions
import io.putdotio.android.tv.search.TvSearchActions
import io.putdotio.android.tv.search.TvSearchScreen
import io.putdotio.android.tv.search.tvSearchDetail
import io.putdotio.android.tv.search.tvSearchResults
import androidx.compose.ui.test.onNodeWithTag
import io.putdotio.android.history.HistoryClearing
import io.putdotio.android.history.HistoryContent
import io.putdotio.android.history.HistoryEvent
import io.putdotio.android.history.HistoryEventId
import io.putdotio.android.history.HistoryEventKind
import io.putdotio.android.history.HistoryFileId
import io.putdotio.android.history.HistoryItem
import io.putdotio.android.history.HistoryPaging
import io.putdotio.android.tv.history.TvHistoryScreen
import io.putdotio.android.tv.history.TV_HISTORY_CLEAR_PICK
import io.putdotio.android.tv.TvPickedRow
import io.putdotio.android.account.InactiveAccountNotice
import io.putdotio.android.tv.TvShell
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.auth.TvLinkPhase
import io.putdotio.android.tv.auth.TvLinkStop
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.putdotio.android.search.searchState
import io.putdotio.android.history.historyState
import io.putdotio.android.history.HistoryController
import io.putdotio.android.history.HistoryPage
import io.putdotio.android.history.HistoryRepository
import io.putdotio.android.design.LocalBuildDispatcher
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-television")
class TvShellTest {

    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun linkScreenShowsBothWaysInWithNewCodeFocused() {
        var sessionExpired by mutableStateOf(false)
        compose.setTvContent {
            TvLinkScreen(
                phase = TvLinkPhase.AwaitingLink("GIQTKN"),
                sessionExpired = sessionExpired,
                onRequestNewCode = {},
            )
        }

        compose.onNodeWithText("Sign in to put.io").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("put.io").assertCountEquals(0)
        compose.onNodeWithText("With your phone").assertIsDisplayed()
        compose.onNodeWithText("Scan with your camera and approve.").assertIsDisplayed()
        compose.onNodeWithText("In a browser").assertIsDisplayed()
        compose.onNodeWithText("Go to put.io/link and enter").assertIsDisplayed()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()
        compose.onNodeWithText("Get a new code").assertIsFocused()
        compose.onNodeWithText("This code expired.").assertDoesNotExist()
        compose.onNodeWithText("Your session expired. Sign in again to continue.").assertDoesNotExist()

        compose.runOnIdle { sessionExpired = true }
        compose.onNodeWithText("Welcome back!").assertIsDisplayed()
        compose.onNodeWithText("Your session expired. Sign in again to continue.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()
    }

    @Test
    fun shownCodeSaysItIsWaitingAndNotesALostConnectionWithoutDroppingTheCode() {
        var offline by mutableStateOf(false)
        compose.setTvContent {
            TvLinkScreen(
                phase = TvLinkPhase.AwaitingLink("GIQTKN"),
                sessionExpired = false,
                onRequestNewCode = {},
                offline = offline,
            )
        }

        compose.onNodeWithText("Waiting for authentication…").assertIsDisplayed()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText("No connection").assertDoesNotExist()

        compose.runOnIdle { offline = true }
        compose.onNodeWithText("No connection").assertIsDisplayed()
        compose.onNodeWithText("Waiting for authentication…").assertDoesNotExist()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()
        compose.onNodeWithText("Get a new code").assertIsFocused()

        compose.runOnIdle { offline = false }
        compose.onNodeWithText("Waiting for authentication…").assertIsDisplayed()
        compose.onNodeWithText("No connection").assertDoesNotExist()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()
    }

    @Test
    fun linkRouteNotesTheSystemNetworkDroppingAndReturning() {
        val connectivity = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ConnectivityManager::class.java)
        val network = requireNotNull(connectivity.activeNetwork)
        val validated = ShadowNetworkCapabilities.newInstance().also {
            shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowOf(connectivity).setNetworkCapabilities(network, validated)
        compose.setTvContent {
            TvLinkRoute(
                linking = TvAuthState.Linking(TvLinkPhase.AwaitingLink("GIQTKN")),
                onRequestNewCode = {},
                onTryAgain = {},
            )
        }
        compose.onNodeWithText("Waiting for authentication…").assertIsDisplayed()

        compose.runOnIdle { shadowOf(connectivity).networkCallbacks.forEach { it.onLost(network) } }
        compose.onNodeWithText("No connection").assertIsDisplayed()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()

        compose.runOnIdle {
            shadowOf(connectivity).networkCallbacks.forEach { it.onCapabilitiesChanged(network, validated) }
        }
        compose.onNodeWithText("Waiting for authentication…").assertIsDisplayed()
        compose.onNodeWithText("No connection").assertDoesNotExist()
    }

    @Test
    fun expiredCodeStaysOnScreenUnderTheNoticeAndOffersANewOne() {
        var requests = 0
        compose.setTvContent {
            TvLinkScreen(
                phase = TvLinkPhase.Stopped(TvLinkStop.CodeExpired, code = "GIQTKN"),
                sessionExpired = false,
                onRequestNewCode = { requests += 1 },
            )
        }

        compose.onNodeWithText("This code expired.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Activation code GIQTKN").assertIsDisplayed()
        compose.onNodeWithText("Get a new code").assertIsFocused().performKeyInput { pressCenter() }
        assertEquals(1, requests)
    }

    @Test
    fun unreadableStoredSessionFocusesTryAgainAndOffersANewCodeBesideIt() {
        var tries = 0
        var requests = 0
        compose.setTvContent {
            TvLinkScreen(
                phase = TvLinkPhase.Stopped(TvLinkStop.SessionUnreadable),
                sessionExpired = false,
                onRequestNewCode = { requests += 1 },
                onTryAgain = { tries += 1 },
            )
        }

        compose.onNodeWithText("Secure storage is unavailable on this device, so the sign-in can’t be kept.")
            .assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsFocused().performKeyInput { pressCenter() }
        assertEquals(1, tries)
        assertEquals(0, requests)

        compose.onNodeWithText("Try again").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Get a new code").assertIsFocused().performKeyInput { pressCenter() }
        assertEquals(1, tries)
        assertEquals(1, requests)
    }

    @Test
    fun storageThatCannotKeepAFreshSignInOffersOnlyANewCode() {
        compose.setTvContent {
            TvLinkScreen(
                phase = TvLinkPhase.Stopped(TvLinkStop.StorageUnavailable),
                sessionExpired = false,
                onRequestNewCode = {},
                onTryAgain = {},
            )
        }

        compose.onNodeWithText("Secure storage is unavailable on this device, so the sign-in can’t be kept.")
            .assertIsDisplayed()
        compose.onAllNodesWithText("Try again").assertCountEquals(0)
        compose.onNodeWithText("Get a new code").assertIsFocused()
    }

    @Test
    fun offlineStartSaysTheSignInIsSavedAndTriesNowOnRequest() {
        var tries = 0
        compose.setTvContent { TvOfflineScreen(onTryNow = { tries += 1 }) }

        compose.onNodeWithText("Can’t connect to put.io").assertIsDisplayed()
        compose.onNodeWithText("Your sign-in is saved. The app tries again on its own when the network is back.")
            .assertIsDisplayed()
        compose.onNodeWithText("Try now").assertIsFocused().performKeyInput { pressCenter() }
        assertEquals(1, tries)
    }

    @Test
    fun inactiveAccountNoticeShowsAboveEveryPaneWithoutTakingFocusOrBack() {
        val zone = java.time.ZoneId.systemDefault()
        val deletion = java.time.LocalDate.now(zone).plusDays(14).atTime(12, 0).atZone(zone).toInstant()
        compose.setTvContent {
            TvShell(
                account = TvAccount(
                    userId = 1,
                    username = "user",
                    email = "user@example.com",
                    inactiveNotice = InactiveAccountNotice.Deactivated(deletion),
                ),
                onSignOut = {},
            )
        }
        compose.onNodeWithText("Your account has been deactivated 😢").assertIsDisplayed()
        compose.onNodeWithText("Your files are still here, but they are scheduled to be deleted in 14 days.")
            .assertIsDisplayed()
        compose.onAllNodesWithText("app.put.io", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Keep a good thing going!").assertDoesNotExist()

        compose.openTab(TvDestination.Files)
        compose.onNodeWithText("Your files will show up here.").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionUp)
        }
        compose.onTab("Files").assertIsFocused().performKeyInput {
            repeat(3) { pressKey(Key.DirectionRight) }
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithText("Sign out").assertIsFocused()
        compose.onNodeWithText("Your account has been deactivated 😢").assertIsDisplayed()

        compose.pressBack()
        compose.onTab("Account").assertIsFocused()
        compose.pressBack()
        compose.onTab("Home").assertIsFocused().assertIsSelected()
        compose.onNodeWithText("Your account has been deactivated 😢").assertIsDisplayed()
    }

    @Test
    fun familyMemberIsToldThePlanExpiredWithoutADeletionCountdown() {
        compose.setTvContent {
            TvShell(
                account = TvAccount(
                    userId = 1,
                    username = "user",
                    email = "user@example.com",
                    inactiveNotice = InactiveAccountNotice.FamilyPlanExpired,
                ),
                onSignOut = {},
            )
        }
        compose.onNodeWithText("Your family plan is no longer active.").assertIsDisplayed()
        compose.onNodeWithText("Your account has been deactivated", substring = true).assertDoesNotExist()
        compose.onNodeWithText("to be deleted in", substring = true).assertDoesNotExist()
    }

    @Test
    fun noConnectionBannerShowsUnderTheTabBarOnEveryPaneWithoutTakingFocus() {
        var offline by mutableStateOf(true)
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                offline = offline,
            )
        }
        compose.onNodeWithText("No connection").assertIsDisplayed()

        compose.openTab(TvDestination.Files)
        compose.onNodeWithText("Your files will show up here.").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionUp)
        }
        compose.onTab("Files").assertIsFocused()
        compose.onNodeWithText("No connection").assertIsDisplayed()

        offline = false
        compose.onNodeWithText("No connection").assertDoesNotExist()
    }

    @Test
    fun shellOpensOnHomeAndATabSelectsWhenItTakesFocus() {
        compose.setTvContent {
            TvShell(account = TvAccount(userId = 1, username = "user", email = "user@example.com"), onSignOut = {})
        }

        compose.onNodeWithContentDescription("put.io").assertIsDisplayed()
        listOf("Home", "Files", "Search", "History", "Account").forEach { compose.onTab(it).assertIsDisplayed() }
        compose.onTab("Home").assertIsFocused().assertIsSelected()
        compose.onNodeWithText("Continue playing and pinned files will show up here.").assertIsDisplayed()

        compose.onTab("Home").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onTab("Files").assertIsFocused().assertIsSelected()
        compose.onTab("Home").assertIsNotSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsDisplayed()

        compose.onTab("Files").performKeyInput { repeat(3) { pressKey(Key.DirectionRight) } }
        compose.onTab("Account").assertIsFocused().assertIsSelected()
        compose.onNodeWithText("Signed in as user").assertIsDisplayed()
        compose.onTab("Account").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Sign out").assertIsFocused()
    }

    @Test
    fun withHomeHiddenTheShellOpensOnFilesAndBackInTheTabBarReturnsThere() {
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                showHome = false,
            )
        }

        compose.onAllNodesWithText("Home").assertCountEquals(0)
        compose.onTab("Files").assertIsSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsDisplayed()

        compose.onNodeWithText("Your files will show up here.").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onTab("Files").performKeyInput { repeat(3) { pressKey(Key.DirectionRight) } }
        compose.onTab("Account").assertIsFocused().assertIsSelected()
        compose.pressBack()
        compose.onTab("Files").assertIsFocused().assertIsSelected()
    }

    @Test
    fun aHomeRequestWhileHomeIsHiddenStaysOnFiles() {
        var requested by mutableStateOf<TvDestination?>(null)
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                showHome = false,
                requestedDestination = requested,
                onDestinationRequestHandled = { requested = null },
            )
        }
        compose.onNodeWithText("Your files will show up here.").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onTab("Files").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onTab("Search").assertIsSelected()

        requested = TvDestination.Home
        compose.waitForIdle()

        compose.onTab("Files").assertIsSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsDisplayed()
        compose.pressBack()
        compose.onTab("Files").assertIsFocused()
    }

    @Test
    fun historyOffHidesItsTabAndLeavesAnOpenHistoryPaneForFiles() {
        var showHistory by mutableStateOf(true)
        var requested by mutableStateOf<TvDestination?>(null)
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                showHistory = showHistory,
                requestedDestination = requested,
                onDestinationRequestHandled = { requested = null },
            )
        }
        compose.openTab(TvDestination.History)

        showHistory = false
        compose.waitForIdle()

        compose.onTab("History").assertDoesNotExist()
        compose.onTab("Files").assertIsSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionUp)
        }
        compose.onTab("Files").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onTab("Home").assertIsSelected()
        requested = TvDestination.History
        compose.waitForIdle()

        compose.onTab("Files").assertIsSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsDisplayed()
    }

    @Test
    fun historyOffWhileItsTabHasFocusMovesFocusToTheFilesTab() {
        var showHistory by mutableStateOf(true)
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                showHistory = showHistory,
            )
        }
        compose.onTab("Home").performKeyInput { repeat(3) { pressKey(Key.DirectionRight) } }
        compose.onTab("History").assertIsFocused().assertIsSelected()

        showHistory = false
        compose.waitForIdle()

        compose.onTab("History").assertDoesNotExist()
        compose.onTab("Files").assertIsFocused().assertIsSelected()
    }

    @Test
    fun searchTabEntersOnTheFieldAndAResultRequestMovesFocusIntoFiles() {
        val search = searchState(
            query = "",
            content = SearchContent.Idle,
            recentTerms = listOf(SearchTerm("tears")),
            nextRequestValue = 5L,
        )
        val actions = TvSearchActions(
            onQueryChanged = {}, onSubmit = {}, onResult = {}, onNextPage = {}, onRetry = {},
            recent = TvRecentSearchActions(onSearch = {}, onEdit = {}, onRetry = {}),
        )
        var requested by mutableStateOf<TvDestination?>(null)
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                searchPane = { paneFocus ->
                    TvSearchScreen(
                        state = search,
                        actions = actions,
                        results = tvSearchResults(),
                        detail = tvSearchDetail(),
                        modifier = Modifier.focusRequester(paneFocus),
                    )
                },
                requestedDestination = requested,
                onDestinationRequestHandled = { requested = null },
            )
        }
        compose.openTab(TvDestination.Search)
        compose.onNodeWithTag(TV_SEARCH_FIELD_TAG).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithContentDescription("Search again for tears").assertIsFocused()

        compose.runOnIdle { requested = TvDestination.Files }
        compose.onTab("Files").assertIsSelected()
        compose.onNodeWithText("Your files will show up here.").assertIsFocused()
        compose.runOnIdle { assertEquals(null, requested) }
    }

    @Test
    fun historyTabEntersOnTheFirstRowAndUpFromItReachesTheTabBar() {
        val history = historyState(
            HistoryContent.Ready(
                listOf(
                    HistoryItem(
                        HistoryEventId(1),
                        "2026-09-10T10:00:00",
                        HistoryEventKind.File(HistoryFileId(5), "Northbound.mp4"),
                    ),
                ),
                HistoryPaging.Complete,
            ),
        )
        val events = mutableListOf<HistoryEvent>()
        compose.setTvContent {
            TvShell(
                account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                onSignOut = {},
                historyPane = { paneFocus ->
                    TvHistoryScreen(
                        state = history,
                        onEvent = {
                            if (it != HistoryEvent.Refresh) events += it
                            true
                        },
                        modifier = Modifier.focusRequester(paneFocus),
                    )
                },
            )
        }
        compose.openTab(TvDestination.History)
        compose.onNodeWithContentDescription("Open Northbound.mp4").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionUp)
            pressKey(Key.DirectionUp)
        }
        compose.onTab("History").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNode(hasText("Clear history") and hasClickAction()).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithContentDescription("Open Northbound.mp4").assertIsFocused().performKeyInput { pressCenter() }
        assertEquals(listOf<HistoryEvent>(HistoryEvent.OpenFile(HistoryFileId(5))), events)
    }

    @Test
    fun historyEnteredWhileItsListBuildsFocusesTheFirstRowOnceBuilt() {
        val history = historyState(
            HistoryContent.Ready(
                listOf(
                    HistoryItem(
                        HistoryEventId(1),
                        "2026-09-10T10:00:00",
                        HistoryEventKind.File(HistoryFileId(5), "Northbound.mp4"),
                    ),
                ),
                HistoryPaging.Complete,
            ),
        )
        val build = StandardTestDispatcher()
        compose.setTvContent {
            CompositionLocalProvider(LocalBuildDispatcher provides build) {
                TvShell(
                    account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                    onSignOut = {},
                    historyPane = { paneFocus ->
                        TvHistoryScreen(
                            state = history,
                            onEvent = { true },
                            modifier = Modifier.focusRequester(paneFocus),
                        )
                    },
                )
            }
        }
        compose.openTab(TvDestination.History)
        compose.runOnIdle { build.scheduler.advanceUntilIdle() }
        compose.onNodeWithContentDescription("Open Northbound.mp4").assertIsFocused()
    }

    @Test
    fun aDialogClosedWhileHistoryBuildsReturnsToTheSavedClearHistoryFocus() {
        val items = listOf(historyEvent(1, "Northbound.mp4"))
        var history by mutableStateOf(historyState(HistoryContent.Ready(items, HistoryPaging.Complete)))
        val pickedRow = TvPickedRow().apply { pick(TV_HISTORY_CLEAR_PICK) }
        val build = StandardTestDispatcher()
        compose.setTvContent {
            CompositionLocalProvider(LocalBuildDispatcher provides build) {
                TvShell(
                    account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                    onSignOut = {},
                    historyPane = { paneFocus ->
                        TvHistoryScreen(
                            state = history,
                            onEvent = { true },
                            modifier = Modifier.focusRequester(paneFocus),
                            pickedRow = pickedRow,
                        )
                    },
                )
            }
        }
        compose.openTab(TvDestination.History)
        compose.runOnIdle {
            history = historyState(
                HistoryContent.Ready(items, HistoryPaging.Complete),
                HistoryClearing.AwaitingConfirmation,
            )
        }
        compose.onNodeWithText("Clear history?").assertIsDisplayed()
        compose.runOnIdle { history = historyState(HistoryContent.Ready(items, HistoryPaging.Complete)) }
        compose.waitForIdle()

        compose.runOnIdle { build.scheduler.advanceUntilIdle() }
        compose.onNode(hasText("Clear history") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun historyShownAgainListsNewEventsAndKeepsTheFocusedRow() {
        var events = listOf(historyEvent(2, "Northbound.mp4"), historyEvent(1, "Low Tide.mp4"))
        var gate: CompletableDeferred<Unit>? = null
        val repository = object : HistoryRepository {
            override suspend fun load(before: HistoryEventId?): PutioResult<HistoryPage> {
                gate?.await()
                return PutioResult.Success(HistoryPage(if (before == null) events else emptyList(), hasMore = false))
            }

            override suspend fun clear() = error("No clear expected")
        }
        val clock = TestTimeSource()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = HistoryController(repository, historyEnabled = true, parentScope = scope, clock = clock)
        try {
            compose.setTvContent {
                val state by controller.state.collectAsState()
                TvShell(
                    account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                    onSignOut = {},
                    historyPane = { paneFocus ->
                        TvHistoryScreen(
                            state = state,
                            onEvent = controller::dispatch,
                            modifier = Modifier.focusRequester(paneFocus),
                        )
                    },
                )
            }
            compose.openTab(TvDestination.History)
            compose.onNodeWithContentDescription("Open Northbound.mp4").assertIsFocused().performKeyInput {
                repeat(2) { pressKey(Key.DirectionUp) }
            }
            val refreshed = CompletableDeferred<Unit>().also { gate = it }
            events = listOf(historyEvent(3, "Paper Satellites.mp4")) + events
            clock += 2.minutes
            compose.onTab("History").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.onTab("Search").assertIsSelected().performKeyInput { pressKey(Key.DirectionRight) }
            compose.onTab("History").assertIsSelected().performKeyInput { pressKey(Key.DirectionDown) }
            compose.onNodeWithContentDescription("Open Northbound.mp4").assertIsFocused().performKeyInput {
                pressKey(Key.DirectionDown)
            }
            compose.onNodeWithContentDescription("Open Low Tide.mp4").assertIsFocused()

            compose.runOnIdle { refreshed.complete(Unit) }

            compose.onNodeWithContentDescription("Open Paper Satellites.mp4").assertExists()
            compose.onNodeWithContentDescription("Open Low Tide.mp4").assertIsFocused()
        } finally {
            controller.close()
            scope.cancel()
        }
    }

    private fun historyEvent(id: Long, name: String) =
        HistoryItem(HistoryEventId(id), "2026-09-10T10:00:00", HistoryEventKind.File(HistoryFileId(id + 10), name))
}
