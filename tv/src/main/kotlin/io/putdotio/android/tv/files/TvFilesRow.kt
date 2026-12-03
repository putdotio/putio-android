package io.putdotio.android.tv.files

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.tv.material3.Icon
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.R
import io.putdotio.android.design.fileTypeIconRes
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.formatFileSize
import io.putdotio.android.files.toDisplayDate
import io.putdotio.android.files.updatedAgo
import io.putdotio.android.tv.TV_LIST_ROW_META_ICON
import io.putdotio.android.tv.TvListRow
import io.putdotio.android.tv.TvListRowMeta
import io.putdotio.android.tv.TvRowMeta
import io.putdotio.android.tv.TvRowMetaPart
import io.putdotio.sdk.files.PlaybackState
import io.putdotio.sdk.files.PutioFileType
import io.putdotio.sdk.files.PutioFolderType

internal const val TV_FILES_ROW_TAG = "tv-files-row"

internal sealed interface TvFilesRowPlace {
    data object Listing : TvFilesRowPlace

    data class SearchResult(val folderName: String?) : TvFilesRowPlace
}

internal data class TvFilesRowText(val meta: TvRowMeta, val label: String) {
    companion object {
        val Pending: TvFilesRowText = TvFilesRowText(TvRowMeta.Pending, label = "")
    }
}

internal fun FilesItem.rowText(
    context: Context,
    place: TvFilesRowPlace,
    nowMillis: Long,
    threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
): TvFilesRowText {
    val where = when (place) {
        TvFilesRowPlace.Listing -> metaDate(context, nowMillis)
        is TvFilesRowPlace.SearchResult -> place.folderName
    }
    val parts = listOfNotNull(
        metaSize?.let { TvRowMetaPart(it, mono = true) },
        where?.let { TvRowMetaPart(it, shrinks = true) },
    )
    val meta = TvRowMeta(parts, endsWithDot = playbackState(threshold) != PlaybackState.Unplayed && parts.isNotEmpty())
    return TvFilesRowText(meta, rowLabel(context, place))
}

private fun FilesItem.rowLabel(context: Context, place: TvFilesRowPlace): String =
    when {
        isPlayable -> context.getString(R.string.tv_files_play_media, name)
        place is TvFilesRowPlace.SearchResult -> context.getString(R.string.tv_search_open_result, name)
        isFolder -> context.getString(R.string.tv_files_open_folder, name)
        else -> name
    }

@Composable
internal fun TvFilesRow(
    item: FilesItem,
    text: TvFilesRowText,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onActions: (() -> Unit)? = null,
    showsFocus: Boolean = true,
    place: TvFilesRowPlace = TvFilesRowPlace.Listing,
) {
    val context = LocalContext.current
    val pendingLabel = remember(item, place, context) { lazy { item.rowLabel(context, place) } }
    TvListRow(
        glyph = fileTypeIconRes(item.type),
        title = item.name,
        onClick = onClick,
        onLongClick = onActions,
        trailingIcon = R.drawable.ic_ph_caret_right.takeIf { item.isFolder },
        showsFocus = showsFocus,
        modifier = modifier
            .onKeyEvent { event ->
                if (onActions != null && event.type == KeyEventType.KeyUp && event.key == Key.Menu) {
                    onActions()
                    true
                } else {
                    false
                }
            }
            .semantics { contentDescription = text.label.ifEmpty { pendingLabel.value } }
            .testTag(TV_FILES_ROW_TAG),
    ) { secondary ->
        TvListRowMeta(text.meta, secondary)
        if (text !== TvFilesRowText.Pending) {
            TvPlaybackMark(item, item.playbackState(LocalTvPlayedRules.current.threshold), secondary)
        }
    }
}

@Composable
private fun TvPlaybackMark(item: FilesItem, state: PlaybackState, secondary: Color) {
    val (alpha, label) = when (state) {
        PlaybackState.Unplayed -> return
        is PlaybackState.Started -> TV_STARTED_MARK_ALPHA to R.string.tv_files_started
        PlaybackState.Played -> 1f to R.string.tv_files_played
    }
    val glyph = if (item.type == PutioFileType.AUDIO) R.drawable.ic_ph_headphones else R.drawable.ic_ph_eye
    Icon(
        painter = painterResource(glyph),
        contentDescription = stringResource(label),
        tint = secondary.copy(alpha = secondary.alpha * alpha),
        modifier = Modifier.size(TV_LIST_ROW_META_ICON),
    )
}

private const val TV_STARTED_MARK_ALPHA = 0.55f

internal val FilesItem.metaSize: String?
    get() = formatFileSize(sizeBytes).takeIf { !isFolder || folderType == PutioFolderType.REGULAR }

@Composable
internal fun rememberMetaDate(item: FilesItem): String? {
    val context = LocalContext.current
    return remember(item.updatedAt, item.createdAt, item.type, context) {
        item.metaDate(context, System.currentTimeMillis())
    }
}

internal fun FilesItem.metaDate(context: Context, nowMillis: Long): String? =
    updatedAgo(nowMillis) ?: createdAt.toDisplayDate(context)
