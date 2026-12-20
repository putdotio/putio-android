package io.putdotio.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler

import android.content.Context
import android.text.format.Formatter
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.auth.MobileAccount
import io.putdotio.android.AccountStorage
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.design.PutioTheme
import io.putdotio.android.files.FilesSort
import io.putdotio.android.settings.AccountSettingsChange
import io.putdotio.android.settings.AppDiagnostics
import io.putdotio.android.settings.AccountSettingsContent
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.settings.AccountSettingsFailure
import io.putdotio.android.settings.AccountSettingsKey
import io.putdotio.android.settings.AccountSettingsMutation
import io.putdotio.android.settings.AccountSettingsRequestId
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.settings.DefaultAccountSettingsPreferences
import io.putdotio.android.settings.DefaultAndroidAppConfigPreferences
import io.putdotio.android.settings.TunnelRouteOption
import io.putdotio.android.settings.TunnelRouteName
import io.putdotio.android.settings.AccountSettingsRepositoryResult
import io.putdotio.android.settings.AndroidAppConfigChange
import io.putdotio.android.settings.AndroidAppConfigContent
import io.putdotio.android.settings.AndroidAppConfigEvent
import io.putdotio.android.PutioFailure
import io.putdotio.android.settings.AndroidAppConfigMutation
import io.putdotio.android.settings.AndroidAppConfigReducer
import io.putdotio.android.settings.AndroidAppConfigRequestId
import io.putdotio.android.settings.AndroidAppConfigState
import io.putdotio.android.settings.StreamingMethod
import io.putdotio.android.settings.accountSettingsState
import io.putdotio.android.settings.androidAppConfigState
import io.putdotio.android.settings.readyAccountSettingsState
import io.putdotio.android.settings.readyAndroidAppConfigState
import io.putdotio.sdk.errors.PutioConfigurationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.putdotio.android.account.MOBILE_ABOUT_COPIED_TAG
import io.putdotio.android.account.MOBILE_ABOUT_COPY_TAG
import io.putdotio.android.account.MOBILE_APP_INFO_TAG
import io.putdotio.android.account.MOBILE_ABOUT_ROW_TAG
import io.putdotio.android.account.MOBILE_ACCOUNT_AVATAR_FALLBACK_TAG
import io.putdotio.android.account.MOBILE_ACCOUNT_LIST_TAG
import io.putdotio.android.account.MOBILE_ACCOUNT_SIGN_OUT_TAG
import io.putdotio.android.account.MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG
import io.putdotio.android.account.MOBILE_DEFAULT_SORT_ROW_TAG
import io.putdotio.android.account.MOBILE_MANAGE_PUBLIC_LINKS_TAG
import io.putdotio.android.account.MOBILE_PRIVACY_CONTROLS_ROW_TAG
import io.putdotio.android.account.MOBILE_RESET_SORTS_ROW_TAG
import io.putdotio.android.account.MOBILE_TUNNEL_ROUTE_RETRY_TAG
import io.putdotio.android.account.MOBILE_TUNNEL_ROUTE_ROW_TAG
import io.putdotio.android.account.MOBILE_SIGN_OUT_DIALOG_TAG
import io.putdotio.android.account.MOBILE_SIGN_OUT_REMOVE_DOWNLOADS_TAG
import io.putdotio.android.account.MobileAccountLibrary
import io.putdotio.android.account.MobileAccountScreen
import io.putdotio.android.account.MobileAppInfoScreen
import io.putdotio.android.account.mobileAppDiagnostics
import io.putdotio.android.playback.playbackPreference
import io.putdotio.android.playback.confirmedStreamingMethod
import io.putdotio.android.trash.MOBILE_MANAGE_TRASH_TAG
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MobileAccountScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land")
    fun anExpandedWindowKeepsSettingsRowsToAReadableWidth() {
        compose.setAccountContent()

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_DEFAULT_SORT_ROW_TAG))
        val list = compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).getUnclippedBoundsInRoot()
        val row = compose.onNodeWithTag(MOBILE_DEFAULT_SORT_ROW_TAG).getUnclippedBoundsInRoot()
        assertTrue("The list still scrolls across the window: $list", list.right - list.left >= 1200.dp)
        assertTrue("Rows stop at a readable width: $row", row.right <= 640.dp)
    }

    @Test
    fun contactWithoutChatUsesEmailAndShowsTheAddressWithoutAMailApp() {
        var destination = ""
        val mail = object : UriHandler {
            override fun openUri(uri: String) {
                destination = uri
                throw IllegalArgumentException("No mail app")
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides mail) {
                PutioTheme {
                    MobileAccountScreen(
                        account = Account,
                        sessionId = SessionOne,
                        settingsState = readyAccountSettingsState(),
                        appConfigState = readyAndroidAppConfigState(),
                        onSettingsEvent = {},
                        onAppConfigEvent = {},
                        onSignOut = {},
                    )
                }
            }
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Contact us"))
        compose.onNodeWithText("Contact us").performClick()
        compose.onNodeWithText("support@put.io").assertIsDisplayed()
        assertEquals("mailto:support@put.io", destination)
    }

    @Test
    fun settingsSectionsSupportHeadingNavigation() {
        compose.setAccountContent()
        listOf("Library", "Files", "Playback", "Subtitles", "Privacy", "About").forEach { title ->
            compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText(title))
            compose.onNodeWithText(title).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        }
    }

    @Test
    fun accountIdentitySettingsAndSignOutAreAvailable() {
        var signedOut: Boolean? = null
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            events = events,
            options = AccountScreenOptions(onSignOut = { signedOut = it }),
        )

        compose.onNodeWithText("putio-user").assertIsDisplayed()
        compose.onNodeWithText("user@example.com").assertIsDisplayed()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedStorage =
            "${Formatter.formatShortFileSize(context, GIBIBYTE)} of " +
                "${Formatter.formatShortFileSize(context, 4 * GIBIBYTE)} used"
        compose.onNodeWithText(expectedStorage).assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.25f, 0f..1f))
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Show subtitles"))
        compose.onNodeWithText("Show subtitles").performClick()
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_ACCOUNT_SIGN_OUT_TAG))
        compose.onNodeWithTag(MOBILE_ACCOUNT_SIGN_OUT_TAG).performClick()
        compose.onNode(hasText("Sign out") and hasAnyAncestor(hasTestTag(MOBILE_SIGN_OUT_DIALOG_TAG))).performClick()

        assertEquals(
            listOf(
                AccountSettingsEvent.ChangeRequested(
                    AccountSettingsChange(AccountSettingsKey.ShowSubtitles, enabled = false),
                ),
            ),
            events,
        )
        assertEquals(false, signedOut)
    }

    @Test
    fun turningResumeOffAsksFirstAndCancelKeepsItOn() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(events = events)
        val resume = "Resume where you left off"
        val message = "This erases every saved playback position and played mark on your account, on all devices."

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText(resume))
        compose.onNodeWithText(resume).assertIsOn().performClick()
        compose.onNode(hasText("Turn off resume?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText(message) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithText(resume).assertIsOn()
        assertEquals(emptyList<AccountSettingsEvent>(), events)

        compose.onNodeWithText(resume).performClick()
        compose.onNode(hasText("Turn off") and hasAnyAncestor(isDialog())).performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(
            listOf(
                AccountSettingsEvent.ChangeRequested(
                    AccountSettingsChange(AccountSettingsKey.ResumePlayback, enabled = false),
                ),
            ),
            events,
        )
    }

    @Test
    fun thePlayedThresholdRowPicksFromARadioDialog() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(events = events)
        val row = "Mark as played after"

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText(row))
        compose.onNode(hasText(row) and hasText("90%")).assertIsDisplayed().performClick()
        compose.onNode(hasText("Default") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText("Any progress") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText("95%") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(
            listOf(AccountSettingsEvent.ChangeRequested(AccountSettingsChange.PlayedAfter(PlayedThreshold(95)))),
            events,
        )
    }

    @Test
    fun thePlayedThresholdRowHidesWhileResumeIsOff() {
        compose.setAccountContent(
            state = { readyAccountSettingsState(DefaultAccountSettingsPreferences.copy(resumePlayback = false)) },
        )
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Resume where you left off"))
        compose.onAllNodesWithText("Mark as played after").assertCountEquals(0)
    }

    @Test
    fun turningResumeOnSavesAtOnce() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = { readyAccountSettingsState(DefaultAccountSettingsPreferences.copy(resumePlayback = false)) },
            events = events,
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Resume where you left off"))
        compose.onNodeWithText("Resume where you left off").assertIsOff().performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(
            listOf(
                AccountSettingsEvent.ChangeRequested(
                    AccountSettingsChange(AccountSettingsKey.ResumePlayback, enabled = true),
                ),
            ),
            events,
        )
    }

    @Test
    fun quotaStatesWhatIsFreeWhenTheAccountShowsOptimisticUsage() {
        compose.setAccountContent(
            account = { Account.copy(storage = Account.storage.copy(showOptimisticUsage = true)) },
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.onNodeWithText(
            "${Formatter.formatShortFileSize(context, 3 * GIBIBYTE)} of " +
                "${Formatter.formatShortFileSize(context, 4 * GIBIBYTE)} free",
        ).assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.25f, 0f..1f))
    }

    @Test
    fun malformedHttpsAvatarUsesDeterministicFallback() {
        compose.setAccountContent(
            account = { Account.copy(avatarUrl = "https://example.com:invalid/avatar.png") },
        )

        compose.onNodeWithTag(
            MOBILE_ACCOUNT_AVATAR_FALLBACK_TAG,
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun avatarUrlPolicyAcceptsOnlyWellFormedHttpsUrls() {
        assertTrue("https://example.com/avatar.png".isSupportedAvatarUrl())
        listOf(
            "http://example.com/avatar.png",
            "https:///avatar.png",
            "https://user@example.com/avatar.png",
            "https://example.com:invalid/avatar.png",
            "https://example.com:/avatar.png",
            "https://example.com:0/avatar.png",
            "https://example.com:65536/avatar.png",
        ).forEach { url ->
            assertFalse("Expected avatar URL to be rejected: $url", url.isSupportedAvatarUrl())
        }
    }

    @Test
    fun quotaProgressClampsInvalidDiskValues() {
        var account by mutableStateOf(
            Account.copy(storage = AccountStorage(availableBytes = -1, sizeBytes = 0, usedBytes = 10)),
        )
        compose.setAccountContent(account = { account })

        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
        compose.runOnIdle {
            account = account.copy(storage = AccountStorage(availableBytes = 5, sizeBytes = 5, usedBytes = -1))
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
        compose.runOnIdle {
            account = account.copy(storage = AccountStorage(availableBytes = 0, sizeBytes = 5, usedBytes = 10))
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h240dp")
    fun compactAccountIdentityRemainsVisible() {
        compose.setAccountContent()

        compose.onNodeWithText("putio-user").assertIsDisplayed()
        compose.onNodeWithText("user@example.com").assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG).assertIsDisplayed()
    }

    @Test
    fun privacyControlsAreOneRowThatShowsTheirStateAndOpensThePage() {
        val events = mutableListOf<AccountSettingsEvent>()
        var opened = 0
        var state by mutableStateOf(readyAccountSettingsState())
        compose.setAccountContent(
            state = { state },
            events = events,
            options = AccountScreenOptions(pages = AccountPages(onPrivacyControls = { opened += 1 })),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_PRIVACY_CONTROLS_ROW_TAG))
        compose.onNodeWithTag(MOBILE_PRIVACY_CONTROLS_ROW_TAG)
            .assertTextContains("Privacy controls")
            .assertTextContains("Diagnostics on · Analytics off")
            .performClick()
        compose.onAllNodesWithText("Strictly necessary").assertCountEquals(0)
        compose.onAllNodesWithText("Diagnostics").assertCountEquals(0)
        compose.onAllNodesWithText("Product analytics").assertCountEquals(0)
        compose.runOnIdle {
            assertEquals(1, opened)
            assertTrue(events.isEmpty())
            state = readyAccountSettingsState(
                DefaultAccountSettingsPreferences.copy(diagnosticsEnabled = false, productAnalyticsEnabled = true),
            )
        }
        compose.onNodeWithTag(MOBILE_PRIVACY_CONTROLS_ROW_TAG)
            .assertTextContains("Diagnostics off · Analytics on")
    }

    @Test
    fun loadingAndFailuresRemainRecoverable() {
        val events = mutableListOf<AccountSettingsEvent>()
        var state by mutableStateOf(
            accountSettingsState(
                content = AccountSettingsContent.Loading(AccountSettingsRequestId(1L)),
                mutation = AccountSettingsMutation.Idle,
                nextRequestValue = 2L,
            ),
        )
        compose.setAccountContent(state = { state }, events = events)
        compose.onNodeWithText("Loading account settings").assertIsDisplayed()

        compose.runOnIdle {
            state =
                accountSettingsState(
                    content =
                        AccountSettingsContent.Failed(
                            AccountSettingsFailure.Putio(
                                PutioFailure.AccessDenied(PutioConfigurationException("restricted")),
                            ),
                        ),
                    mutation = AccountSettingsMutation.Idle,
                    nextRequestValue = 2L,
                )
        }
        compose.onNodeWithText("This app doesn’t have access to account settings.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()

        assertEquals(AccountSettingsEvent.RetryLoad, events.single())
    }

    @Test
    fun privacyControlsStayReachableWhenSettingsFailToLoad() {
        var opened = 0
        compose.setAccountContent(
            state = {
                accountSettingsState(
                    content = AccountSettingsContent.Failed(
                        AccountSettingsFailure.Putio(PutioFailure.Unexpected(IllegalStateException("offline"))),
                    ),
                    mutation = AccountSettingsMutation.Idle,
                    nextRequestValue = 2L,
                )
            },
            events = mutableListOf(),
            options = AccountScreenOptions(pages = AccountPages(onPrivacyControls = { opened += 1 })),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_PRIVACY_CONTROLS_ROW_TAG))
        compose.onNodeWithTag(MOBILE_PRIVACY_CONTROLS_ROW_TAG).performClick()
        compose.onAllNodesWithText("Keep account history").assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun authenticationLoadFailureHasNoRetryAction() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = {
                accountSettingsState(
                    content = AccountSettingsContent.Failed(ExpiredSessionFailure),
                    mutation = AccountSettingsMutation.Idle,
                    nextRequestValue = 2L,
                )
            },
            events = events,
        )

        compose.onNodeWithText("Your session expired. Sign in again.").assertIsDisplayed()
        compose.onAllNodesWithText("Try again").assertCountEquals(0)
        assertTrue(events.isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h240dp")
    fun recoverableMutationFailureStaysVisibleWithoutDisablingRows() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = { readyAccountSettingsState(mutation = failedChange(SubtitlesOff)) },
            events = events,
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Couldn’t save this setting"))
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertExists()
        compose.onNodeWithText("Couldn’t save this setting").assertIsDisplayed()
        compose.onNodeWithText("Show subtitles").assertIsEnabled().performClick()

        assertEquals(AccountSettingsEvent.ChangeRequested(SubtitlesOff), events.single())
    }

    @Test
    fun authoritativeMutationFailureDisablesRowsAndHidesRetry() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = { readyAccountSettingsState(mutation = failedChange(SubtitlesOff, ExpiredSessionFailure)) },
            events = events,
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Show subtitles"))
        compose.onNodeWithText("Show subtitles").assertIsNotEnabled()
        compose.onAllNodesWithText("Try again").assertCountEquals(0)
        assertTrue(events.isEmpty())
    }

    @Test
    fun refreshFailureUsesConfirmationCopyAndRetriesTheRefresh() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = {
                readyAccountSettingsState(
                    preferences = DefaultAccountSettingsPreferences.copy(showSubtitles = false),
                    mutation = failedChange(SubtitlesOff, operation = AccountSettingsMutation.Operation.Refresh),
                )
            },
            events = events,
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG)
            .performScrollToNode(hasText("Saved, but couldn’t confirm this setting"))
        compose.onNodeWithText("Saved, but couldn’t confirm this setting").assertIsDisplayed()
        compose.onAllNodesWithText("Couldn’t save this setting").assertCountEquals(0)
        compose.onNodeWithText("Try again").performClick()

        assertEquals(AccountSettingsEvent.RetryChange, events.single())
    }

    @Test
    fun trashConfirmationDoesNotSurviveASessionReplacement() {
        var sessionId by mutableStateOf(SessionOne)
        compose.setAccountContent(options = AccountScreenOptions(sessionId = { sessionId }))

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Move deleted files to trash"))
        compose.onNodeWithText("Move deleted files to trash").performClick()
        compose.onNodeWithText("Turn off trash?").assertIsDisplayed()

        compose.runOnIdle { sessionId = SessionTwo }

        compose.onAllNodesWithText("Turn off trash?").assertCountEquals(0)
    }

    @Test
    fun defaultSortUsesTheFilesSortMenuAndAppliesTheOrderAtOnce() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = {
                readyAccountSettingsState(
                    preferences = DefaultAccountSettingsPreferences.copy(defaultSort = FilesSort.NAME_ASCENDING),
                )
            },
            events = events,
        )
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_DEFAULT_SORT_ROW_TAG))
        compose.onNodeWithTag(MOBILE_DEFAULT_SORT_ROW_TAG).assertTextContains("Name, A to Z").performClick()
        listOf("Sort by", "Order", "Videos").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNode(hasText("Name") and isSelected()).assertIsDisplayed()
        compose.onNode(hasText("A to Z") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Z to A").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf<AccountSettingsEvent>(
                    AccountSettingsEvent.ChangeRequested(AccountSettingsChange.Sort(FilesSort.NAME_DESCENDING)),
                ),
                events,
            )
        }
        compose.onNodeWithText("Sort by").assertDoesNotExist()
    }

    @Test
    fun unknownDefaultSortIsShownAsNotSetAndFailedSortSavesRetryOnTheirRow() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = {
                readyAccountSettingsState(
                    mutation = failedChange(AccountSettingsChange.Sort(FilesSort.SIZE_DESCENDING)),
                )
            },
            events = events,
        )
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_DEFAULT_SORT_ROW_TAG))
        compose.onNodeWithTag(MOBILE_DEFAULT_SORT_ROW_TAG).assertTextContains("Not set")
        compose.onAllNodesWithText("Couldn’t save this setting").assertCountEquals(1)
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(listOf<AccountSettingsEvent>(AccountSettingsEvent.RetryChange), events) }
    }

    @Test
    fun resetAllSortSettingsSitsUnderDefaultSortAndAsksFirst() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(events = events)

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_RESET_SORTS_ROW_TAG))
        val sort = compose.onNodeWithTag(MOBILE_DEFAULT_SORT_ROW_TAG).getUnclippedBoundsInRoot()
        val reset = compose.onNodeWithTag(MOBILE_RESET_SORTS_ROW_TAG).getUnclippedBoundsInRoot()
        val trash = compose.onNodeWithText("Move deleted files to trash").getUnclippedBoundsInRoot()
        assertTrue("Reset sits under Default sort order: $sort, $reset", reset.top >= sort.bottom)
        assertTrue("The trash switch follows Reset: $reset, $trash", trash.top >= reset.bottom)

        compose.onNodeWithTag(MOBILE_RESET_SORTS_ROW_TAG).assertTextEquals("Reset all sort settings").performClick()
        compose.onNode(hasText("Reset all sort settings?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText("Every folder goes back to the default sort order.") and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(emptyList<AccountSettingsEvent>(), events)

        compose.onNodeWithTag(MOBILE_RESET_SORTS_ROW_TAG).performClick()
        compose.onNode(hasText("Reset") and hasAnyAncestor(isDialog())).performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(
            listOf<AccountSettingsEvent>(AccountSettingsEvent.ChangeRequested(AccountSettingsChange.ResetFolderSorts)),
            events,
        )
    }

    @Test
    fun aFailedSortResetRetriesOnItsRow() {
        val events = mutableListOf<AccountSettingsEvent>()
        compose.setAccountContent(
            state = { readyAccountSettingsState(mutation = failedChange(AccountSettingsChange.ResetFolderSorts)) },
            events = events,
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Try again"))
        compose.onAllNodesWithText("Couldn’t save this setting").assertCountEquals(1)
        val reset = compose.onNodeWithTag(MOBILE_RESET_SORTS_ROW_TAG).getUnclippedBoundsInRoot()
        val retry = compose.onNodeWithText("Try again").getUnclippedBoundsInRoot()
        assertTrue("Try again sits under the Reset row: $reset, $retry", retry.top >= reset.bottom)
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(listOf<AccountSettingsEvent>(AccountSettingsEvent.RetryChange), events) }
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MobileAccountPlaybackSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun playbackSettingsChooseMethodAndToggleAutoplayAndRotation() {
        val appConfigEvents = mutableListOf<AndroidAppConfigEvent>()
        compose.setAccountContent(
            options = AccountScreenOptions(onAppConfigEvent = appConfigEvents::add),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Playback method"))
        compose.onNodeWithText("Playback method").performClick()
        compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup),
            useUnmergedTree = true,
        ).assertExists()
        compose.onAllNodesWithText("Standard").assertCountEquals(2)
        compose.onNodeWithText("Direct play")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.Role,
                    androidx.compose.ui.semantics.Role.RadioButton,
                ),
            )
            .performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Autoplay next video"))
        compose.onNodeWithText("Autoplay next video").performClick()
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Rotate to landscape"))
        compose.onNodeWithText("Rotate to landscape").assertIsOn().performClick()

        assertEquals(
            listOf(
                AndroidAppConfigEvent.ChangeRequested(
                    AndroidAppConfigChange.PlaybackMethod(StreamingMethod.File),
                ),
                AndroidAppConfigEvent.ChangeRequested(
                    AndroidAppConfigChange.AutoplayNextVideo(enabled = true),
                ),
                AndroidAppConfigEvent.ChangeRequested(
                    AndroidAppConfigChange.RotateToLandscape(enabled = false),
                ),
            ),
            appConfigEvents,
        )
    }

    @Test
    fun playbackMethodAppliesOnTapAndAFailedSaveRevertsIt() {
        val appConfigEvents = mutableListOf<AndroidAppConfigEvent>()
        var appConfigState by mutableStateOf(readyAndroidAppConfigState())
        compose.setAccountContent(
            appConfigState = { appConfigState },
            options = AccountScreenOptions(
                onAppConfigEvent = { event ->
                    appConfigEvents += event
                    appConfigState = AndroidAppConfigReducer.reduce(appConfigState, event).state
                },
            ),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Playback method"))
        compose.onNodeWithText("Playback method").performClick()
        compose.onAllNodesWithText("Save").assertCountEquals(0)
        compose.onNode(hasText("Standard") and hasAnyAncestor(isDialog())).assertIsSelected().performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(emptyList<AndroidAppConfigEvent>(), appConfigEvents)

        compose.onNodeWithText("Playback method").performClick()
        compose.onNode(hasText("Direct play") and hasAnyAncestor(isDialog())).performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        assertEquals(
            listOf(AndroidAppConfigEvent.ChangeRequested(AndroidAppConfigChange.PlaybackMethod(StreamingMethod.File))),
            appConfigEvents,
        )
        compose.onNodeWithText("Direct play").assertIsDisplayed()

        compose.runOnIdle {
            val saving = appConfigState.mutation as AndroidAppConfigMutation.Saving
            appConfigState = AndroidAppConfigReducer.reduce(
                appConfigState,
                AndroidAppConfigEvent.SaveFailed(
                    saving.requestId,
                    PutioFailure.Unexpected(IllegalStateException("offline")),
                ),
            ).state
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Couldn’t save this setting"))
        compose.onNodeWithText("Couldn’t save this setting").assertIsDisplayed()
        compose.onAllNodesWithText("Direct play").assertCountEquals(0)
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Playback method"))
        compose.onNodeWithText("Standard").assertIsDisplayed()
    }

    @Test
    fun playbackLoadingAndFailureStaySectionLocalAndRetry() {
        val appConfigEvents = mutableListOf<AndroidAppConfigEvent>()
        var appConfigState by mutableStateOf(
            androidAppConfigState(
                content = AndroidAppConfigContent.Loading(AndroidAppConfigRequestId(1L)),
                mutation = AndroidAppConfigMutation.Idle,
                nextRequestValue = 2L,
            ),
        )
        compose.setAccountContent(
            appConfigState = { appConfigState },
            options = AccountScreenOptions(onAppConfigEvent = appConfigEvents::add),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Show subtitles"))
        compose.onNodeWithText("Show subtitles").assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Loading playback settings"))
        compose.onNodeWithText("Loading playback settings").assertIsDisplayed()
        compose.runOnIdle {
            appConfigState =
                androidAppConfigState(
                    content =
                        AndroidAppConfigContent.Failed(
                            PutioFailure.AccessDenied(
                                PutioConfigurationException("restricted"),
                            ),
                        ),
                    mutation = AndroidAppConfigMutation.Idle,
                    nextRequestValue = 2L,
                )
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG)
            .performScrollToNode(hasText("This app doesn’t have access to playback settings."))
        compose.onNode(
            SemanticsMatcher.expectValue(
                SemanticsProperties.LiveRegion,
                LiveRegionMode.Polite,
            ),
            useUnmergedTree = true,
        ).assertExists()
        compose.onNodeWithText("This app doesn’t have access to playback settings.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()

        assertEquals(listOf(AndroidAppConfigEvent.RetryLoad), appConfigEvents)
    }

    @Test
    fun playbackMutationFailuresRetryAndAuthenticationFailureDisablesControls() {
        val appConfigEvents = mutableListOf<AndroidAppConfigEvent>()
        val change = AndroidAppConfigChange.AutoplayNextVideo(enabled = true)
        val saveFailure = AndroidAppConfigMutation.Failed(
            change = change,
            failure = PutioFailure.Unexpected(IllegalStateException("offline")),
            previousPreferences = DefaultAndroidAppConfigPreferences,
            operation = AndroidAppConfigMutation.Operation.Save,
        )
        var appConfigState by mutableStateOf(readyAndroidAppConfigState(mutation = saveFailure))
        compose.setAccountContent(
            appConfigState = { appConfigState },
            options = AccountScreenOptions(onAppConfigEvent = appConfigEvents::add),
        )

        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText("Couldn’t save this setting"))
        compose.onNodeWithText("Couldn’t save this setting").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf(AndroidAppConfigEvent.RetryChange), appConfigEvents)

        compose.runOnIdle {
            appConfigEvents.clear()
            appConfigState =
                readyAndroidAppConfigState(
                    mutation = saveFailure.copy(operation = AndroidAppConfigMutation.Operation.Refresh),
                )
        }
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG)
            .performScrollToNode(hasText("Saved, but couldn’t confirm this setting"))
        compose.onNodeWithText("Saved, but couldn’t confirm this setting").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf(AndroidAppConfigEvent.RetryChange), appConfigEvents)

        compose.runOnIdle {
            appConfigState =
                readyAndroidAppConfigState(
                    mutation =
                        saveFailure.copy(
                            failure =
                                PutioFailure.AuthenticationRequired(
                                    PutioConfigurationException("invalid token"),
                                ),
                        ),
                )
        }
        compose.onNodeWithText("Autoplay next video").assertIsNotEnabled()
        compose.onAllNodesWithText("Try again").assertCountEquals(0)
    }

    @Test
    fun tunnelRoutePickerLoadsOnOpenRetriesAndAppliesTheTappedRoute() {
        val events = mutableListOf<AccountSettingsEvent>()
        var attempts = 0
        compose.setAccountContent(
            events = events,
            options = AccountScreenOptions(
                loadTunnelRoutes = {
                    attempts += 1
                    if (attempts == 1) {
                        AccountSettingsRepositoryResult.Failure(
                            AccountSettingsFailure.Putio(PutioFailure.Unexpected(IllegalStateException("offline"))),
                        )
                    } else {
                        AccountSettingsRepositoryResult.Success(
                            listOf(
                                TunnelRouteOption(TunnelRouteName.DEFAULT, "Amsterdam (Direct)"),
                                TunnelRouteOption(TunnelRouteName("cdn77"), "CDN"),
                            ),
                        )
                    }
                },
            ),
        )
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_TUNNEL_ROUTE_ROW_TAG))
        compose.onNodeWithTag(MOBILE_TUNNEL_ROUTE_ROW_TAG).assertTextContains("Direct").performClick()
        compose.onNodeWithText("Couldn’t load proxies").assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_TUNNEL_ROUTE_RETRY_TAG).performClick()
        compose.onNodeWithText("Straight from put.io, no proxy.", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Amsterdam (Direct)", substring = true).assertCountEquals(0)
        compose.onNodeWithText("cdn77", substring = true).assertTextContains("CDN").performClick()
        compose.runOnIdle {
            assertEquals(2, attempts)
            assertEquals(
                listOf<AccountSettingsEvent>(
                    AccountSettingsEvent.ChangeRequested(AccountSettingsChange.Route(TunnelRouteName("cdn77"))),
                ),
                events,
            )
        }
        compose.onAllNodesWithText("Straight from put.io, no proxy.", substring = true).assertCountEquals(0)
    }

    @Test
    fun rejectedRouteSaveShowsOnTheProxyRowOnlyAndRetriesTheExactRoute() {
        val events = mutableListOf<AccountSettingsEvent>()
        val failure = AccountSettingsFailure.RouteUnavailable(PutioConfigurationException("UNAVAILABLE_VALUE"))
        compose.setAccountContent(
            state = {
                readyAccountSettingsState(
                    preferences = DefaultAccountSettingsPreferences,
                    mutation = AccountSettingsMutation.Failed(
                        change = AccountSettingsChange.Route(TunnelRouteName("cdn77")),
                        failure = failure,
                        previousPreferences = DefaultAccountSettingsPreferences,
                        operation = AccountSettingsMutation.Operation.Save,
                    ),
                )
            },
            events = events,
        )
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_TUNNEL_ROUTE_ROW_TAG))
        compose.onNodeWithTag(MOBILE_TUNNEL_ROUTE_ROW_TAG).assertTextContains("Direct")
        compose.onAllNodesWithText("Couldn’t save this setting").assertCountEquals(1)
        val unavailable = "That proxy isn’t available for your account. Choose another one."
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasText(unavailable))
        compose.onNodeWithText(unavailable).assertIsDisplayed()
        val proxy = compose.onNodeWithTag(MOBILE_TUNNEL_ROUTE_ROW_TAG).fetchSemanticsNode().boundsInRoot
        val failureTop = compose.onNodeWithText(unavailable).fetchSemanticsNode().boundsInRoot.top
        assertTrue(failureTop >= proxy.bottom && failureTop - proxy.bottom < 1f)
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(listOf<AccountSettingsEvent>(AccountSettingsEvent.RetryChange), events) }
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MobileAccountAboutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun appInfoRowShowsTheVersionAndOpensTheSubpage() {
        var opened = 0
        compose.setAccountContent(options = AccountScreenOptions(pages = AccountPages(onAppInfo = { opened += 1 })))
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_ABOUT_ROW_TAG))
        compose.onNodeWithTag(MOBILE_ABOUT_ROW_TAG).assertTextContains(BuildConfig.VERSION_NAME).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun appInfoCopiesSupportTextToTheClipboard() {
        compose.setBuiltContent { PutioTheme { MobileAppInfoScreen(diagnostics(readyAndroidAppConfigState())) } }
        compose.onNodeWithTag(MOBILE_APP_INFO_TAG).assertIsDisplayed()
        compose.onNodeWithText("Android API level").assertIsDisplayed()
        compose.onNodeWithText("Phone").assertIsDisplayed()
        compose.onNodeWithText("Media3 ExoPlayer").assertIsDisplayed()
        compose.onAllNodesWithTag(MOBILE_ABOUT_COPIED_TAG).assertCountEquals(0)

        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(android.content.ClipboardManager::class.java)
        clipboard.clearPrimaryClip()
        compose.onNodeWithTag(MOBILE_ABOUT_COPY_TAG).performClick()
        compose.waitUntil(2_000L) {
            clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.startsWith("app: android") == true
        }
        compose.onNodeWithTag(MOBILE_ABOUT_COPY_TAG).assertIsDisplayed().assertTextEquals("Copied to clipboard")
        compose.onNodeWithTag(MOBILE_ABOUT_COPIED_TAG, useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        val pasted = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(pasted, pasted.startsWith("app: android\napp_version: ${BuildConfig.VERSION_NAME}\n"))
        assertTrue(pasted, pasted.contains("device_class: phone"))
        assertTrue(pasted, pasted.contains("player: media3/hls"))
        assertFalse(pasted, pasted.contains(Account.username))
    }

    @Test
    fun copiedConfirmationResetsWhenTheSupportTextChanges() {
        var appConfigState by mutableStateOf(readyAndroidAppConfigState())
        compose.setBuiltContent { PutioTheme { MobileAppInfoScreen(diagnostics(appConfigState)) } }
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(android.content.ClipboardManager::class.java)
        clipboard.clearPrimaryClip()
        compose.onNodeWithTag(MOBILE_ABOUT_COPY_TAG).performClick()
        compose.waitUntil(2_000L) {
            clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.contains("player: media3/hls") == true
        }
        compose.onNodeWithTag(MOBILE_ABOUT_COPY_TAG).assertTextEquals("Copied to clipboard")

        compose.runOnIdle {
            appConfigState = readyAndroidAppConfigState(
                preferences = DefaultAndroidAppConfigPreferences.copy(streamingMethod = StreamingMethod.File),
            )
        }
        compose.onNodeWithTag(MOBILE_ABOUT_COPY_TAG).assertTextEquals("Copy for support")
        assertTrue(clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty().contains("player: media3/hls"))
    }

    @Test
    fun appInfoReportsTheEffectivePlayerNotAnUnconfirmedSave() {
        val directPlay = DefaultAndroidAppConfigPreferences.copy(streamingMethod = StreamingMethod.File)
        val pending = androidAppConfigState(
            content = AndroidAppConfigContent.Ready(directPlay),
            mutation = AndroidAppConfigMutation.Saving(
                requestId = AndroidAppConfigRequestId(3L),
                change = AndroidAppConfigChange.PlaybackMethod(StreamingMethod.File),
                previousPreferences = DefaultAndroidAppConfigPreferences,
                operation = AndroidAppConfigMutation.Operation.Save,
            ),
            nextRequestValue = 4L,
            confirmedPreferences = DefaultAndroidAppConfigPreferences,
        )
        assertEquals("media3/hls", diagnostics(pending).player)
    }

    @Test
    fun appInfoReportsTheDeviceClassTheShellPassesIn() {
        compose.setBuiltContent {
            PutioTheme {
                MobileAppInfoScreen(diagnostics(readyAndroidAppConfigState(), AppDiagnostics.DeviceClass.Tablet))
            }
        }
        compose.onNodeWithText("Tablet").assertIsDisplayed()
    }

    private fun diagnostics(
        state: AndroidAppConfigState,
        deviceClass: AppDiagnostics.DeviceClass = AppDiagnostics.DeviceClass.Phone,
    ) = mobileAppDiagnostics(state.playbackPreference(), state.confirmedStreamingMethod(), deviceClass)
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MobileAccountSignOutAndLibraryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun signOutConfirmsAndCancelKeepsTheSession() {
        val signOuts = mutableListOf<Boolean>()
        compose.setAccountContent(options = AccountScreenOptions(onSignOut = signOuts::add))
        openSignOut()
        compose.onNodeWithText("Sign out of put.io?").assertIsDisplayed()
        compose.onNodeWithText("Downloads stay on this device and come back when you sign in again.")
            .assertIsDisplayed()
        compose.onAllNodesWithTag(MOBILE_SIGN_OUT_REMOVE_DOWNLOADS_TAG).assertCountEquals(0)
        compose.onNodeWithText("Cancel").performClick()
        compose.onAllNodesWithTag(MOBILE_SIGN_OUT_DIALOG_TAG).assertCountEquals(0)
        compose.runOnIdle { assertTrue(signOuts.isEmpty()) }
    }

    @Test
    fun removeDownloadsIsOffByDefaultAndShowsTheirSize() {
        val signOuts = mutableListOf<Boolean>()
        compose.setAccountContent(
            options = AccountScreenOptions(
                onSignOut = signOuts::add,
                pages = AccountPages(downloadsOnDeviceBytes = 4 * GIBIBYTE),
            ),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        openSignOut()
        compose.onNodeWithTag(MOBILE_SIGN_OUT_REMOVE_DOWNLOADS_TAG)
            .assertTextContains("Remove downloads from this device", substring = true)
            .assertTextContains("(${Formatter.formatShortFileSize(context, 4 * GIBIBYTE)})", substring = true)
            .assertIsOff()
        confirmSignOut()
        compose.runOnIdle { assertEquals(listOf(false), signOuts) }

        openSignOut()
        compose.onNodeWithTag(MOBILE_SIGN_OUT_REMOVE_DOWNLOADS_TAG).assertIsOff().performClick().assertIsOn()
        confirmSignOut()
        compose.runOnIdle { assertEquals(listOf(false, true), signOuts) }
    }

    @Test
    fun libraryRowsShowWhatTheAppAlreadyKnowsAndOpenTheirPages() {
        var links = 0
        var trash = 0
        var library by mutableStateOf(MobileAccountLibrary())
        compose.setAccountContent(
            options = AccountScreenOptions(
                pages = AccountPages(
                    onManagePublicLinks = { links += 1 },
                    onManageTrash = { trash += 1 },
                    library = { library },
                ),
            ),
        )
        compose.onNodeWithTag(MOBILE_MANAGE_PUBLIC_LINKS_TAG).assertTextEquals("Exclusive links")
        compose.onNodeWithTag(MOBILE_MANAGE_TRASH_TAG).assertTextEquals("Trash")

        compose.runOnIdle { library = MobileAccountLibrary(exclusiveLinkCount = 2, trashSizeBytes = GIBIBYTE) }
        val context = ApplicationProvider.getApplicationContext<Context>()
        compose.onNodeWithTag(MOBILE_MANAGE_PUBLIC_LINKS_TAG).assertTextEquals("Exclusive links", "2").performClick()
        compose.onNodeWithTag(MOBILE_MANAGE_TRASH_TAG)
            .assertTextEquals("Trash", Formatter.formatShortFileSize(context, GIBIBYTE))
            .performClick()
        compose.runOnIdle {
            assertEquals(1, links)
            assertEquals(1, trash)
        }
    }

    @Test
    fun theTrashRowShowsUntilTheAccountTurnsTrashOff() {
        var state by mutableStateOf(
            accountSettingsState(
                content = AccountSettingsContent.Loading(AccountSettingsRequestId(1L)),
                mutation = AccountSettingsMutation.Idle,
                nextRequestValue = 2L,
            ),
        )
        compose.setAccountContent(state = { state })
        compose.onNodeWithTag(MOBILE_MANAGE_TRASH_TAG).assertIsDisplayed()

        compose.runOnIdle {
            state = readyAccountSettingsState(DefaultAccountSettingsPreferences.copy(trashEnabled = false))
        }
        compose.onAllNodesWithTag(MOBILE_MANAGE_TRASH_TAG).assertCountEquals(0)

        compose.runOnIdle { state = readyAccountSettingsState() }
        compose.onNodeWithTag(MOBILE_MANAGE_TRASH_TAG).assertIsDisplayed()
    }

    @Test
    fun fullStorageSaysWhatWaitsAndWhatFreesSpace() {
        val full = AccountStorage(availableBytes = 0, sizeBytes = 4 * GIBIBYTE, usedBytes = 4 * GIBIBYTE)
        var account by mutableStateOf(Account)
        compose.setAccountContent(account = { account })
        val fullLine = "Full. New transfers wait until you free up space. Empty trash or delete files to make room."
        compose.onAllNodesWithText(fullLine, substring = true).assertCountEquals(0)

        compose.runOnIdle { account = Account.copy(storage = full) }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val size = Formatter.formatShortFileSize(context, 4 * GIBIBYTE)
        compose.onNodeWithText(fullLine, substring = true).assertIsDisplayed()
        compose.onNodeWithText("$size of $size").assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_ACCOUNT_STORAGE_PROGRESS_TAG)
            .assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
    }

    private fun openSignOut() {
        compose.onNodeWithTag(MOBILE_ACCOUNT_LIST_TAG).performScrollToNode(hasTestTag(MOBILE_ACCOUNT_SIGN_OUT_TAG))
        compose.onNodeWithTag(MOBILE_ACCOUNT_SIGN_OUT_TAG).performClick()
    }

    private fun confirmSignOut() {
        compose.onNode(hasText("Sign out") and hasAnyAncestor(hasTestTag(MOBILE_SIGN_OUT_DIALOG_TAG))).performClick()
        compose.onAllNodesWithTag(MOBILE_SIGN_OUT_DIALOG_TAG).assertCountEquals(0)
    }
}

private class AccountScreenOptions(
    val onAppConfigEvent: (AndroidAppConfigEvent) -> Unit = {},
    val onSignOut: (Boolean) -> Unit = {},
    val pages: AccountPages = AccountPages(),
    val loadTunnelRoutes: suspend () -> AccountSettingsRepositoryResult<List<TunnelRouteOption>> = {
        AccountSettingsRepositoryResult.Success(emptyList())
    },
    val sessionId: () -> MobileAuthSessionId = { SessionOne },
)

private class AccountPages(
    val onPrivacyControls: () -> Unit = {},
    val onAppInfo: () -> Unit = {},
    val onManagePublicLinks: (() -> Unit)? = null,
    val onManageTrash: () -> Unit = {},
    val library: () -> MobileAccountLibrary = { MobileAccountLibrary() },
    val downloadsOnDeviceBytes: Long? = null,
)

private fun ComposeContentTestRule.setAccountContent(
    state: () -> AccountSettingsState = { readyAccountSettingsState() },
    events: MutableList<AccountSettingsEvent> = mutableListOf(),
    account: () -> MobileAccount = { Account },
    appConfigState: () -> AndroidAppConfigState = { readyAndroidAppConfigState() },
    options: AccountScreenOptions = AccountScreenOptions(),
) {
    setContent {
        PutioTheme {
            MobileAccountScreen(
                account = account(),
                sessionId = options.sessionId(),
                settingsState = state(),
                appConfigState = appConfigState(),
                onSettingsEvent = events::add,
                onAppConfigEvent = options.onAppConfigEvent,
                onSignOut = options.onSignOut,
                onPrivacyControls = options.pages.onPrivacyControls,
                onAppInfo = options.pages.onAppInfo,
                onManagePublicLinks = options.pages.onManagePublicLinks,
                onManageTrash = options.pages.onManageTrash,
                library = options.pages.library(),
                downloadsOnDeviceBytes = options.pages.downloadsOnDeviceBytes,
                loadTunnelRoutes = options.loadTunnelRoutes,
            )
        }
    }
}

private fun failedChange(
    change: AccountSettingsChange,
    failure: AccountSettingsFailure = OfflineFailure,
    operation: AccountSettingsMutation.Operation = AccountSettingsMutation.Operation.Save,
): AccountSettingsMutation.Failed =
    AccountSettingsMutation.Failed(
        change = change,
        failure = failure,
        previousPreferences = DefaultAccountSettingsPreferences,
        operation = operation,
    )

private val OfflineFailure = AccountSettingsFailure.Putio(PutioFailure.Unexpected(IllegalStateException("offline")))
private val ExpiredSessionFailure =
    AccountSettingsFailure.Putio(PutioFailure.AuthenticationRequired(PutioConfigurationException("invalid token")))
private val SubtitlesOff = AccountSettingsChange(AccountSettingsKey.ShowSubtitles, enabled = false)
private val Account =
    MobileAccount(
        userId = 42L,
        username = "putio-user",
        email = "user@example.com",
        avatarUrl = null,
        storage =
            AccountStorage(
                availableBytes = 3 * GIBIBYTE,
                sizeBytes = 4 * GIBIBYTE,
                usedBytes = GIBIBYTE,
            ),
    )
private val SessionOne = MobileAuthSessionId(1L)
private val SessionTwo = MobileAuthSessionId(2L)
private const val GIBIBYTE = 1_073_741_824L
