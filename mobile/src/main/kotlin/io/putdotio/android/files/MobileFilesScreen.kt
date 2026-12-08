package io.putdotio.android.files

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.putdotio.android.FilesFailure
import io.putdotio.android.LoadNextPageNearEnd
import io.putdotio.android.LoadNextPageNow
import io.putdotio.android.MobileInlineError
import io.putdotio.android.RetryWhenOnline
import io.putdotio.android.design.RowText
import io.putdotio.android.design.shown
import io.putdotio.android.isUnreachable
import io.putdotio.android.MobileErrorState
import io.putdotio.android.MobileKeyCommand
import io.putdotio.android.MobileShortcutScope
import io.putdotio.android.MobileUnhandledKeyEffect
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.apiReason
import io.putdotio.android.mobileUnknownMessage
import io.putdotio.android.design.PutioDesignTokens
import io.putdotio.android.design.PutioEmptyGlyph
import io.putdotio.android.downloads.DownloadsState
import io.putdotio.android.isNotFound
import io.putdotio.android.share.MobileFileDragOut
import io.putdotio.android.share.MobileFileDragShadow
import io.putdotio.sdk.files.PutioFolderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import io.putdotio.android.MobileSnackbarHost

internal const val MOBILE_FILES_LIST_TAG = "mobile-files-list"
internal const val MOBILE_FILES_OPERATION_RETRY_TAG = "mobile-files-operation-retry"
internal const val MOBILE_FILES_OUTCOME_RETRY_TAG = "mobile-files-outcome-retry"
internal const val MOBILE_FILES_PAGING_ACTION_TAG = "mobile-files-paging-action"
internal const val MOBILE_FILES_REFRESH_TAG = "mobile-files-refresh"
internal const val MOBILE_FILES_SNACKBAR_TAG = "mobile-files-snackbar"

@Stable
internal class MobileFilesCreatedFolder {
    var pending: FilesItem? by mutableStateOf(null)
        private set
    private var revealRequestedId: FilesItemId? = null

    fun created(item: FilesItem) {
        pending = item
        revealRequestedId = null
    }

    fun revealMissing(
        folderId: FilesItemId,
        createdId: FilesItemId,
        paging: FilesPaging,
        operation: FilesFolderOperation,
        onEvent: (FilesBrowserEvent) -> Unit,
    ) {
        if (operation is FilesFolderOperation.Loading) {
            if (revealRequestedId == createdId) revealRequestedId = null
            return
        }
        if (operation != FilesFolderOperation.Idle) return
        if (paging is FilesPaging.Available && revealRequestedId != createdId) {
            revealRequestedId = createdId
            onEvent(FilesBrowserEvent.RevealItem(folderId, createdId))
        } else if (paging !is FilesPaging.Loading && revealRequestedId == createdId) {
            consume(createdId)
        }
    }

    fun consume(itemId: FilesItemId) {
        if (pending?.id == itemId) clear()
    }

    fun clearIfOutside(folderId: FilesItemId) {
        val target = pending?.parentId ?: return
        if (target != folderId) clear()
    }

    private fun clear() {
        pending = null
        revealRequestedId = null
    }
}

internal val LocalMobileFilesCreatedFolder = staticCompositionLocalOf<MobileFilesCreatedFolder?> { null }

@Composable
internal fun MobileFilesScreen(
    state: FilesBrowserState,
    onEvent: (FilesBrowserEvent) -> Unit,
    onPlayMedia: (FilesItem) -> Unit,
    modifier: Modifier = Modifier,
    confirmedTrashEnabled: Boolean? = null,
    onMoveItem: ((FilesItem) -> Unit)? = null,
    downloads: DownloadsState = DownloadsState(),
    onDownloadItem: ((FilesItem) -> Unit)? = null,
    onShareItem: ((FilesItem) -> Unit)? = null,
    onCopyItem: ((FilesItem) -> Unit)? = null,
    onPublicLinkItem: ((FilesItem) -> Unit)? = null,
    fileDragOut: MobileFileDragOut? = null,
    continueWatching: List<ContinueWatchingEntry> = emptyList(),
    pinned: List<FilesItem> = emptyList(),
    onNewFolder: (() -> Unit)? = null,
    fileOpening: MobileFilesOpening? = null,
    itemActions: MobileFilesItemActions = MobileFilesItemActions(),
    selection: FilesSelection? = null,
    onMoveItems: ((List<FilesItem>) -> Unit)? = null,
) {
    val current = state.current
    val atRoot = current.folder.id == FilesFolder.Root.id
    val announcedMoveRequests = rememberSaveable(saver = LongSetSaver) { mutableSetOf() }
    var offline by remember(state.stack.size, current.folder.id.value) { mutableStateOf(false) }
    val content = current.content
    LaunchedEffect(content) {
        if (content !is FilesContent.Loading) {
            offline = (content as? FilesContent.Failed)?.failure.isUnreachable
        }
    }
    when (content) {
        is FilesContent.Loading -> MobileFilesStateWithCopy(state, onEvent, itemActions.notices, modifier) {
            if (offline) {
                MobileFilesOfflineWithActions(
                    onDevice = if (atRoot) downloads.onDeviceItems() else emptyList(),
                    onRetry = null,
                    onPlayMedia = onPlayMedia,
                )
            } else {
                MobileFilesSkeleton()
            }
        }

        is FilesContent.Failed -> MobileFilesStateWithCopy(state, onEvent, itemActions.notices, modifier) {
            if (content.failure.isUnreachable) {
                MobileFilesOfflineWithActions(
                    onDevice = if (atRoot) downloads.onDeviceItems() else emptyList(),
                    onRetry = { onEvent(FilesBrowserEvent.Retry) },
                    onPlayMedia = onPlayMedia,
                    failure = content.failure,
                )
            } else {
                MobileErrorState(
                    title = stringResource(R.string.mobile_state_error_title),
                    message = content.failure.mobileMessage(),
                    retryLabel = stringResource(R.string.mobile_action_retry),
                    onRetry = { onEvent(FilesBrowserEvent.Retry) },
                )
            }
        }

        is FilesContent.Empty,
        is FilesContent.Ready,
        -> key(current.folder.id.value) {
            MobileRefreshableFilesContent(
                state, content, onEvent, onPlayMedia, modifier, confirmedTrashEnabled, onMoveItem, downloads,
                onDownloadItem,
                onShareItem,
                onCopyItem,
                onPublicLinkItem,
                fileDragOut,
                headers = MobileFilesHeaders(
                    continueWatching = if (atRoot) continueWatching else emptyList(),
                    pinned = if (atRoot) pinned else emptyList(),
                    summary = if (atRoot) null else current.summary,
                ),
                onNewFolder = onNewFolder,
                fileOpening = fileOpening,
                itemActions = itemActions,
                selection = selection,
                onMoveItems = onMoveItems,
                announcedMoveRequests = announcedMoveRequests,
            )
        }
    }
}

internal class MobileFilesOpening(
    val onOpenFile: (FilesItem) -> Unit,
    val showsDetail: Boolean = false,
    val selectedFileId: FilesItemId? = null,
    val actionsRequests: Flow<MobileFilesActionsRequest> = emptyFlow(),
    val onOpenWhenRevealed: (FilesItemId) -> Unit = {},
)

internal data class MobileFilesActionsRequest(val id: FilesItemId, val inViewer: Boolean = false)
@Composable
private fun MobileFilesOfflineWithActions(
    onDevice: List<FilesItem>,
    onRetry: (() -> Unit)?,
    onPlayMedia: (FilesItem) -> Unit,
    failure: Any? = null,
) {
    var sheetItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    MobileFilesOffline(
        onDevice = onDevice,
        onRetry = onRetry,
        onPlayMedia = onPlayMedia,
        failure = failure,
        onActions = { sheetItemId = it.id.value },
    )
    onDevice.firstOrNull { it.id.value == sheetItemId }?.let { item ->
        MobileFilesOfflineActions(item, onPlayItem = onPlayMedia, onDismiss = { sheetItemId = null })
    }
}

@Composable
private fun MobileFilesStateWithCopy(
    state: FilesBrowserState,
    onEvent: (FilesBrowserEvent) -> Unit,
    notices: Flow<MobileFilesNotice>,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            MobileFilesCopyLine(state, onEvent)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) { content() }
        }
        val snackbarHostState = remember { SnackbarHostState() }
        MobileFilesNotices(notices, snackbarHostState)
        MobileFilesMissingFolderAnnouncement(state, snackbarHostState, onEvent)
        MobileSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun MobileFilesCopyLine(state: FilesBrowserState, onEvent: (FilesBrowserEvent) -> Unit) {
    state.copyOutcome?.let {
        MobileFilesCopyStatus(it, onDismiss = { onEvent(FilesBrowserEvent.DismissCopyOutcome) })
    }
}

@Composable
private fun BuiltFilesPage(
    page: Pair<FilesContent.Ready, Long>,
    headers: MobileFilesHeaders,
    rowText: RowText<FilesItem, FilesRowText>,
    pinnedText: RowText<FilesItem, FilesRowText>,
    content: @Composable (FilesContent.Ready, Long, MobileFilesHeaders) -> Unit,
) {
    val (shownPage, shownGeneration) = rowText.shown(page, page.first.items) ?: return
    content(shownPage, shownGeneration, pinnedText.shown(headers, headers.pinned) ?: return)
}

@Composable
private fun MobileRefreshableFilesContent(
    state: FilesBrowserState,
    content: FilesContent,
    onEvent: (FilesBrowserEvent) -> Unit,
    onPlayMedia: (FilesItem) -> Unit,
    modifier: Modifier,
    confirmedTrashEnabled: Boolean?,
    onMoveItem: ((FilesItem) -> Unit)?,
    downloads: DownloadsState,
    onDownloadItem: ((FilesItem) -> Unit)?,
    onShareItem: ((FilesItem) -> Unit)?,
    onCopyItem: ((FilesItem) -> Unit)?,
    onPublicLinkItem: ((FilesItem) -> Unit)?,
    fileDragOut: MobileFileDragOut?,
    headers: MobileFilesHeaders,
    onNewFolder: (() -> Unit)?,
    fileOpening: MobileFilesOpening?,
    itemActions: MobileFilesItemActions,
    selection: FilesSelection?,
    onMoveItems: ((List<FilesItem>) -> Unit)?,
    announcedMoveRequests: MutableSet<Long>,
) {
    val operation = state.current.operation
    val currentOperation by rememberUpdatedState(operation)
    val selecting = selection.isActiveIn(state)
    val currentState by rememberUpdatedState(state)
    val sheetActions = itemActions.selectingIn(selection) { currentState }
    var selectedItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    var viewerSheetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var keyDelete by rememberSaveable { mutableStateOf<FilesDeleteMode?>(null) }
    var focusedItemId by remember { mutableStateOf<Long?>(null) }
    val items = (content as? FilesContent.Ready)?.items.orEmpty()
    val selectedItem = items.firstOrNull { it.id.value == selectedItemId }
    LaunchedEffect(selectedItemId, selectedItem) {
        if (selectedItem == null) {
            selectedItemId = null
            viewerSheetId = null
        }
    }
    MobileFilesActionsRequests(fileOpening, items, enabled = !selecting) { request ->
        keyDelete = null
        viewerSheetId = request.id.value.takeIf { request.inViewer }
        selectedItemId = request.id.value
    }
    MobileFilesKeyboardEffect(
        selectionOpen = selectedItemId != null,
        selecting = selecting,
        operation = operation,
        focusedItem = items.firstOrNull { it.id.value == focusedItemId },
        confirmedTrashEnabled = confirmedTrashEnabled,
        onRefresh = { onEvent(FilesBrowserEvent.Refresh) },
        onDelete = { item, mode ->
            keyDelete = mode
            selectedItemId = item.id.value
        },
    )
    val dismissSelection = {
        selectedItemId = null
        keyDelete = null
        viewerSheetId = null
    }
    if (selectedItem != null) {
        key(selectedItem.id.value) {
            val deleteMode = keyDelete
            if (deleteMode != null) {
                MobileFilesKeyDelete(
                    item = selectedItem,
                    folderId = state.current.folder.id,
                    mode = deleteMode,
                    confirmedTrashEnabled = confirmedTrashEnabled,
                    operation = operation,
                    onEvent = onEvent,
                    onDismiss = dismissSelection,
                )
            } else {
                MobileFilesActions(
                    item = selectedItem,
                    folderId = state.current.folder.id,
                    operation = operation,
                    renameCompletion = state.current.renameCompletion,
                    onEvent = onEvent,
                    onDismiss = dismissSelection,
                    confirmedTrashEnabled = confirmedTrashEnabled,
                    onMoveItem = onMoveItem,
                    downloadStatus = downloads.entry(selectedItem.id)?.status,
                    onDownloadItem = onDownloadItem,
                    onShareItem = shareOutsideViewer(onShareItem, viewerSheetId == selectedItem.id.value),
                    onCopyItem = onCopyItem,
                    canStartCopy = state.canStartCopy,
                    onPublicLinkItem = onPublicLinkItem,
                    onPlayItem = onPlayMedia,
                    itemActions = sheetActions.inViewer(viewerSheetId == selectedItem.id.value),
                    sharedBy = state.sharedByName(),
                )
            }
        }
    }
    val isRefreshing =
        operation is FilesFolderOperation.Loading &&
            operation.intent == FilesFolderOperationIntent.Refresh
    val refreshLabel = stringResource(R.string.mobile_files_refresh)
    val refreshAction = CustomAccessibilityAction(refreshLabel) {
        if (selectedItemId == null && currentOperation.canStartOperation) {
            onEvent(FilesBrowserEvent.Refresh)
            true
        } else {
            false
        }
    }

    var toolbarHeight by remember { mutableIntStateOf(0) }
    val toolbarClearance = selectionToolbarClearance(toolbarHeight)
    val snackbarHostState = remember { SnackbarHostState() }
    var showingMoveSnackbar by remember { mutableStateOf(false) }
    MobileFilesTrashedAnnouncement(state.current, snackbarHostState, onEvent, itemActions.onUndoTrash)
    MobileFilesMoveAnnouncement(state.current, snackbarHostState, selecting, announcedMoveRequests) {
        showingMoveSnackbar = it
    }
    MobileFilesNotices(itemActions.notices, snackbarHostState)
    MobileFilesMissingFolderAnnouncement(state, snackbarHostState, onEvent)
    MobileFilesNotices(itemActions.pinNotices, snackbarHostState)
    val hideStarted = rememberHideWithUndo(itemActions, snackbarHostState)

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            MobileFilesCopyLine(state, onEvent)
            MobileFilesOperationFailure(
                operation,
                autoRetry = selectedItemId == null,
                onRetry = { onEvent(FilesBrowserEvent.Retry) },
            )
            val refreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                state = refreshState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = refreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                onRefresh = {
                    if (selectedItemId == null && currentOperation.canStartOperation) {
                        onEvent(FilesBrowserEvent.Refresh)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(MOBILE_FILES_REFRESH_TAG)
                    .semantics {
                        if (selectedItemId == null && operation.canStartOperation) {
                            customActions = listOf(refreshAction)
                        }
                    },
            ) {
                when (content) {
                    is FilesContent.Empty -> MobileEmptyFilesContent(
                        paging = content.paging,
                        pagingEnabled = operation == FilesFolderOperation.Idle,
                        onEvent = onEvent,
                        onNewFolder = onNewFolder,
                    )
                    is FilesContent.Ready -> {
                        val rowText = rememberFilesRowText(content.items)
                        val pinnedText = rememberFilesRowText(headers.pinned)
                        BuiltFilesPage(
                            content to state.current.viewportGeneration,
                            headers,
                            rowText,
                            pinnedText,
                        ) { shownContent, shownGeneration, shownHeaders ->
                            key(
                                state.stack.size,
                                state.current.folder.id.value,
                                shownGeneration,
                            ) {
                                MobileFilesList(
                                    folderId = state.current.folder.id,
                                    content = shownContent,
                                    headers = shownHeaders,
                                    onPlayEntry = { onPlayMedia(it.toFilesItem()) },
                                    onRemoveEntry = hideStarted,
                                    rowText = rowText,
                                    pinnedRows = MobilePinnedRows(
                                        pinnedText,
                                        itemActions.pinnedActions { item ->
                                            openPinned(item, state.current, fileOpening, onEvent, onPlayMedia)
                                        },
                                    ),
                                    revealItemId = state.current.revealItemId,
                                    pagingEnabled = shownContent ===
                                        content.takeIf { operation == FilesFolderOperation.Idle },
                                    onEvent = onEvent,
                                    onPlayMedia = onPlayMedia,
                                    onActions = { selectedItemId = it.id.value },
                                    hasActions = {
                                        it.hasMobileActions(
                                            onDownloadItem != null,
                                            onShareItem != null,
                                            onCopyItem != null,
                                        )
                                    },
                                    operation = operation,
                                    downloads = downloads,
                                    onItemFocusChanged = { id, focused ->
                                        focusedItemId = focusedItemId.afterFocusChange(id.value, focused)
                                    },
                                    fileDragOut = fileDragOut,
                                    onDragStarted = dismissSelection,
                                    fileOpening = fileOpening,
                                    selection = selection.listSelection(state, toolbarClearance),
                                    onStartSelection = selection.starter { currentState },
                                )
                            }
                        }
                    }

                    is FilesContent.Failed,
                    is FilesContent.Loading,
                    -> Unit
                }
            }
            MobileFilesFolderStatus(state, confirmedTrashEnabled, onEvent)
        }
        MobileFilesSelectionToolbarSlot(
            state = state,
            selection = selection,
            downloads = downloads,
            confirmedTrashEnabled = confirmedTrashEnabled,
            actions = MobileFilesSelectionSources(
                onMove = onMoveItems,
                onDownload = onDownloadItem,
                onSetWatched = itemActions.onSetWatched,
                onEvent = onEvent,
            ),
            onHeightChanged = { toolbarHeight = it },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        MobileFilesSnackbarSlot(
            hostState = snackbarHostState,
            selecting = selecting,
            toolbarClearance = toolbarClearance,
            showingMoveOutcome = showingMoveSnackbar,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun MobileFilesKeyboardEffect(
    selectionOpen: Boolean,
    selecting: Boolean,
    operation: FilesFolderOperation,
    focusedItem: FilesItem?,
    confirmedTrashEnabled: Boolean?,
    onRefresh: () -> Unit,
    onDelete: (FilesItem, FilesDeleteMode?) -> Unit,
) {
    val idle = !selectionOpen && !selecting && operation.canStartOperation
    MobileUnhandledKeyEffect(MobileShortcutScope.Files) { command ->
        when (command) {
            MobileKeyCommand.Refresh -> true.also { if (idle) onRefresh() }
            MobileKeyCommand.Delete -> {
                val item = focusedItem?.takeIf { idle && it.acceptsOwnerActions && it.id.value > 0L }
                item?.let { onDelete(it, confirmedDeleteMode(confirmedTrashEnabled)) }
                item != null
            }
            else -> false
        }
    }
}

private fun <T> T?.afterFocusChange(itemId: T, focused: Boolean): T? =
    when {
        focused -> itemId
        this == itemId -> null
        else -> this
    }

@Composable
private fun MobileFilesFolderStatus(
    state: FilesBrowserState,
    confirmedTrashEnabled: Boolean?,
    onEvent: (FilesBrowserEvent) -> Unit,
) {
    val operation = state.current.operation
    MobileFilesOperationStatus(operation = operation)
    if (operation == FilesFolderOperation.Idle) {
        state.current.deleteOutcome?.takeUnless { it.isConfirmedTrash }?.let { outcome ->
            if (outcome.status == FilesDeleteStatus.TOO_LARGE_FOR_TRASH) {
                MobileFilesTrashLimitStatus(outcome, state.current, onEvent)
            } else {
                MobileFilesDeleteRetryStatus(
                    outcome, outcome.retry(state.current, confirmedDeleteMode(confirmedTrashEnabled)), onEvent,
                )
            }
        }
        state.current.moveOutcome?.takeUnless { it.status == FilesMoveStatus.MOVED }?.let { outcome ->
            MobileFilesMoveStatus(outcome, outcome.retry(state)?.let { event -> { onEvent(event) } })
        }
    }
}

@Composable
private fun MobileFilesDeleteRetryStatus(
    outcome: FilesDeleteOutcome,
    retry: FilesBrowserEvent.Delete?,
    onEvent: (FilesBrowserEvent) -> Unit,
) {
    var confirming by rememberSaveable(outcome) { mutableStateOf(false) }
    var trashTapped by remember { mutableStateOf(false) }
    val currentRetry by rememberUpdatedState(retry)
    if (trashTapped) {
        SideEffect {
            trashTapped = false
            currentRetry?.takeIf { it.mode == FilesDeleteMode.TRASH }?.let(onEvent)
        }
    }
    MobileFilesDeleteStatus(outcome, retry?.let { event ->
        { if (event.mode == FilesDeleteMode.PERMANENT) confirming = true else trashTapped = true }
    })
    if (confirming && retry?.mode == FilesDeleteMode.PERMANENT) {
        MobileFilesDeleteConfirmation(
            enabled = true,
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                currentRetry?.takeIf { it.mode == FilesDeleteMode.PERMANENT }?.let(onEvent)
            },
            count = retry.itemIds.size,
        )
    }
}

private val FilesDeleteOutcome.isConfirmedTrash: Boolean
    get() = intent.mode == FilesDeleteMode.TRASH && failure == null &&
        status == FilesDeleteStatus.NO_LONGER_AVAILABLE

@Composable
private fun MobileFilesTrashedAnnouncement(
    current: FilesFolderState,
    snackbarHostState: SnackbarHostState,
    onEvent: (FilesBrowserEvent) -> Unit,
    onUndoTrash: ((FilesDeleteOutcome) -> Unit)?,
) {
    val trashed = current.deleteOutcome?.takeIf {
        current.operation == FilesFolderOperation.Idle && it.isConfirmedTrash && !it.announced
    }
    val count = trashed?.itemCount ?: 1
    val message = if (count > 1) {
        pluralStringResource(R.plurals.mobile_files_trash_done_many, count, count)
    } else {
        stringResource(R.string.mobile_files_trash_done)
    }
    val undo = stringResource(R.string.mobile_files_undo)
    val currentOnEvent by rememberUpdatedState(onEvent)
    val currentOnUndo by rememberUpdatedState(onUndoTrash)
    LaunchedEffect(trashed?.requestId) {
        val outcome = trashed ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        try {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = undo.takeIf { currentOnUndo != null },
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) currentOnUndo?.invoke(outcome)
        } finally {
            currentOnEvent(FilesBrowserEvent.DeleteOutcomeAnnounced(outcome))
        }
    }
}

@Composable
private fun MobileFilesSnackbarSlot(
    hostState: SnackbarHostState,
    selecting: Boolean,
    toolbarClearance: androidx.compose.ui.unit.Dp,
    showingMoveOutcome: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(bottom = if (selecting) toolbarClearance else 0.dp)
            .then(if (showingMoveOutcome) Modifier.testTag(MOBILE_FILES_MOVE_OUTCOME_TAG) else Modifier),
    ) {
        MobileSnackbarHost(
            hostState = hostState,
            modifier = Modifier.testTag(MOBILE_FILES_SNACKBAR_TAG),
        )
    }
}

@Composable
private fun MobileFilesMoveAnnouncement(
    current: FilesFolderState,
    snackbarHostState: SnackbarHostState,
    selecting: Boolean,
    announcedRequestIds: MutableSet<Long>,
    onShowingChange: (Boolean) -> Unit,
) {
    var showing by remember { mutableStateOf(false) }
    val moved = current.moveOutcome?.takeIf {
        current.operation == FilesFolderOperation.Idle && it.status == FilesMoveStatus.MOVED
    }
    val message = moved?.movedMessage()
    val currentOnShowingChange by rememberUpdatedState(onShowingChange)
    LaunchedEffect(selecting, showing) {
        if (selecting && showing) snackbarHostState.currentSnackbarData?.dismiss()
    }
    LaunchedEffect(moved?.requestId) {
        val outcome = moved ?: return@LaunchedEffect
        if (!announcedRequestIds.add(outcome.requestId.value)) return@LaunchedEffect
        val text = message ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        showing = true
        currentOnShowingChange(true)
        try {
            snackbarHostState.showSnackbar(
                message = text,
                duration = SnackbarDuration.Short,
            )
        } finally {
            showing = false
            currentOnShowingChange(false)
        }
    }
}

private val LongSetSaver: Saver<MutableSet<Long>, LongArray> = Saver(
    save = { it.toLongArray() },
    restore = { it.toMutableSet() },
)

@Composable
private fun MobileFilesMissingFolderAnnouncement(
    state: FilesBrowserState,
    snackbarHostState: SnackbarHostState,
    onEvent: (FilesBrowserEvent) -> Unit,
) {
    val missing = state.missingFolder.takeUnless { state.current.content is FilesContent.Loading }
    val message = stringResource(R.string.mobile_files_folder_not_found) + "\n" +
        stringResource(R.string.mobile_state_error_not_found)
    val currentOnEvent by rememberUpdatedState(onEvent)
    val scope = rememberCoroutineScope()
    LaunchedEffect(missing) {
        val notice = missing ?: return@LaunchedEffect
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
        currentOnEvent(FilesBrowserEvent.MissingFolderAnnounced(notice))
    }
}

@Composable
private fun rememberHideWithUndo(
    itemActions: MobileFilesItemActions,
    snackbarHostState: SnackbarHostState,
): ((ContinueWatchingEntry) -> Unit)? {
    val remove by rememberUpdatedState(itemActions.onRemoveFromContinueWatching)
    val scope = rememberCoroutineScope()
    val removed = stringResource(R.string.mobile_files_continue_watching_removed)
    val undo = stringResource(R.string.mobile_files_undo)
    val hide = remember(scope, snackbarHostState, removed, undo) {
        { entry: ContinueWatchingEntry ->
            val restore = remove?.invoke(entry)
            if (restore != null) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(removed, undo, duration = SnackbarDuration.Long)
                    if (result == SnackbarResult.ActionPerformed) restore()
                }
            }
        }
    }
    return hide.takeIf { itemActions.onRemoveFromContinueWatching != null }
}

private fun shareOutsideViewer(share: ((FilesItem) -> Unit)?, inViewer: Boolean): ((FilesItem) -> Unit)? =
    if (inViewer) null else share

@Composable
private fun MobileFilesActionsRequests(
    fileOpening: MobileFilesOpening?,
    items: List<FilesItem>,
    enabled: Boolean,
    onOpenSheet: (MobileFilesActionsRequest) -> Unit,
) {
    val currentItems by rememberUpdatedState(items)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnOpenSheet by rememberUpdatedState(onOpenSheet)
    val requests = fileOpening?.actionsRequests ?: return
    LaunchedEffect(requests) {
        requests.collect { request ->
            if (currentEnabled && currentItems.any { it.id == request.id }) currentOnOpenSheet(request)
        }
    }
}

@Composable
internal fun MobileFilesNoticeHost(notices: Flow<MobileFilesNotice>, modifier: Modifier = Modifier) {
    val hostState = remember { SnackbarHostState() }
    MobileFilesNotices(notices, hostState)
    MobileSnackbarHost(hostState, modifier)
}

@Composable
private fun MobileFilesNotices(notices: Flow<MobileFilesNotice>, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(notices) {
        notices.collect { notice ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = notice.text(context),
                actionLabel = notice.action?.let { resources.getString(notice.actionLabel) },
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) notice.action?.invoke()
        }
    }
}

internal fun FilesBrowserState.sharedByName(): String? {
    val path = stack.drop(stack.indexOfLast { it.openedFrom != null }.coerceAtLeast(0))
    return path.zipWithNext().lastOrNull { (parent, child) ->
        parent.content.items().any { it.id == child.folder.id && it.folderType == PutioFolderType.SHARED_FRIEND }
    }?.second?.folder?.name
}

@Composable
private fun MobileEmptyFilesContent(
    paging: FilesPaging,
    pagingEnabled: Boolean,
    onEvent: (FilesBrowserEvent) -> Unit,
    onNewFolder: (() -> Unit)?,
) {
    LoadNextPageNow(
        nextPage = (paging as? FilesPaging.Available)?.takeIf { pagingEnabled },
        onLoadNextPage = { onEvent(FilesBrowserEvent.LoadNextPage) },
    )
    Column(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val viewportHeight = maxHeight
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                MobileFilesEmptyState(
                    glyph = PutioEmptyGlyph.EmptyFolder,
                    headline = stringResource(R.string.mobile_files_empty_title),
                    message = stringResource(R.string.mobile_files_empty_message),
                    modifier = Modifier.heightIn(min = viewportHeight),
                    action = onNewFolder?.let { create -> { MobileNewFolderButton(onClick = create) } },
                )
            }
        }
        MobileFilesPaging(
            paging = paging,
            enabled = pagingEnabled,
            onEvent = onEvent,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MobileFilesOperationStatus(operation: FilesFolderOperation) {
    when (operation) {
        FilesFolderOperation.Idle -> Unit
        is FilesFolderOperation.Loading -> {
            val messageResource = operation.progressMessage()
            if (messageResource != null) {
                val message = stringResource(messageResource)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(20.dp)
                            .clearAndSetSemantics {},
                        strokeWidth = 2.dp,
                    )
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        is FilesFolderOperation.Failed -> Unit
    }
}

@Composable
private fun MobileFilesOperationFailure(operation: FilesFolderOperation, autoRetry: Boolean, onRetry: () -> Unit) {
    val failed = operation as? FilesFolderOperation.Failed ?: return
    val offlineReread = failed.phase == FilesFolderOperationPhase.RELOADING &&
        failed.failure.isUnreachable
    if (autoRetry && offlineReread) RetryWhenOnline(failed, onRetry)
    MobileInlineError(
        message = failed.failure.mobileUnknownMessage(stringResource(failed.failureMessage())),
        onRetry = onRetry,
        retryLabel = stringResource(failed.retryLabel()),
        retryModifier = Modifier.testTag(MOBILE_FILES_OPERATION_RETRY_TAG),
    )
}

@StringRes
private fun FilesFolderOperation.Loading.progressMessage(): Int? =
    when (val intent = intent) {
        FilesFolderOperationIntent.Refresh -> null
        is FilesFolderOperationIntent.Sort -> R.string.mobile_files_sorting
        is FilesFolderOperationIntent.Rename ->
            if (phase == FilesFolderOperationPhase.RENAMING) {
                R.string.mobile_files_renaming
            } else {
                R.string.mobile_files_rename_reloading
            }
        is FilesFolderOperationIntent.Delete -> when (phase) {
            FilesFolderOperationPhase.DELETING ->
                if (intent.mode == FilesDeleteMode.TRASH) {
                    R.string.mobile_files_deleting
                } else {
                    R.string.mobile_files_deleting_permanently
                }
            FilesFolderOperationPhase.CHECKING_DELETE -> R.string.mobile_files_delete_checking
            else -> R.string.mobile_files_delete_reloading
        }
        is FilesFolderOperationIntent.Move -> when (phase) {
            FilesFolderOperationPhase.MOVING -> R.string.mobile_files_moving
            FilesFolderOperationPhase.CHECKING_MOVE -> R.string.mobile_files_move_checking
            else -> R.string.mobile_files_move_reloading
        }
    }

@StringRes
private fun FilesFolderOperation.Failed.failureMessage(): Int =
    when {
        intent is FilesFolderOperationIntent.Move ->
            if (phase == FilesFolderOperationPhase.RELOADING) {
                R.string.mobile_files_move_reload_error
            } else {
                R.string.mobile_files_move_unknown
            }
        intent is FilesFolderOperationIntent.Delete ->
            if (phase == FilesFolderOperationPhase.RELOADING) {
                R.string.mobile_files_delete_reload_error
            } else {
                R.string.mobile_files_delete_unknown
            }
        intent == FilesFolderOperationIntent.Refresh -> R.string.mobile_files_refresh_error
        phase == FilesFolderOperationPhase.PERSISTING_SORT -> R.string.mobile_files_sort_error
        phase == FilesFolderOperationPhase.RENAMING -> R.string.mobile_files_rename_error
        intent is FilesFolderOperationIntent.Rename -> R.string.mobile_files_rename_reload_error
        else -> R.string.mobile_files_reload_error
    }

@StringRes
private fun FilesFolderOperation.Failed.retryLabel(): Int =
    if ((intent is FilesFolderOperationIntent.Delete || intent is FilesFolderOperationIntent.Move) &&
        phase != FilesFolderOperationPhase.RELOADING
    ) {
        R.string.mobile_files_check_status
    } else {
        R.string.mobile_action_retry
    }

@Composable
internal fun MobileFilesRetryStatus(
    message: String,
    reason: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MobileInlineError(
        message = listOfNotNull(message, reason).joinToString(" "),
        onRetry = onRetry,
        modifier = modifier,
        retryModifier = Modifier.testTag(MOBILE_FILES_OUTCOME_RETRY_TAG),
    )
}

@Composable
private fun MobileFilesDeleteStatus(outcome: FilesDeleteOutcome, onRetry: (() -> Unit)?) {
    val message = outcome.statusMessage(retryable = onRetry != null)
    if (message != null && onRetry != null) {
        MobileFilesRetryStatus(message, outcome.failure?.mobileMessage(), onRetry)
    } else if (message != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (outcome.status != FilesDeleteStatus.NO_LONGER_AVAILABLE) {
                outcome.failure?.let {
                    Text(
                        it.mobileMessage(),
                        color = PutioDesignTokens.redTextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilesDeleteOutcome.statusMessage(retryable: Boolean): String? {
    val many = itemCount > 1
    return when (status) {
        FilesDeleteStatus.NO_LONGER_AVAILABLE -> if (many) {
            pluralStringResource(R.plurals.mobile_files_delete_unavailable_many, itemCount, itemCount)
        } else {
            stringResource(R.string.mobile_files_delete_unavailable, itemName)
        }
        FilesDeleteStatus.STILL_PRESENT -> if (retryable) {
            pluralStringResource(R.plurals.mobile_files_delete_still_present_retry_many, remainingCount, remainingCount)
        } else if (many) {
            pluralStringResource(R.plurals.mobile_files_delete_still_present_many, remainingCount, remainingCount)
        } else {
            stringResource(R.string.mobile_files_delete_still_present, itemName)
        }
        FilesDeleteStatus.SKIPPED -> if (many) {
            if (remainingCount > 0) {
                pluralStringResource(R.plurals.mobile_files_delete_skipped_many, remainingCount, remainingCount)
            } else {
                pluralStringResource(R.plurals.mobile_files_delete_unavailable_many, itemCount, itemCount)
            }
        } else {
            stringResource(R.string.mobile_files_delete_skipped, itemName)
        }
        FilesDeleteStatus.CHECKING, FilesDeleteStatus.UNKNOWN, FilesDeleteStatus.TOO_LARGE_FOR_TRASH -> null
    }
}

@Composable
private fun MobileFilesList(
    folderId: FilesItemId,
    content: FilesContent.Ready,
    headers: MobileFilesHeaders,
    onPlayEntry: (ContinueWatchingEntry) -> Unit,
    onRemoveEntry: ((ContinueWatchingEntry) -> Unit)?,
    rowText: RowText<FilesItem, FilesRowText>,
    pinnedRows: MobilePinnedRows,
    revealItemId: FilesItemId?,
    pagingEnabled: Boolean,
    onEvent: (FilesBrowserEvent) -> Unit,
    onPlayMedia: (FilesItem) -> Unit,
    onActions: (FilesItem) -> Unit,
    hasActions: (FilesItem) -> Boolean,
    operation: FilesFolderOperation,
    downloads: DownloadsState,
    onItemFocusChanged: (FilesItemId, Boolean) -> Unit,
    fileDragOut: MobileFileDragOut?,
    onDragStarted: () -> Unit,
    fileOpening: MobileFilesOpening?,
    selection: MobileFilesListSelection? = null,
    onStartSelection: ((FilesItem) -> Unit)? = null,
) {
    val viewport = LocalMobileFilesViewports.current.latest(content) ?: content.viewport
    val headerCount = headers.itemCount
    val atTop = viewport == FilesViewportPosition() && revealItemId == null
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (atTop) 0 else viewport.firstVisibleItemIndex + headerCount,
        initialFirstVisibleItemScrollOffset = viewport.firstVisibleItemScrollOffset,
    )
    RevealAsyncHeadersAtTopEffect(listState, headerCount, revealItemId)
    RevealCreatedFolderEffect(
        listState = listState,
        folderId = folderId,
        content = content,
        operation = operation,
        headerCount = headerCount,
        createdFolder = LocalMobileFilesCreatedFolder.current,
        onEvent = onEvent,
    )
    val currentHeaderCount by rememberUpdatedState(headerCount)
    val keyboardFocus = rememberFilesKeyboardFocus(content.items, viewport.firstVisibleItemIndex)
    val currentOnEvent by rememberUpdatedState(onEvent)
    val pendingItemIds = operation.pendingItemIds()
    val actionsEnabled = operation.canStartOperation

    LaunchedEffect(listState) {
        snapshotFlow {
            if (listState.isScrollInProgress) {
                null
            } else {
                val index = listState.firstVisibleItemIndex - currentHeaderCount
                FilesViewportPosition(
                    firstVisibleItemIndex = index.coerceAtLeast(0),
                    firstVisibleItemScrollOffset = if (index < 0) 0 else listState.firstVisibleItemScrollOffset,
                )
            }
        }
            .filterNotNull()
            .drop(1)
            .distinctUntilChanged()
            .collect { currentOnEvent(FilesBrowserEvent.ViewportChanged(it)) }
    }

    LoadNextPageNearEnd(
        listState = listState,
        nextPage = (content.paging as? FilesPaging.Available)?.takeIf { pagingEnabled },
        onLoadNextPage = { currentOnEvent(FilesBrowserEvent.LoadNextPage) },
    )

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag(MOBILE_FILES_LIST_TAG),
        contentPadding = selection?.let { PaddingValues(top = 8.dp, bottom = it.bottomClearance) } ?: PaddingValues(),
    ) {
        mobileFilesHeaderItems(headers, pinnedRows, onPlayEntry, onRemoveEntry, hidden = selection != null)
        itemsIndexed(
            items = content.items,
            key = { _, item -> item.id.value },
            contentType = { _, _ -> "row" },
        ) { index, item ->
            MobileFilesListRow(
                item = item,
                takeEntryFocus = keyboardFocus.takesEntry(index),
                onEntryFocused = keyboardFocus::entered,
                fileDragOut = fileDragOut,
                onDragStarted = onDragStarted,
                onFocusChanged = { focused ->
                    keyboardFocus.onRowFocus(item.id, index, focused)
                    onItemFocusChanged(item.id, focused)
                },
            ) { rowModifier ->
                MobileFilesRow(
                    item = item,
                    modifier = rowModifier,
                    highlighted = item.id == revealItemId,
                    selected = item.id == fileOpening?.selectedFileId,
                    downloadStatus = downloads.rowStatus(item.id),
                    onActions = if (hasActions(item)) { { onActions(item) } } else null,
                    actionsEnabled = actionsEnabled,
                    onLongClick = onStartSelection?.takeIf { actionsEnabled && item.id.value > 0L }
                        ?.let { start -> { start(item) } },
                    onLongClickLabel = stringResource(R.string.mobile_files_select),
                    onClick = rowClick(item, fileOpening, onEvent, onPlayMedia)
                        .takeUnless { item.id in pendingItemIds },
                    onClickLabel = rowClickLabel(item, fileOpening),
                    checked = selection?.let { item.id in it.checked },
                    onCheckedChange = selection?.takeIf { item.id.value > 0L }?.let { { it.onToggle(item) } },
                    text = rowText[item],
                )
            }
        }
        if (content.paging != FilesPaging.Complete) {
            item(key = FILES_PAGING_ITEM_KEY, contentType = "paging") {
                MobileFilesPaging(
                    paging = content.paging,
                    enabled = pagingEnabled,
                    onEvent = onEvent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun RevealAsyncHeadersAtTopEffect(
    listState: LazyListState,
    headerCount: Int,
    revealItemId: FilesItemId?,
) {
    val state = remember(listState) { AsyncHeaderTopState(headerCount) }
    SideEffect {
        if (headerCount != state.previousHeaderCount) {
            val delta = headerCount - state.previousHeaderCount
            state.previousHeaderCount = headerCount
            val atTopBeforeLayout = Snapshot.withoutReadObservation {
                !listState.isScrollInProgress &&
                    listState.firstVisibleItemIndex == 0 &&
                    listState.firstVisibleItemScrollOffset == 0
            }
            state.pendingRevealDelta = if (delta > 0 && revealItemId == null && atTopBeforeLayout) delta else 0
        }
    }
    LaunchedEffect(listState, headerCount) {
        val delta = state.pendingRevealDelta
        if (delta <= 0) return@LaunchedEffect
        state.pendingRevealDelta = 0
        withFrameNanos {}
        if (!listState.isScrollInProgress &&
            listState.firstVisibleItemIndex == delta &&
            listState.firstVisibleItemScrollOffset == 0
        ) {
            listState.scrollToItem(0)
        }
    }
}

private class AsyncHeaderTopState(var previousHeaderCount: Int) {
    var pendingRevealDelta: Int = 0
}

@Composable
private fun RevealCreatedFolderEffect(
    listState: LazyListState,
    folderId: FilesItemId,
    content: FilesContent.Ready,
    operation: FilesFolderOperation,
    headerCount: Int,
    createdFolder: MobileFilesCreatedFolder?,
    onEvent: (FilesBrowserEvent) -> Unit,
) {
    val pending = createdFolder?.pending
    val currentOnEvent by rememberUpdatedState(onEvent)
    LaunchedEffect(listState, folderId, content.items, content.paging, operation, headerCount, pending) {
        val created = pending ?: return@LaunchedEffect
        if (created.parentId != null && created.parentId != folderId) return@LaunchedEffect
        val itemIndex = content.items.indexOfFirst { it.id == created.id }
        if (itemIndex < 0) {
            createdFolder.revealMissing(folderId, created.id, content.paging, operation, currentOnEvent)
            return@LaunchedEffect
        }
        withFrameNanos {}
        val targetIndex = itemIndex + headerCount
        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
        val fullyVisible = visible != null &&
            visible.offset >= listState.layoutInfo.viewportStartOffset &&
            visible.offset + visible.size <= listState.layoutInfo.viewportEndOffset
        if (!fullyVisible) {
            listState.scrollToItem(targetIndex)
        }
        createdFolder.consume(created.id)
    }
}

private fun rowClick(
    item: FilesItem,
    fileOpening: MobileFilesOpening?,
    onEvent: (FilesBrowserEvent) -> Unit,
    onPlayMedia: (FilesItem) -> Unit,
): (() -> Unit)? =
    when {
        item.isFolder -> {
            { onEvent(FilesBrowserEvent.OpenFolder(item.id)) }
        }
        fileOpening != null && item.id.value > 0L -> {
            { fileOpening.onOpenFile(item) }
        }
        item.isPlayable -> {
            { onPlayMedia(item) }
        }
        else -> null
    }

private fun openPinned(
    item: FilesItem,
    folder: FilesFolderState,
    fileOpening: MobileFilesOpening?,
    onEvent: (FilesBrowserEvent) -> Unit,
    onPlayMedia: (FilesItem) -> Unit,
) {
    val listedClick =
        if (folder.content.items().any { it.id == item.id }) rowClick(item, fileOpening, onEvent, onPlayMedia) else null
    val reveal = if (!item.isFolder && item.parentId == folder.folder.id) {
        FilesBrowserEvent.RevealItem(folder.folder.id, item.id)
    } else {
        FilesBrowserEvent.OpenExternalItem(item, FilesOpenOrigin.HOME)
    }
    when {
        listedClick != null -> listedClick()
        item.isPlayable && fileOpening?.showsDetail != true -> onPlayMedia(item)
        else -> {
            if (!item.isFolder) fileOpening?.onOpenWhenRevealed?.invoke(item.id)
            onEvent(reveal)
        }
    }
}

@Composable
private fun rowClickLabel(item: FilesItem, fileOpening: MobileFilesOpening?): String? =
    when {
        item.isFolder -> stringResource(R.string.mobile_files_open_folder, item.name)
        fileOpening?.showsDetail == true -> stringResource(R.string.mobile_files_show_details, item.name)
        item.isPlayable -> stringResource(R.string.mobile_files_play_media, item.name)
        fileOpening != null -> stringResource(R.string.mobile_files_open_folder, item.name)
        else -> null
    }

@Stable
internal class FilesKeyboardFocus(
    entryIndex: Int,
    entryPending: Boolean,
    private val lastFocusedId: MutableState<Long?>,
) {
    private var entryIndex by mutableIntStateOf(entryIndex)
    private var entryPending by mutableStateOf(entryPending)
    private var focusedRow: FilesItemId? = null
    private var lastFocusedIndex: Int? = null

    fun takesEntry(index: Int): Boolean = entryPending && index == entryIndex

    fun entered() {
        entryPending = false
    }

    fun onRowFocus(id: FilesItemId, index: Int, focused: Boolean) {
        if (focused) {
            lastFocusedIndex = index
            lastFocusedId.value = id.value
        }
        focusedRow = focusedRow.afterFocusChange(id, focused)
    }

    fun afterListingChange(keyboardInput: Boolean, items: List<FilesItem>) {
        val index = lastFocusedIndex?.takeIf { keyboardInput && items.isNotEmpty() } ?: return
        val left = items.none { it.id.value == lastFocusedId.value }
        val rowHoldsFocus = focusedRow?.let { row -> items.any { it.id == row } } == true
        if (left && !rowHoldsFocus) {
            focusedRow = null
            entryIndex = index.coerceAtMost(items.lastIndex)
            entryPending = true
        }
    }
}

@Composable
private fun rememberFilesKeyboardFocus(items: List<FilesItem>, firstVisibleIndex: Int): FilesKeyboardFocus {
    val keyboardInput = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val lastFocusedId = rememberSaveable { mutableStateOf<Long?>(null) }
    val focus = remember {
        val entry = items.indexOfFirst { it.id.value == lastFocusedId.value }.takeIf { it >= 0 } ?: firstVisibleIndex
        FilesKeyboardFocus(entry, keyboardInput, lastFocusedId)
    }
    LaunchedEffect(items) {
        withFrameNanos {}
        focus.afterListingChange(keyboardInput, items)
    }
    return focus
}

@Composable
private fun MobileFilesListRow(
    item: FilesItem,
    takeEntryFocus: Boolean,
    onEntryFocused: () -> Unit,
    fileDragOut: MobileFileDragOut?,
    onDragStarted: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    row: @Composable (Modifier) -> Unit,
) {
    val entryFocus = if (takeEntryFocus) remember { FocusRequester() } else null
    entryFocus?.let { requester ->
        LaunchedEffect(requester) {
            requester.requestFocus()
            onEntryFocused()
        }
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val shadowBackground = MaterialTheme.colorScheme.inverseSurface.toArgb()
    val shadowForeground = MaterialTheme.colorScheme.inverseOnSurface.toArgb()
    val startDrag = rememberUpdatedState {
        val shadow =
            MobileFileDragShadow(item.name, density.density, density.fontScale, shadowBackground, shadowForeground)
        if (fileDragOut?.start(view, item, shadow) == true) onDragStarted()
    }
    val draggable = fileDragOut != null && !item.isFolder && item.id.value > 0L
    Box(Modifier.mobileFileDragSource(draggable) { startDrag.value() }) {
        row(
            Modifier
                .then(entryFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                .onFocusChanged { onFocusChanged(it.hasFocus) },
        )
    }
}

private fun FilesFolderOperation.pendingItemIds(): Set<FilesItemId> {
    val (intent, phase) = when (this) {
        is FilesFolderOperation.Loading -> intent to phase
        is FilesFolderOperation.Failed -> intent to phase
        FilesFolderOperation.Idle -> return emptySet()
    }
    return when (intent) {
        is FilesFolderOperationIntent.Rename ->
            setOfNotNull(intent.itemId.takeIf { phase == FilesFolderOperationPhase.RELOADING })
        is FilesFolderOperationIntent.Delete -> intent.itemIds.toSet()
        is FilesFolderOperationIntent.Move -> intent.itemIds.toSet()
        else -> emptySet()
    }
}

@Composable
private fun MobileFilesPaging(
    paging: FilesPaging,
    enabled: Boolean,
    onEvent: (FilesBrowserEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (paging) {
        is FilesPaging.Available ->
            Box(
                modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextButton(
                    onClick = { onEvent(FilesBrowserEvent.LoadNextPage) },
                    enabled = enabled,
                    modifier = Modifier.testTag(MOBILE_FILES_PAGING_ACTION_TAG),
                ) {
                    Text(stringResource(R.string.mobile_files_load_more))
                }
            }

        is FilesPaging.Loading ->
            Row(
                modifier = modifier
                    .padding(16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .clearAndSetSemantics {},
                    strokeWidth = 2.dp,
                )
                Text(stringResource(R.string.mobile_files_loading_more))
            }

        is FilesPaging.Failed ->
            Column(
                modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = paging.failure.mobileUnknownMessage(stringResource(R.string.mobile_files_paging_error)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = { onEvent(FilesBrowserEvent.Retry) },
                    enabled = enabled,
                    modifier = Modifier.testTag(MOBILE_FILES_PAGING_ACTION_TAG),
                ) {
                    Text(stringResource(R.string.mobile_action_retry))
                }
            }

        FilesPaging.Complete -> Unit
    }
}

@Composable
internal fun FilesFailure.mobileMessage(): String {
    val failure = this as? PutioFailure
    val apiReason = failure?.apiReason
    if (apiReason != null) return apiReason
    val fallback = stringResource(mobileMessageResource())
    return failure?.mobileUnknownMessage(fallback) ?: fallback
}

@StringRes
internal fun FilesFailure.mobileMessageResource(): Int =
    when (this) {
        FilesFailure.NavigationBlocked -> R.string.mobile_navigation_blocked
        is PutioFailure.AuthenticationRequired -> R.string.mobile_state_error_session
        is PutioFailure.ApiRejected if isNotFound -> R.string.mobile_state_error_not_found
        is PutioFailure.AccessDenied -> R.string.mobile_state_error_forbidden
        is PutioFailure.RateLimited -> R.string.mobile_state_error_rate_limited
        is PutioFailure.ServerUnavailable -> R.string.mobile_state_error_unavailable
        is PutioFailure.NetworkUnavailable,
        is PutioFailure.Timeout,
        -> R.string.mobile_state_error_message
        is PutioFailure.ApiRejected,
        is PutioFailure.InvalidResponse,
        is PutioFailure.Misconfigured,
        is PutioFailure.Unexpected,
        -> R.string.mobile_state_error_unavailable
    }

private const val FILES_PAGING_ITEM_KEY = "files-paging"
