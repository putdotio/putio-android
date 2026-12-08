package io.putdotio.android.tv.files

import androidx.compose.runtime.LaunchedEffect
import io.putdotio.android.files.savedPosition
import io.putdotio.android.files.FilesPlaybackProgress
import io.putdotio.android.playback.R as PlaybackR
import android.content.Context
import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.sp
import io.putdotio.android.PutioFailure
import io.putdotio.android.PutioResult
import io.putdotio.android.R
import io.putdotio.android.design.Identity
import io.putdotio.android.design.PutioTypeScale
import io.putdotio.android.design.LocalBuildDispatcher
import io.putdotio.android.design.RowText
import io.putdotio.android.design.rememberRowText
import io.putdotio.android.files.FilesContent
import io.putdotio.android.files.FilesFolderCounts
import io.putdotio.android.files.FilesFolderOperation
import io.putdotio.android.files.FilesFolderOperationPhase
import io.putdotio.android.files.FilesFolderState
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesRequestId
import io.putdotio.android.files.FilesSubtitleLanguages
import io.putdotio.android.files.FilesSubtitles
import io.putdotio.android.files.items
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.android.tv.TvDetailBody
import io.putdotio.android.tv.TvDetailDivider
import io.putdotio.android.tv.TvSheetOption
import io.putdotio.android.tv.TvDetailFact
import io.putdotio.android.tv.TvPlayStart
import io.putdotio.android.tv.TV_MONO_RUN
import io.putdotio.android.tv.asMonoRun
import io.putdotio.android.tv.focusRequesterIf
import io.putdotio.android.design.R as DesignR
import io.putdotio.sdk.files.PlaybackState
import io.putdotio.sdk.files.PutioFileType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val TV_FILES_DETAIL_PRIMARY_TAG = "tv-files-detail-primary"

internal class TvFilesDetailSources(
    private val folderCounts: FilesFolderCounts? = null,
    private val subtitleLanguages: FilesSubtitleLanguages? = null,
    private val onAuthenticationRequired: suspend () -> Unit = {},
    val thumbnails: TvItemThumbnails = TvItemThumbnails.None,
    private val details: (suspend (FilesItemId) -> PutioResult<FilesItem>)? = null,
    val heal: (FilesItem) -> Unit = {},
) {
    private val durations = mutableMapOf<Long, Double>()
    private val counts = mutableMapOf<Long, String?>()
    private val subtitles = mutableMapOf<Long, String?>()
    private val countListings = mutableMapOf<Long, Any>()
    private val subtitleListings = mutableMapOf<Long, Any>()

    fun knownCount(id: FilesItemId): String? = counts[id.value]

    fun knownDuration(id: FilesItemId): Double? = durations[id.value]

    suspend fun duration(id: FilesItemId): Double? {
        durations[id.value]?.let { return it }
        return when (val result = details?.takeIf { id.value > 0L }?.invoke(id)) {
            null -> null
            is PutioResult.Success -> result.value.playback?.durationSeconds?.also { durations[id.value] = it }
            is PutioResult.Failure -> {
                if (result.failure is PutioFailure.AuthenticationRequired) onAuthenticationRequired()
                null
            }
        }
    }

    fun knownSubtitles(id: FilesItemId): String? = subtitles[id.value]

    fun countSettled(id: FilesItemId, listing: Any): Boolean = countListings[id.value] === listing

    fun subtitlesSettled(id: FilesItemId, listing: Any): Boolean = subtitleListings[id.value] === listing

    suspend fun count(id: FilesItemId, listing: Any, labels: CoroutineDispatcher, label: (Int) -> String): String? =
        if (countSettled(id, listing)) {
            counts[id.value]
        } else {
            folderCounts?.takeIf { id.value >= 0L }?.itemCount(id)?.settle(labels, { it?.let(label) }) {
                counts[id.value] = it
                countListings[id.value] = listing
            }
        }

    suspend fun subtitles(
        id: FilesItemId,
        listing: Any,
        labels: CoroutineDispatcher,
        label: (FilesSubtitles) -> String?,
    ): String? =
        if (subtitlesSettled(id, listing)) {
            subtitles[id.value]
        } else {
            subtitleLanguages?.takeIf { id.value > 0L }?.subtitleLanguages(id)?.settle(labels, label) {
                subtitles[id.value] = it
                subtitleListings[id.value] = listing
            }
        }

    private suspend fun <T> PutioResult<T>.settle(
        labels: CoroutineDispatcher,
        label: (T) -> String?,
        keep: (String?) -> Unit,
    ): String? =
        when (this) {
            is PutioResult.Success -> withContext(labels) { label(value) }.also(keep)
            is PutioResult.Failure -> {
                if (failure is PutioFailure.AuthenticationRequired) onAuthenticationRequired()
                null
            }
        }

    companion object {
        val None = TvFilesDetailSources()
    }
}

@Composable
internal fun rememberTvFilesListing(folder: FilesFolderState): Any {
    val folderId = folder.folder.id.value
    val reads = remember(folderId) { TvFilesListingReads() }
    val completedReads = reads.completedAfter(folder.fullReadRequest())
    return remember(folderId, Identity(folder.content.items()), completedReads) { Any() }
}

private class TvFilesListingReads {
    private var inFlight: FilesRequestId? = null
    private var completed = 0L

    fun completedAfter(read: FilesRequestId?): Long {
        if (read != inFlight) {
            if (inFlight != null) completed++
            inFlight = read
        }
        return completed
    }
}

private fun FilesFolderState.fullReadRequest(): FilesRequestId? {
    val content = content
    val operation = operation
    return when {
        content is FilesContent.Loading -> content.requestId
        operation is FilesFolderOperation.Loading && operation.phase == FilesFolderOperationPhase.RELOADING ->
            operation.requestId
        else -> null
    }
}

@Stable
internal class TvFilesDetailFocus {
    val primary = FocusRequester()
    val secondary = FocusRequester()
    var pressed by mutableStateOf<TvFilesDetailPress?>(null)
    var hasFocus by mutableStateOf(false)
        private set
    val owns = mutableStateOf(false)

    fun onDetailFocusChanged(focused: Boolean) {
        hasFocus = focused
        if (focused) owns.value = true
    }

    fun onListFocusChanged(focused: Boolean) {
        if (focused) owns.value = false
    }

    fun dialogReturn(
        item: FilesItem?,
        secondaryOf: (FilesItem) -> List<TvFilesAction>,
        entry: FocusRequester,
    ): FocusRequester {
        val held = item != null && pressed?.holds(item, secondaryOf(item).size) == true
        return if (owns.value && held) secondary else entry
    }
}

internal data class TvFilesDetailPress(val itemId: Long, val index: Int) {
    fun holds(item: FilesItem, secondaryCount: Int): Boolean = item.id.value == itemId && index < secondaryCount
}

internal fun List<TvFilesAction>.secondary(): List<TvFilesAction> =
    filterNot { it is TvFilesAction.Tile && it != TvFilesAction.StartOver }

internal class TvFilesDetailActions(
    val onOpenFolder: (FilesItem) -> Unit,
    val onPlay: (FilesItem, TvPlayStart) -> Unit,
    val onUnsupported: (FilesItem) -> Unit,
    val secondary: List<TvFilesAction> = emptyList(),
    val onSecondary: (FilesItem, TvFilesAction) -> Unit = { _, _ -> },
    val enabled: TvFilesDetailEnabled = TvFilesDetailEnabled(),
)

internal class TvFilesDetailEnabled(val delete: Boolean = true, val edits: Boolean = true)

internal data class TvFilesDetailText(
    val duration: String?,
    val size: String?,
    val date: String?,
    val resume: AnnotatedString?,
) {
    companion object {
        val Pending: TvFilesDetailText = TvFilesDetailText(duration = null, size = null, date = null, resume = null)
    }
}

internal fun FilesItem.detailText(context: Context, nowMillis: Long): TvFilesDetailText =
    TvFilesDetailText(
        duration = playback?.durationSeconds?.let(::tvClock),
        size = metaSize,
        date = metaDate(context, nowMillis),
        resume = resumePosition(resumePlayback = true)?.let { resumeLabel(context.resources, it) },
    )

@Composable
internal fun rememberTvFilesDetailText(items: List<FilesItem>): RowText<FilesItem, TvFilesDetailText> {
    val context = LocalContext.current
    return rememberRowText(
        items,
        context,
        key = { it.id.value },
        placeholder = TvFilesDetailText.Pending,
        everyMinute = true,
    ) {
        it.detailText(context, System.currentTimeMillis())
    }
}

@Composable
private fun rememberPlayedDetail(
    item: FilesItem,
    sources: TvFilesDetailSources,
    listed: TvFilesDetailText,
): TvFilesDetailText {
    val resources = LocalResources.current
    val played = LocalTvPlayedRules.current
    val loadedDuration by produceState(sources.knownDuration(item.id), item.id, sources) {
        value = sources.knownDuration(item.id)
        if (value == null && item.isPlayable && item.playback?.durationSeconds == null) {
            delay(LOOKUP_DELAY_MILLIS)
            value = sources.duration(item.id)
        }
    }
    val start = item.playback?.startFromSeconds ?: 0.0
    val knownDuration = loadedDuration ?: item.playback?.durationSeconds
    val pastThreshold = savedPosition(start)?.let { played.threshold.reached(it, knownDuration) } == true
    val heal = pastThreshold && played.canMarkPlayed
    LaunchedEffect(item.id, heal) { if (heal) sources.heal(item) }
    val duration = loadedDuration ?: return listed
    val shown = item.copy(playback = FilesPlaybackProgress(start, duration))
    return listed.copy(
        duration = tvClock(duration),
        resume = shown.resumePosition(resumePlayback = true, played.threshold)?.let { resumeLabel(resources, it) },
    )
}

@Composable
internal fun ColumnScope.TvFilesDetail(
    item: FilesItem,
    focus: TvFilesDetailFocus,
    resumePlayback: Boolean,
    sources: TvFilesDetailSources,
    listing: Any,
    actions: TvFilesDetailActions,
    text: RowText<FilesItem, TvFilesDetailText>,
    place: TvFilesRowPlace = TvFilesRowPlace.Listing,
) {
    val resources = LocalResources.current
    val built = rememberPlayedDetail(item, sources, text[item])
    val unknownLanguage = stringResource(PlaybackR.string.playback_subtitle_unknown)
    val labels = LocalBuildDispatcher.current
    val itemCount by produceState(sources.knownCount(item.id), item.id, sources, listing) {
        value = sources.knownCount(item.id)
        if (item.isFolder && !sources.countSettled(item.id, listing)) {
            delay(LOOKUP_DELAY_MILLIS)
            value = sources.count(item.id, listing, labels) {
                resources.getQuantityString(R.plurals.tv_files_item_count, it, it.toString())
            }
        }
    }
    val subtitlesValue by produceState(sources.knownSubtitles(item.id), item.id, sources, listing) {
        value = sources.knownSubtitles(item.id)
        if (item.type == PutioFileType.VIDEO && !sources.subtitlesSettled(item.id, listing)) {
            delay(LOOKUP_DELAY_MILLIS)
            value = sources.subtitles(item.id, listing, labels) { it.label(resources, unknownLanguage) }
        }
    }
    val current by rememberUpdatedState(item)
    val secondary = actions.secondary
    TvDetailBody(
        tile = { TvItemTile(item, sources.thumbnails) },
        key = item.id,
        title = item.name,
        meta = detailMeta(item, built, itemCount),
        facts = detailFacts(subtitlesValue, place),
        rows = { firstRow ->
            TvFilesPrimaryRow(
                item = item,
                resume = item.shownResume(resumePlayback, built.resume, LocalTvPlayedRules.current.threshold),
                actions = actions,
                current = { current },
                modifier = firstRow
                    .focusRequester(focus.primary)
                    .testTag(TV_FILES_DETAIL_PRIMARY_TAG),
            )
            secondary.forEachIndexed { index, action ->
                val delete = action is TvFilesAction.Delete
                val edit = action == TvFilesAction.Rename || action == TvFilesAction.Move
                val pressed = focus.pressed == TvFilesDetailPress(item.id.value, index)
                if (delete) TvDetailDivider()
                TvSheetOption(
                    label = action.label(),
                    detail = null,
                    selected = false,
                    onClick = {
                        focus.pressed = TvFilesDetailPress(current.id.value, index)
                        actions.onSecondary(current, action)
                    },
                    leadingIcon = action.icon(),
                    role = Role.Button,
                    enabled = when {
                        delete -> actions.enabled.delete
                        edit -> actions.enabled.edits
                        else -> true
                    },
                    danger = delete,
                    modifier = Modifier.focusRequesterIf(pressed, focus.secondary),
                )
            }
        },
    )
}

@Composable
private fun detailMeta(item: FilesItem, text: TvFilesDetailText, itemCount: String?): AnnotatedString {
    val watched = stringResource(DesignR.string.playback_state_played)
    val parts = buildList {
        text.duration?.let { add(it.asMonoRun()) }
        itemCount?.let { add(AnnotatedString(it)) }
        text.size?.let { add(it.asMonoRun()) }
        text.date?.let { add(AnnotatedString(it)) }
        if (item.showsPlayed(LocalTvPlayedRules.current.threshold)) add(AnnotatedString(watched))
    }
    return buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            if (index > 0) append(META_SEPARATOR)
            append(part)
        }
    }
}

private fun FilesSubtitles.label(resources: Resources, unknownLanguage: String): String? {
    if (languages.isEmpty()) return null
    val names = languages.joinToString(", ") { it ?: unknownLanguage }
    val files = sidecarFiles.takeIf { it > 0 }?.let {
        resources.getQuantityString(R.plurals.tv_files_detail_subtitle_files, it, it.toString())
    }
    return if (files == null) names else "$names$META_SEPARATOR$files"
}

@Composable
private fun detailFacts(subtitlesValue: String?, place: TvFilesRowPlace): List<TvDetailFact> {
    val folder = stringResource(R.string.tv_files_detail_folder)
    val subtitlesLabel = stringResource(R.string.tv_files_detail_subtitles)
    return listOfNotNull(
        (place as? TvFilesRowPlace.SearchResult)?.folderName?.let { TvDetailFact(folder, it) },
        subtitlesValue?.let { TvDetailFact(subtitlesLabel, it) },
    )
}

@Composable
private fun TvFilesPrimaryRow(
    item: FilesItem,
    resume: AnnotatedString?,
    actions: TvFilesDetailActions,
    current: () -> FilesItem,
    modifier: Modifier = Modifier,
) {
    val action = tvPrimaryAction(
        item = item,
        resume = resume,
        onOpenFolder = { actions.onOpenFolder(current()) },
        onPlay = { actions.onPlay(current(), TvPlayStart.Resume) },
        onOpenFile = { actions.onUnsupported(current()) },
    )
    TvPrimaryRow(action, modifier)
}

@Composable
internal fun TvPrimaryRow(action: TvPrimaryAction, modifier: Modifier = Modifier) {
    TvSheetOption(
        label = action.label.text,
        styledLabel = action.label,
        detail = null,
        selected = false,
        onClick = action.onClick,
        leadingIcon = action.icon,
        role = Role.Button,
        modifier = modifier,
    )
}

@Composable
internal fun tvPrimaryAction(
    item: FilesItem,
    resume: AnnotatedString?,
    onOpenFolder: () -> Unit,
    onPlay: () -> Unit,
    onOpenFile: () -> Unit,
): TvPrimaryAction =
    when {
        item.isFolder -> TvPrimaryAction(
            AnnotatedString(stringResource(R.string.tv_files_detail_open)),
            R.drawable.ic_ph_folder,
            onOpenFolder,
        )
        resume != null -> TvPrimaryAction(resume, DesignR.drawable.ic_ph_play_fill, onPlay)
        item.isPlayable -> TvPrimaryAction(
            AnnotatedString(stringResource(R.string.tv_files_detail_play)),
            DesignR.drawable.ic_ph_play_fill,
            onPlay,
        )
        else -> TvPrimaryAction(
            AnnotatedString(stringResource(R.string.tv_files_detail_open)),
            R.drawable.ic_ph_arrow_square_out,
            onOpenFile,
        )
    }

internal class TvPrimaryAction(
    val label: AnnotatedString,
    @param:DrawableRes val icon: Int,
    val onClick: () -> Unit,
)

internal fun FilesItem.shownResume(
    resumePlayback: Boolean,
    built: AnnotatedString?,
    threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
): AnnotatedString? = built?.takeIf { resumePosition(resumePlayback, threshold) != null }

internal fun resumeLabel(resources: Resources, seconds: Double): AnnotatedString {
    val time = tvClock(seconds)
    return resumeLabel(resources.getString(PlaybackR.string.playback_resume_from, time), time)
}

internal fun FilesItem.showsPlayed(threshold: PlayedThreshold): Boolean =
    playbackState(threshold) == PlaybackState.Played

internal fun FilesItem.resumePosition(
    resumePlayback: Boolean,
    threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
): Double? = playback?.takeIf { resumePlayback && type == PutioFileType.VIDEO }?.resumeSeconds(threshold)

internal fun tvClock(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val secs = total % SECONDS_PER_MINUTE
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, secs)
    } else {
        "%d:%02d".format(minutes, secs)
    }
}

private fun resumeLabel(label: String, time: String): AnnotatedString =
    buildAnnotatedString {
        val start = label.lastIndexOf(time)
        append(label)
        if (start >= 0) {
            addStyle(RESUME_TIME_SPAN, start, start + time.length)
            if (start > 0 && label[start - 1] == ' ') addStyle(RESUME_GAP_SPAN, start - 1, start)
        }
    }

private val RESUME_TIME_SPAN = TV_MONO_RUN.merge(SpanStyle(fontWeight = PutioTypeScale.tvMono.fontWeight))
private val RESUME_GAP_SPAN = SpanStyle(letterSpacing = 2.sp)
private const val META_SEPARATOR = " · "
private const val LOOKUP_DELAY_MILLIS = 300L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
