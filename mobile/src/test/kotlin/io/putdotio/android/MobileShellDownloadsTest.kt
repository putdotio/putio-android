package io.putdotio.android

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.auth.MobileAccount
import io.putdotio.android.auth.MobileAuthSessionId
import io.putdotio.android.design.PutioTheme
import io.putdotio.android.downloads.DownloadArtifact
import io.putdotio.android.downloads.DownloadEntry
import io.putdotio.android.downloads.DownloadSources
import io.putdotio.android.downloads.DownloadStatus
import io.putdotio.android.downloads.DownloadsController
import io.putdotio.android.downloads.FakeDownloadEngine
import io.putdotio.android.downloads.FakeDownloadStore
import io.putdotio.android.downloads.MOBILE_DOWNLOADS_ITEM_SHEET_TAG
import io.putdotio.android.downloads.MOBILE_DOWNLOADS_OVERFLOW_TAG
import io.putdotio.android.downloads.MOBILE_DOWNLOADS_REMOVE_CONFIRM_TAG
import io.putdotio.android.downloads.MOBILE_DOWNLOADS_SELECTION_DELETE_TAG
import io.putdotio.android.downloads.MOBILE_DOWNLOADS_SELECT_TAG
import io.putdotio.android.files.FilesBrowserEffect
import io.putdotio.android.files.FilesBrowserEvent
import io.putdotio.android.files.FilesBrowserReducer
import io.putdotio.android.files.FilesBrowserState
import io.putdotio.android.files.FilesDeleteMode
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesPage
import io.putdotio.android.files.FilesPlaybackProgress
import io.putdotio.android.files.StubFilesRepository
import io.putdotio.android.playback.PlaybackNextResult
import io.putdotio.android.playback.PlaybackRepository
import io.putdotio.android.playback.PlaybackRepositoryResult
import io.putdotio.android.playback.PlaybackResolution
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.settings.DefaultAccountSettingsPreferences
import io.putdotio.android.settings.readyAccountSettingsState
import io.putdotio.android.settings.readyAndroidAppConfigState
import io.putdotio.android.transfers.TransfersContent
import io.putdotio.android.transfers.transfersState
import io.putdotio.sdk.files.FileDeleteResult
import io.putdotio.sdk.files.PlaybackConversionState
import io.putdotio.sdk.files.PutioFileType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class MobileShellDownloadsTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = FakeDownloadStore()
    private val engine = FakeDownloadEngine()
    private val remoteDeletes = mutableListOf<FilesItemId>()
    private val filesEvents = mutableListOf<FilesBrowserEvent>()
    private val repository = object : StubFilesRepository() {
        override suspend fun loadFolder(folderId: FilesItemId) = error("Unexpected folder load")

        override suspend fun resolveItem(itemId: FilesItemId): PutioResult<FilesItem> =
            PutioResult.Success(
                FilesItem(
                    id = itemId,
                    parentId = FilesItemId(0L),
                    name = "Northbound.mkv",
                    type = PutioFileType.VIDEO,
                    sizeBytes = 1_000L,
                    createdAt = "2026-10-01T00:00:00Z",
                    playback = FilesPlaybackProgress(0.0, 888.0),
                ),
            )

        override suspend fun delete(itemIds: List<FilesItemId>, mode: FilesDeleteMode): PutioResult<FileDeleteResult> {
            remoteDeletes += itemIds
            return super.delete(itemIds, mode)
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun bulkDeleteRemovesOnlyLocalCopiesAndNeverReachesThePutioOriginals() {
        val ids = listOf(10L, 11L, 12L)
        runBlocking { ids.forEach { store.upsert(completed(it)) } }
        val links = MobileDeepLinkRequests.None
        setShell(links)
        compose.runOnIdle { links.receive(MobileDeepLink.Downloads()) }

        compose.onNodeWithTag(MOBILE_DOWNLOADS_OVERFLOW_TAG).performClick()
        compose.onNodeWithTag(MOBILE_DOWNLOADS_SELECT_TAG).performClick()
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_DOWNLOADS_SELECTION_DELETE_TAG).performClick()
        compose.onNodeWithText("Remove 3 downloads from this device?").assertIsDisplayed()
        compose.onNodeWithText(
            "The files stay in your put.io account. Only the copies on this device are removed.",
        ).assertIsDisplayed()
        compose.onNodeWithTag(MOBILE_DOWNLOADS_REMOVE_CONFIRM_TAG).performClick()

        compose.waitUntil(TIMEOUT) { engine.removed.size == ids.size }
        compose.runOnIdle {
            assertEquals(ids.map(::FilesItemId).toSet(), engine.removed.toSet())
            assertTrue(remoteDeletes.isEmpty())
            assertTrue(filesEvents.none { it is FilesBrowserEvent.DeleteEvent })
        }
    }

    @Test
    fun aDownloadNotificationLinkOpensItsRow() {
        runBlocking {
            store.upsert(completed(10L))
            store.upsert(completed(11L).copy(name = "Tears.mkv"))
        }
        val links = MobileDeepLinkRequests.None
        setShell(links)

        compose.runOnIdle { links.receive(MobileDeepLink.Downloads(FilesItemId(11L))) }

        compose.onNodeWithTag(MOBILE_DOWNLOADS_ITEM_SHEET_TAG).assertIsDisplayed()
        compose.onNode(
            hasText("Tears.mkv") and hasAnyAncestor(hasTestTag(MOBILE_DOWNLOADS_ITEM_SHEET_TAG)),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, links.pending.value) }
    }

    @Test
    fun aDownloadStartedFromFilesCarriesTheConfirmedSubtitleSetting() {
        val video = FilesItem(
            id = FilesItemId(20L),
            parentId = FilesItemId(0L),
            name = "Northbound.mkv",
            type = PutioFileType.VIDEO,
            sizeBytes = 1_000L,
            createdAt = "2026-10-01T00:00:00Z",
        )
        setShell(filesState = filesState(video), showSubtitles = false)

        compose.onNodeWithContentDescription("Actions for Northbound.mkv").performClick()
        compose.onNodeWithText("Download").performClick()

        compose.waitUntil(TIMEOUT) { engine.started.isNotEmpty() }
        compose.runOnIdle {
            val started = engine.started.single()
            assertEquals(true, started.subtitlesHidden)
            assertEquals(DownloadArtifact.HLS, started.artifact)
            assertEquals(888.0, started.durationSeconds)
        }
    }

    @Test
    fun downloadProgressTicksDoNotRecomposeMobileShell() {
        val activeId = FilesItemId(30L)
        runBlocking {
            store.upsert(
                DownloadEntry(
                    fileId = activeId,
                    name = "Northbound.mkv",
                    type = PutioFileType.VIDEO,
                    artifact = DownloadArtifact.HLS,
                    status = DownloadStatus.Downloading(bytesDownloaded = 100L, percent = 10f),
                    createdAt = 30L,
                    accepted = true,
                ),
            )
        }
        lateinit var countingResources: CountingResources
        lateinit var countingContext: CountingContext
        setShell(
            wrapContent = { content ->
                val baseResources = LocalResources.current
                val baseContext = LocalContext.current
                countingResources = remember(baseResources) { CountingResources(baseResources) }
                countingContext = remember(baseContext) { CountingContext(baseContext) }
                CompositionLocalProvider(
                    LocalResources provides countingResources,
                    LocalContext provides countingContext,
                    content = content,
                )
            },
        )
        compose.waitForIdle()
        countingResources.accountLabelReads = 0
        countingContext.applicationContextReads = 0

        listOf(250L to 25f, 500L to 50f).forEach { (bytes, pct) ->
            runBlocking { store.report(activeId, DownloadStatus.Downloading(bytes, pct)) }
            compose.waitForIdle()
        }
        assertEquals(0, countingResources.accountLabelReads)
        assertEquals(0, countingContext.applicationContextReads)

        compose.onNode(hasText("Transfers") and hasAnyAncestor(hasTestTag(MOBILE_NAV_BAR_TAG))).performClick()
        compose.waitForIdle()
        countingResources.accountLabelReads = 0
        countingContext.applicationContextReads = 0

        runBlocking { store.report(activeId, DownloadStatus.Downloading(750L, 75f)) }
        compose.waitForIdle()
        assertEquals(0, countingResources.accountLabelReads)
        assertEquals(0, countingContext.applicationContextReads)

        compose.onNode(hasText("Downloads") and hasAnyAncestor(hasTestTag(MOBILE_NAV_BAR_TAG))).performClick()
        compose.waitForIdle()
        countingResources.accountLabelReads = 0
        countingContext.applicationContextReads = 0

        runBlocking { store.report(activeId, DownloadStatus.Downloading(900L, 90f)) }
        compose.waitForIdle()

        assertEquals(0, countingResources.accountLabelReads)
        assertEquals(0, countingContext.applicationContextReads)
        compose.onNodeWithText("90%", substring = true).assertIsDisplayed()
    }

    private fun setShell(
        links: MobileDeepLinkRequests = MobileDeepLinkRequests.None,
        filesState: FilesBrowserState = filesState(),
        showSubtitles: Boolean = true,
        wrapContent: @androidx.compose.runtime.Composable (@androidx.compose.runtime.Composable () -> Unit) -> Unit = {
            it()
        },
    ) {
        val sources = DownloadSources(
            durationSeconds = { id ->
                (repository.resolveItem(id) as? PutioResult.Success)?.value?.playback?.durationSeconds
            },
        )
        val controller = DownloadsController(store, engine, scope, sources)
        compose.setBuiltContent {
            wrapContent {
                PutioTheme {
                    MobileShell(
                        filesStates = rememberUpdatedState(filesState),
                        filesRepository = repository,
                        downloadsController = controller,
                        deepLinkRequests = links,
                        playbackPlayerFactory = NoAudioSessionFactory,
                        accountSettingsState = readyAccountSettingsState(
                            DefaultAccountSettingsPreferences.copy(showSubtitles = showSubtitles),
                        ),
                        appConfigState = readyAndroidAppConfigState(),
                        transfersStates = rememberUpdatedState(transfersState(TransfersContent.Empty)),
                        account = MobileAccount(userId = 42L, username = "user", email = "user@example.com"),
                        playbackRepository = Converting,
                        sessionId = MobileAuthSessionId(1L),
                        onFilesEvent = {
                            filesEvents += it
                            true
                        },
                        onAccountSettingsEvent = {},
                        onPlaybackAuthenticationRequired = {},
                        onSignOut = {},
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private class CountingResources(private val base: Resources) :
        Resources(base.assets, base.displayMetrics, base.configuration) {
        var accountLabelReads = 0

        override fun getString(id: Int): String {
            if (id == R.string.mobile_destination_account) accountLabelReads += 1
            return base.getString(id)
        }
    }

    private class CountingContext(base: Context) : ContextWrapper(base) {
        var applicationContextReads = 0

        override fun getApplicationContext(): Context {
            applicationContextReads += 1
            return super.getApplicationContext()
        }
    }

    private fun completed(fileId: Long) = DownloadEntry(
        FilesItemId(fileId), "file-$fileId.mkv", PutioFileType.VIDEO, DownloadArtifact.HLS,
        DownloadStatus.Completed(1_024L), createdAt = fileId, accepted = true,
    )

    private fun filesState(vararg items: FilesItem): FilesBrowserState {
        val initial = FilesBrowserReducer.start()
        val requestId = (initial.effect as FilesBrowserEffect.LoadFolder).requestId
        return FilesBrowserReducer.reduce(
            initial.state,
            FilesBrowserEvent.LoadSucceeded(requestId, FilesPage(items.toList(), nextCursor = null)),
        ).state
    }

    private companion object {
        const val TIMEOUT = 5_000L
        val Converting = object : PlaybackRepository {
            override suspend fun resolve(
                target: PlaybackTarget,
                convertedOnly: Boolean,
            ): PlaybackRepositoryResult<PlaybackResolution> =
                PlaybackRepositoryResult.Success(PlaybackResolution.Conversion(PlaybackConversionState.Queued))

            override suspend fun findNextVideo(target: PlaybackTarget) = PlaybackNextResult.Ended
        }
    }
}
