package io.putdotio.android.playback

import io.putdotio.android.playback.R as PlaybackR
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.PlaybackException
import io.putdotio.android.MobileEmptyState
import io.putdotio.android.MobileErrorState
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.design.PutioEmptyGlyph
import io.putdotio.android.design.PutioEmptyState
import io.putdotio.android.design.putioMono
import io.putdotio.android.downloads.validatedNetwork
import io.putdotio.android.mobileReportedMessage
import io.putdotio.android.mobileStateMessageResource
import io.putdotio.android.mobileUnknownMessage
import io.putdotio.sdk.files.PlaybackConversionState
import kotlin.math.roundToInt

@Composable
private fun DownloadedVideoFailure(message: String, onRetry: () -> Unit, onPlayOnline: () -> Unit) {
    val context = LocalContext.current
    val online by remember(context) { validatedNetwork(context) }.collectAsStateWithLifecycle(false)
    MobilePlayerStateBox {
        PutioEmptyState(
            glyph = PutioEmptyGlyph.CantPlay,
            headline = stringResource(R.string.mobile_playback_error_title),
            message = message,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                MobilePlayerStateAction(stringResource(R.string.mobile_action_retry), onClick = onRetry)
                if (online) {
                    TextButton(onClick = onPlayOnline) {
                        Text(
                            stringResource(R.string.mobile_playback_play_online),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MobilePlaybackFailureState(
    title: String,
    failure: PlaybackFailure,
    onRetry: () -> Unit,
    video: Boolean = false,
    onOpenInVlc: (() -> Unit)? = null,
    onPlayOnline: (() -> Unit)? = null,
) {
    if (onPlayOnline != null) {
        val hint = stringResource(R.string.mobile_playback_error_download)
        DownloadedVideoFailure(failure.formattedMessage(hint, includeUnreported = true), onRetry, onPlayOnline)
        return
    }
    val message = failure.apiReason ?: stringResource(failure.messageResource())
    val needsAnotherPlayer = failure is PlaybackFailure.MediaUnsupported
    val baseMessage = when {
        !video -> message
        needsAnotherPlayer -> stringResource(PlaybackR.string.playback_cant_play_message)
        failure.playerFault -> stringResource(R.string.mobile_playback_error_player)
        else -> message
    }
    val resolvedMessage = failure.formattedMessage(baseMessage, includeUnreported = !needsAnotherPlayer)
    if (!video) {
        if (failure.retryable) {
            MobileErrorState(
                title = title,
                message = resolvedMessage,
                retryLabel = stringResource(R.string.mobile_action_retry),
                onRetry = onRetry,
            )
        } else {
            MobileEmptyState(title = title, message = resolvedMessage)
        }
        return
    }
    val vlc = onOpenInVlc?.takeIf { needsAnotherPlayer || failure.decoderFailure }
    MobilePlayerStateBox {
        PutioEmptyState(
            glyph = PutioEmptyGlyph.CantPlay,
            headline = if (needsAnotherPlayer) stringResource(PlaybackR.string.playback_cant_play_title) else title,
            message = resolvedMessage,
            action = failureActions(onRetry.takeIf { failure.retryable }, vlc),
        )
    }
}

private fun failureActions(retry: (() -> Unit)?, vlc: (() -> Unit)?): (@Composable () -> Unit)? {
    if (retry == null && vlc == null) return null
    return {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            if (retry != null) MobilePlayerStateAction(stringResource(R.string.mobile_action_retry), onClick = retry)
            if (vlc != null) MobilePlayerStateAction(stringResource(R.string.mobile_files_open_in_vlc), onClick = vlc)
        }
    }
}

@Composable
private fun PlaybackFailure.formattedMessage(fallback: String, includeUnreported: Boolean): String {
    val failure = putioFailure ?: return fallback
    return when {
        playerFault -> failure.mobileReportedMessage(fallback)
        includeUnreported -> failure.mobileUnknownMessage(fallback)
        else -> fallback
    }
}

@Composable
internal fun MobileConversionState(
    conversion: PlaybackContent.Conversion,
    onRefresh: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onPlayInVlc: (() -> Unit)? = null,
) {
    PlaybackConversionPolling(conversion, onRefresh)
    val state = conversion.state
    val polling = state == PlaybackConversionState.Queued || state is PlaybackConversionState.Converting
    val running = !conversion.statusCheckFailed && (conversion.starting || polling)
    MobilePlayerStateBox {
        Column(
            Modifier.widthIn(max = CONVERSION_WIDTH).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(PlaybackR.string.playback_conversion_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                conversion.message(running),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (running) MobileConversionProgress(state)
            MobileConversionActions(
                conversion = conversion,
                onRefresh = onRefresh,
                onStart = onStart,
                onCancel = onCancel.takeIf { running || conversion.statusCheckFailed },
                onPlayInVlc = onPlayInVlc,
            )
        }
    }
}

@Composable
private fun MobileConversionActions(
    conversion: PlaybackContent.Conversion,
    onRefresh: () -> Unit,
    onStart: () -> Unit,
    onCancel: (() -> Unit)?,
    onPlayInVlc: (() -> Unit)?,
) {
    val action = when (conversion.action) {
        PlaybackConversionAction.RetryStatusCheck -> R.string.mobile_action_retry to onRefresh
        PlaybackConversionAction.ConvertAgain -> PlaybackR.string.playback_convert_again to onStart
        PlaybackConversionAction.CheckAgain -> PlaybackR.string.playback_check_again to onRefresh
        null -> null
    }
    if (action != null || onPlayInVlc != null || onCancel != null) Spacer(Modifier.height(14.dp))
    if (action != null) {
        MobilePlayerStateAction(
            label = stringResource(action.first),
            enabled = conversion.refreshRequestId == null || conversion.statusCheckFailed,
            onClick = action.second,
        )
    }
    if (onPlayInVlc != null) {
        MobilePlayerStateAction(stringResource(PlaybackR.string.playback_play_in_vlc), onClick = onPlayInVlc)
    }
    if (onCancel != null) {
        MobilePlayerStateAction(stringResource(R.string.mobile_action_cancel), onClick = onCancel)
    }
}

@Composable
private fun MobileConversionProgress(state: PlaybackConversionState) {
    val percent = (state as? PlaybackConversionState.Converting)?.percent
    Spacer(Modifier.height(2.dp))
    if (percent == null) {
        LinearProgressIndicator(
            modifier = Modifier.width(CONVERSION_BAR_WIDTH),
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
        if (state == PlaybackConversionState.Queued) {
            Text(
                stringResource(PlaybackR.string.playback_conversion_queued),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        LinearProgressIndicator(
            progress = { (percent / PERCENT).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.width(CONVERSION_BAR_WIDTH),
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            "${percent.roundToInt()}%",
            style = MaterialTheme.typography.bodySmall.putioMono(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlaybackContent.Conversion.message(running: Boolean): String =
    when {
        statusCheckFailed -> stringResource(PlaybackR.string.playback_conversion_status_failed)
        running -> stringResource(R.string.mobile_playback_conversion_message)
        else -> state.message()
    }

@Composable
internal fun MobilePlaybackStallLayer(
    stall: PlaybackStall,
    pictureInPicture: Boolean,
    title: String,
    video: Boolean,
    controlsShown: Boolean,
    sheetOpen: Boolean,
    fold: TabletopFold?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pictureInPicture) return
    when (stall) {
        PlaybackStall.Stalled -> MobilePlaybackStalledState(title, video, onRetry, onBack, modifier)
        PlaybackStall.Buffering -> if (video) {
            MobileBufferingNotice(ringShown = controlsShown && !sheetOpen, modifier = modifier.videoArea(fold))
        }
        PlaybackStall.None, PlaybackStall.Waiting -> Unit
    }
}

@Composable
internal fun MobileStallEffect(
    stalled: Boolean,
    playerFocus: FocusRequester,
    onStalled: () -> Unit,
    onRecovered: () -> Unit,
) {
    var wasStalled by remember { mutableStateOf(false) }
    LaunchedEffect(stalled) {
        if (stalled) onStalled() else onRecovered()
        if (wasStalled && !stalled) playerFocus.requestFocus()
        wasStalled = stalled
    }
}

internal fun Boolean.unless(other: Boolean): Boolean = this && !other

internal fun PlaybackStall.coversPlayer(pictureInPicture: Boolean): Boolean =
    this == PlaybackStall.Stalled && !pictureInPicture

internal fun PlaybackStall.allowsChrome(pictureInPicture: Boolean): Boolean =
    this != PlaybackStall.Stalled && !pictureInPicture

internal fun Modifier.onPlayerKeyEvent(enabled: Boolean, onEvent: (KeyEvent) -> Boolean): Modifier =
    onKeyEvent { event -> enabled && onEvent(event) }

@Composable
private fun MobileBufferingNotice(ringShown: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!ringShown) {
            CircularProgressIndicator(
                modifier = Modifier.size(MOBILE_TRANSPORT_RING).clearAndSetSemantics {},
                strokeWidth = 2.dp,
            )
        }
        Text(
            stringResource(PlaybackR.string.playback_buffering),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .offset(y = BUFFERING_LABEL_OFFSET)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun MobilePlaybackStalledState(
    title: String,
    video: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val retryFocus = remember { FocusRequester() }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(keyboard) { if (keyboard) retryFocus.requestFocus() }
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
    ) {
        MobilePlayerStateBox {
            PutioEmptyState(
                glyph = PutioEmptyGlyph.CantPlay,
                headline = stringResource(PlaybackR.string.playback_stalled),
                message = stringResource(R.string.mobile_state_error_message),
                action = {
                    MobilePlayerStateAction(
                        stringResource(R.string.mobile_action_retry),
                        onClick = onRetry,
                        modifier = Modifier.focusRequester(retryFocus),
                    )
                },
            )
        }
        if (video) MobilePlayerFrameBar(title = title, onBack = onBack, modifier = Modifier.align(Alignment.TopStart))
    }
}

private val BUFFERING_LABEL_OFFSET = MOBILE_TRANSPORT_RING / 2 + 24.dp

@Composable
private fun MobilePlayerStateBox(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(vertical = 80.dp, horizontal = 24.dp)
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun MobilePlayerStateAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Text(label) }
}

private val CONVERSION_WIDTH = 420.dp
private val CONVERSION_BAR_WIDTH = 320.dp
private const val PERCENT = 100.0

@Composable
private fun PlaybackConversionState.message(): String =
    when (this) {
        PlaybackConversionState.Queued,
        is PlaybackConversionState.Converting,
        -> stringResource(R.string.mobile_playback_conversion_message)
        PlaybackConversionState.Completed -> stringResource(PlaybackR.string.playback_conversion_completed)
        PlaybackConversionState.Failed -> stringResource(PlaybackR.string.playback_conversion_failed)
        PlaybackConversionState.NotAvailable -> stringResource(PlaybackR.string.playback_conversion_unavailable)
        is PlaybackConversionState.Unknown -> stringResource(PlaybackR.string.playback_conversion_unknown)
    }

@StringRes
private fun PlaybackFailure.messageResource(): Int =
    when (this) {
        is PlaybackFailure.MediaCredentialUnavailable -> R.string.mobile_playback_error_credential
        is PlaybackFailure.MediaUnsupported -> R.string.mobile_playback_error_media_unsupported
        is PlaybackFailure.Putio -> failure.mobileStateMessageResource(
            accessDenied = PlaybackR.string.playback_error_forbidden,
            notFound = R.string.mobile_state_error_not_found,
        )
    }

@StringRes
internal fun PlaybackMediaType.loadingMessage(): Int =
    if (this == PlaybackMediaType.AUDIO) {
        R.string.mobile_playback_loading_audio
    } else {
        R.string.mobile_playback_loading
    }

private val PlaybackFailure.playerFault: Boolean
    get() = putioFailure is PutioFailure.Unexpected && cause is PlaybackException

@StringRes
internal fun PlaybackContent.Failed.errorTitle(mediaType: PlaybackMediaType): Int =
    if (conversionStart) R.string.mobile_playback_conversion_start_failed else failure.errorTitle(mediaType)

@StringRes
internal fun PlaybackFailure.errorTitle(mediaType: PlaybackMediaType): Int =
    when {
        putioFailure is PutioFailure.NetworkUnavailable -> PlaybackR.string.playback_connection_lost
        mediaType == PlaybackMediaType.AUDIO -> R.string.mobile_playback_error_title_audio
        else -> R.string.mobile_playback_error_title
    }
