package io.putdotio.android.tv.trash

import android.content.res.Resources
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import io.putdotio.android.R
import io.putdotio.android.design.Identity
import io.putdotio.android.design.RowText
import io.putdotio.android.design.fileTypeIconRes
import io.putdotio.android.design.rememberRowText
import io.putdotio.android.files.formatFileSize
import io.putdotio.android.trash.TrashContent
import io.putdotio.android.trash.TrashItem
import io.putdotio.android.trash.trashDaysLeft
import io.putdotio.android.tv.KeepTopWhenRowsArriveAbove
import io.putdotio.android.tv.ProvideMiddleCuts
import io.putdotio.android.tv.TvAutoPaging
import io.putdotio.android.tv.TvFocusedItem
import io.putdotio.android.tv.TvItemRequesters
import io.putdotio.android.tv.TvListPaging
import io.putdotio.android.tv.TvListRow
import io.putdotio.android.tv.TvListRowMeta
import io.putdotio.android.tv.TvRowMeta
import io.putdotio.android.tv.TvRowMetaPart
import io.putdotio.android.tv.bringIntoComposition
import io.putdotio.android.tv.composes
import io.putdotio.android.tv.focusRequesterIf
import io.putdotio.android.tv.holdAtPendingEnd
import io.putdotio.android.tv.isNearEnd
import io.putdotio.android.tv.keepsHeldFocusInView
import io.putdotio.android.tv.paneSection
import io.putdotio.android.tv.tracksFocusedItem
import java.time.LocalDate
import kotlinx.coroutines.flow.first

internal const val TV_TRASH_LIST_TAG = "tv-trash-list"
internal const val TV_TRASH_ROW_TAG = "tv-trash-row"

@Composable
internal fun rememberTvTrashRowMeta(items: List<TrashItem>): RowText<TrashItem, TvRowMeta> {
    val resources = LocalResources.current
    val today = LocalTrashToday.current
    val currentToday by rememberUpdatedState(today)
    return rememberRowText(
        items,
        resources,
        key = { it.id.value },
        placeholder = TvRowMeta.Pending,
        refresh = today,
    ) {
        it.rowMeta(resources, currentToday)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvTrashList(
    content: TrashContent.Loaded,
    pagingEnabled: Boolean,
    rowMeta: RowText<TrashItem, TvRowMeta>,
    restoreRowId: Long?,
    onChoose: (TrashItem) -> Unit,
    onRowFocusChanged: (TrashItem, Boolean) -> Unit,
    onNextPage: () -> Unit,
    onRetry: () -> Unit,
    focus: TvTrashListFocus,
    modifier: Modifier = Modifier,
) {
    val items = content.items
    val names = remember(Identity(items)) { items.map { it.name } }
    val rows = remember { TrashRowFocus() }
    val pagingFocus = remember { FocusRequester() }
    val pagingHeldFocus = remember { mutableStateOf(false) }
    val handOffToLastRow = remember { mutableStateOf(false) }
    val pagingShown = content.showsPaging
    val pagingRetryShown by rememberUpdatedState(content.pageFailure != null && !content.isLoadingMore)
    TvTrashPagingHandOff(content.pageFailure == null, pagingHeldFocus, handOffToLastRow)
    val listState = rememberLazyListState()
    val rowsHoldFocus = remember { mutableStateOf(false) }
    val focused = remember { TvFocusedItem() }
    listState.KeepTopWhenRowsArriveAbove(items.firstOrNull()?.id?.value) { rowsHoldFocus.value }
    val restoreIndex = remember(Identity(items)) { items.indexOfFirst { it.id.value == restoreRowId } }
    TvAutoPaging(
        page = content.takeIf { pagingEnabled && it.mayLoadNextPage && !focus.dialogShowing.value },
        onLoadMore = onNextPage,
        nearEnd = { listState.isNearEnd(items.lastIndex) },
    )
    LaunchedEffect(listState) {
        val anchorIndex = listState.firstVisibleItemIndex
        if (!listState.awaitMountTarget(items, restoreIndex, anchorIndex, pagingShown)) return@LaunchedEffect
        withFrameNanos {}
        if (!mayPlaceFocus(focus.paneHasFocus, focus.dialogShowing)) return@LaunchedEffect
        if (restoreIndex >= 0) rows.restore.requestFocus() else focus.list.requestFocus()
    }
    val heldRowId = remember { mutableStateOf<Long?>(null) }
    val nextRowId = remember { mutableStateOf<Long?>(null) }
    val nextIndex = items.indexOfFirst { it.id.value == nextRowId.value }
    TvTrashHeldRowLeaves(items, heldRowId, nextRowId, listState, focus, rows.next)
    TvTrashLastRowHandOff(items, handOffToLastRow, listState, focus, rows.last)
    ProvideMiddleCuts(names) {
        LazyColumn(
            state = listState,
            modifier = modifier
                .fillMaxWidth()
                .paneSection(focus.owner, focus.list)
                .focusRequester(focus.list)
                .onFocusChanged { rowsHoldFocus.value = it.hasFocus }
                .keepsHeldFocusInView(listState, focused)
                .focusRestorer {
                    val lastId = items.lastOrNull()?.id?.value
                        ?: return@focusRestorer if (content.pageFailure != null) pagingFocus else FocusRequester.Default
                    listState.restoreTarget(
                        rows, lastId, nextRowId.value, items.getOrNull(restoreIndex)?.id?.value, handOffToLastRow.value,
                    )
                }
                .focusGroup()
                .testTag(TV_TRASH_LIST_TAG),
        ) {
            itemsIndexed(items, key = { _, item -> item.id.value }, contentType = { _, _ -> "row" }) { index, item ->
                TvTrashRow(
                    item = item,
                    meta = rowMeta[item],
                    onClick = { onChoose(item) },
                    showsFocus = !focus.dialogShowing.value,
                    modifier = with(rows) {
                        Modifier
                            .tracksFocusedItem(focused, item.id.value)
                            .focusRequester(anchors.of(item.id.value))
                            .requesters(index, items.lastIndex, restoreIndex, content.pagePending)
                            .focusRequesterIf(index == nextIndex, next)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    heldRowId.value = item.id.value
                                    nextRowId.value = null
                                }
                                onRowFocusChanged(item, it.isFocused)
                            }
                    },
                )
            }
            if (pagingShown) {
                item(key = TV_TRASH_PAGING_KEY, contentType = "paging") {
                    TvTrashPaging(
                        content = content,
                        onRetry = onRetry,
                        buttonModifier = Modifier
                            .tracksFocusedItem(focused, TV_TRASH_PAGING_KEY)
                            .focusRequester(pagingFocus)
                            .onFocusChanged {
                                if (it.isFocused || pagingRetryShown) pagingHeldFocus.value = it.isFocused
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvTrashPagingHandOff(
    pageCleared: Boolean,
    pagingHeldFocus: MutableState<Boolean>,
    handOffToLastRow: MutableState<Boolean>,
) {
    LaunchedEffect(pageCleared, pagingHeldFocus.value) {
        if (pageCleared && pagingHeldFocus.value) {
            pagingHeldFocus.value = false
            handOffToLastRow.value = true
        }
    }
}

@Composable
private fun TvTrashHeldRowLeaves(
    items: List<TrashItem>,
    heldRowId: MutableState<Long?>,
    nextRowId: MutableState<Long?>,
    listState: LazyListState,
    focus: TvTrashListFocus,
    nextRow: FocusRequester,
) {
    val shown = remember { mutableStateOf(items) }
    LaunchedEffect(Identity(items)) {
        val before = shown.value
        shown.value = items
        val held = heldRowId.value ?: return@LaunchedEffect
        if (items.isEmpty() || items.any { it.id.value == held }) return@LaunchedEffect
        heldRowId.value = null
        val target = before.survivorAfter(held, items) ?: items.first()
        val index = items.indexOf(target)
        nextRowId.value = target.id.value
        if (!focus.owner.owns(focus.list) || !mayPlaceFocus(focus.paneHasFocus, focus.dialogShowing)) {
            return@LaunchedEffect
        }
        listState.bringIntoComposition(target.id.value, index)
        withFrameNanos {}
        if (mayPlaceFocus(focus.paneHasFocus, focus.dialogShowing) && focus.owner.owns(focus.list)) {
            nextRow.requestFocus()
        }
    }
}

private fun List<TrashItem>.survivorAfter(goneId: Long, now: List<TrashItem>): TrashItem? {
    val kept = now.associateBy { it.id }
    val at = indexOfFirst { it.id.value == goneId }
    if (at < 0) return null
    return drop(at + 1).firstNotNullOfOrNull { kept[it.id] }
        ?: take(at).asReversed().firstNotNullOfOrNull { kept[it.id] }
}

@Composable
private fun TvTrashLastRowHandOff(
    items: List<TrashItem>,
    handOffToLastRow: MutableState<Boolean>,
    listState: LazyListState,
    focus: TvTrashListFocus,
    lastRow: FocusRequester,
) {
    LaunchedEffect(handOffToLastRow.value, items.lastOrNull()?.id?.value) {
        if (!handOffToLastRow.value) return@LaunchedEffect
        val lastId = items.lastOrNull()?.id?.value
        if (lastId != null) {
            listState.bringIntoComposition(lastId, items.lastIndex)
            withFrameNanos {}
            if (focus.owner.owns(focus.list) && !lastRow.requestFocus() && !focus.list.requestFocus()) {
                focus.owner.focusHome()
            }
        } else if (focus.owner.owns(focus.list) && !focus.list.requestFocus()) {
            focus.owner.focusHome()
        }
        handOffToLastRow.value = false
    }
}

internal fun mayPlaceFocus(paneHasFocus: State<Boolean>, dialogShowing: State<Boolean>): Boolean =
    paneHasFocus.value && !dialogShowing.value

private class TrashRowFocus {
    val anchors = TvItemRequesters()
    val last = FocusRequester()
    val restore = FocusRequester()
    val next = FocusRequester()

    fun Modifier.requesters(
        index: Int,
        lastIndex: Int,
        restoreIndex: Int,
        pagePending: Boolean,
    ): Modifier =
        this
            .focusRequesterIf(index == lastIndex, last)
            .holdAtPendingEnd(pagePending && index == lastIndex)
            .focusRequesterIf(index == restoreIndex, restore)
}

private fun LazyListState.restoreTarget(
    rows: TrashRowFocus,
    lastId: Long,
    nextId: Long?,
    restoreId: Long?,
    handOffToLastRow: Boolean,
): FocusRequester = when {
    handOffToLastRow && composes(lastId) -> rows.last
    composes(nextId) -> rows.next
    composes(restoreId) -> rows.restore
    else -> rows.anchors.firstComposed(this) { it is Long }
}

private suspend fun LazyListState.awaitMountTarget(
    items: List<TrashItem>,
    restoreIndex: Int,
    anchorIndex: Int,
    pagingShown: Boolean,
): Boolean {
    val restoreKey = items.getOrNull(restoreIndex)?.id?.value
    if (restoreKey != null) bringIntoComposition(restoreKey, restoreIndex)
    val targetKey = restoreKey ?: items.getOrNull(anchorIndex)?.id?.value
        ?: TV_TRASH_PAGING_KEY.takeIf { pagingShown } ?: return false
    snapshotFlow { composes(targetKey) }.first { it }
    return true
}

private val TrashContent.Loaded.pagePending: Boolean
    get() = nextCursor != null && pageFailure == null

private val TrashContent.Loaded.mayLoadNextPage: Boolean
    get() = pagePending && !isBusy

private val TrashContent.Loaded.showsPaging: Boolean
    get() = nextCursor != null || isLoadingMore || pageFailure != null

@Composable
private fun TvTrashRow(
    item: TrashItem,
    meta: TvRowMeta,
    onClick: () -> Unit,
    showsFocus: Boolean,
    modifier: Modifier = Modifier,
) {
    TvListRow(
        glyph = fileTypeIconRes(item.type),
        title = item.name,
        onClick = onClick,
        showsFocus = showsFocus,
        modifier = modifier.testTag(TV_TRASH_ROW_TAG),
    ) { secondary -> TvListRowMeta(meta, secondary) }
}

private fun TrashItem.rowMeta(resources: Resources, today: LocalDate): TvRowMeta {
    val daysLeft = expirationDate?.trashDaysLeft(today)
    return TvRowMeta(
        listOfNotNull(
            TvRowMetaPart(formatFileSize(sizeBytes), mono = true),
            daysLeft?.let { TvRowMetaPart(daysLeftLabel(resources, it)) },
        ),
    )
}

private fun daysLeftLabel(resources: Resources, days: Long): AnnotatedString =
    if (days == 0L) {
        AnnotatedString(resources.getString(R.string.tv_trash_last_day))
    } else {
        val count = days.toInt()
        trashCount(resources, R.plurals.tv_trash_days_left, count)
    }

@Composable
private fun TvTrashPaging(
    content: TrashContent.Loaded,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: Modifier = Modifier,
) {
    TvListPaging(
        failed = content.pageFailure != null && !content.isLoadingMore,
        loadingMore = stringResource(R.string.tv_trash_loading_more),
        error = stringResource(R.string.tv_trash_paging_error),
        retry = stringResource(R.string.tv_state_try_again),
        onRetry = onRetry,
        modifier = modifier,
        buttonModifier = buttonModifier,
    )
}

private const val TV_TRASH_PAGING_KEY = "tv-trash-paging"
