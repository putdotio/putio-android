package io.putdotio.android.tv.player

import io.putdotio.android.playback.R as PlaybackR
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.putdotio.android.PutioFailure
import io.putdotio.android.R
import io.putdotio.android.design.PutioDesignTokens
import io.putdotio.android.design.PutioEmptyGlyph
import io.putdotio.android.design.PutioTypeScale
import io.putdotio.android.playback.PlaybackContent
import io.putdotio.android.playback.PlaybackConversionAction
import io.putdotio.android.playback.PlaybackConversionPolling
import io.putdotio.android.playback.PlaybackFailure
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.playback.action
import io.putdotio.android.playback.apiReason
import io.putdotio.android.playback.decoderFailure
import io.putdotio.android.playback.putioFailure
import io.putdotio.android.playback.retryable
import io.putdotio.android.playback.starting
import io.putdotio.android.tv.TvEmptyState
import io.putdotio.android.tv.TvEmptyStateAction
import io.putdotio.android.tv.TvLoadingIndicator
import io.putdotio.android.tv.isUnknown
import io.putdotio.android.tv.tvCopy
import io.putdotio.android.tv.tvUnknownLine
import io.putdotio.android.tv.withFullLineBox
import io.putdotio.sdk.files.PlaybackConversionState
import kotlin.math.roundToInt

internal const val TV_CONVERSION_PERCENT_TAG = "tv-player-conversion-percent"
internal const val TV_CONVERSION_PROGRESS_TAG = "tv-player-conversion-progress"
internal const val TV_CONVERSION_QUEUED_TAG = "tv-player-conversion-queued"

@Composable
private fun TvPlayerStateFrame(
    target: PlaybackTarget,
    dimmed: Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        val poster = target.posterUrl.takeIf { dimmed && target.mediaType == PlaybackMediaType.VIDEO }
        if (poster != null) {
            AsyncImage(
                model = poster,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = FRAME_DIM)))
        }
        content()
        Box(Modifier.fillMaxSize().tvPlayerEdges()) { TvPlayerTopBar(target.name) }
    }
}

@Composable
internal fun TvPlayerLoading(target: PlaybackTarget, @StringRes message: Int? = R.string.tv_player_loading) {
    TvPlayerStateFrame(target, dimmed = false) {
        TvLoadingIndicator(message?.let { stringResource(it) })
    }
}

@Composable
internal fun TvConversionScreen(
    target: PlaybackTarget,
    conversion: PlaybackContent.Conversion,
    onRefresh: () -> Unit,
    onStartConversion: () -> Unit,
    onCancel: () -> Unit,
    onPlayInVlc: (() -> Unit)? = null,
) {
    PlaybackConversionPolling(conversion, onRefresh)
    val state = conversion.state
    val polling = state == PlaybackConversionState.Queued || state is PlaybackConversionState.Converting
    val running = !conversion.statusCheckFailed && (conversion.starting || polling)
    val action = when (conversion.action) {
        PlaybackConversionAction.RetryStatusCheck -> R.string.tv_state_try_again to onRefresh
        PlaybackConversionAction.ConvertAgain -> PlaybackR.string.playback_convert_again to onStartConversion
        PlaybackConversionAction.CheckAgain -> PlaybackR.string.playback_check_again to onRefresh
        null -> (PlaybackR.string.playback_check_again to onRefresh).takeIf { polling }
    }
    TvPlayerStateFrame(target, dimmed = true) {
        TvEmptyState(
            glyph = null,
            headline = stringResource(PlaybackR.string.playback_conversion_title),
            message = conversion.message(running),
            action = action?.let { (label, onClick) ->
                TvEmptyStateAction(
                    label = stringResource(label),
                    onClick = onClick,
                    icon = R.drawable.ic_ph_arrows_clockwise,
                    enabled = polling || conversion.statusCheckFailed || conversion.refreshRequestId == null,
                )
            },
            secondaryAction = onPlayInVlc?.let { onClick ->
                TvEmptyStateAction(
                    label = stringResource(PlaybackR.string.playback_play_in_vlc),
                    onClick = onClick,
                    icon = R.drawable.ic_ph_traffic_cone,
                )
            },
            tertiaryAction = TvEmptyStateAction(
                label = stringResource(R.string.tv_dialog_cancel),
                onClick = onCancel,
                icon = R.drawable.ic_ph_x,
            ).takeIf { running || conversion.statusCheckFailed },
            supporting = if (running) {
                {
                    TvConversionProgress(
                        percent = (state as? PlaybackConversionState.Converting)?.percent,
                        queued = state == PlaybackConversionState.Queued,
                    )
                }
            } else {
                null
            },
            messageColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun TvConversionProgress(percent: Double?, queued: Boolean) {
    Column(
        modifier = Modifier.padding(bottom = ACTION_EXTRA_GAP),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val track = MaterialTheme.colorScheme.onSurface.copy(alpha = PROGRESS_TRACK_ALPHA)
        val bar = Modifier
            .padding(top = PROGRESS_TOP)
            .width(PROGRESS_WIDTH)
            .height(PROGRESS_HEIGHT)
            .clip(CircleShape)
            .testTag(TV_CONVERSION_PROGRESS_TAG)
        if (percent == null) {
            LinearProgressIndicator(
                modifier = bar,
                color = PutioDesignTokens.yellowSolid,
                trackColor = track,
                strokeCap = StrokeCap.Butt,
                gapSize = 0.dp,
            )
        } else {
            LinearProgressIndicator(
                progress = { (percent / PERCENT).toFloat().coerceIn(0f, 1f) },
                modifier = bar,
                color = PutioDesignTokens.yellowSolid,
                trackColor = track,
                strokeCap = StrokeCap.Butt,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        val line = when {
            percent != null -> stringResource(R.string.tv_player_conversion_percent, percent.roundToInt())
            queued -> stringResource(PlaybackR.string.playback_conversion_queued)
            else -> null
        }
        if (line != null) {
            val lineStyle = if (percent != null) PutioTypeScale.tvMono else MaterialTheme.typography.bodySmall
            Text(
                text = line,
                style = lineStyle
                    .copy(fontSize = PERCENT_SIZE, lineHeight = PERCENT_LINE)
                    .withFullLineBox(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(top = PERCENT_GAP)
                    .testTag(if (percent != null) TV_CONVERSION_PERCENT_TAG else TV_CONVERSION_QUEUED_TAG)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun PlaybackContent.Conversion.message(running: Boolean): String =
    when {
        statusCheckFailed -> stringResource(PlaybackR.string.playback_conversion_status_failed)
        running -> stringResource(R.string.tv_player_conversion_message)
        else -> state.message()
    }

@Composable
private fun PlaybackConversionState.message(): String =
    when (this) {
        PlaybackConversionState.Queued,
        is PlaybackConversionState.Converting,
        -> stringResource(R.string.tv_player_conversion_message)
        PlaybackConversionState.Completed -> stringResource(PlaybackR.string.playback_conversion_completed)
        PlaybackConversionState.Failed -> stringResource(PlaybackR.string.playback_conversion_failed)
        PlaybackConversionState.NotAvailable -> stringResource(PlaybackR.string.playback_conversion_unavailable)
        is PlaybackConversionState.Unknown -> stringResource(PlaybackR.string.playback_conversion_unknown)
    }

@Composable
internal fun TvPlaybackFailureScreen(
    target: PlaybackTarget,
    failure: PlaybackFailure,
    onRetry: () -> Unit,
    onOpenInVlc: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val cantPlay = failure is PlaybackFailure.MediaUnsupported
    val retry = if (failure.retryable) {
        TvEmptyStateAction(
            label = stringResource(R.string.tv_state_try_again),
            onClick = onRetry,
            icon = R.drawable.ic_ph_arrows_clockwise,
        )
    } else null
    val vlc = onOpenInVlc?.takeIf {
        cantPlay || (target.mediaType == PlaybackMediaType.VIDEO && failure.decoderFailure)
    }
    val actions = listOfNotNull(retry, vlc?.let { tvOpenInVlcAction(it) }, tvGoBackAction(onBack))
    TvPlayerStateFrame(target, dimmed = true) {
        TvEmptyState(
            glyph = if (cantPlay) PutioEmptyGlyph.NoResults else PutioEmptyGlyph.CouldNotLoad,
            headline = stringResource(failure.headlineResource()),
            message = if (cantPlay) {
                stringResource(PlaybackR.string.playback_cant_play_message)
            } else {
                failure.apiReason
                    ?: failure.putioFailure?.takeIf { it.isUnknown }?.tvUnknownLine()
                    ?: stringResource(failure.messageResource())
            },
            action = actions.first(),
            secondaryAction = actions.getOrNull(1),
            tertiaryAction = actions.getOrNull(2),
            glyphRunPerCharacter = !cantPlay,
            glyphModifier = if (cantPlay) Modifier.offset(y = -SHRUG_LIFT) else Modifier,
            messageColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun TvPlaybackStalledScreen(
    target: PlaybackTarget,
    sheetOpen: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    TvPlayerStateFrame(target, dimmed = true) {
        TvEmptyState(
            claimFocus = !sheetOpen,
            glyph = PutioEmptyGlyph.CouldNotLoad,
            headline = stringResource(PlaybackR.string.playback_stalled),
            message = stringResource(R.string.tv_error_network),
            action = TvEmptyStateAction(
                label = stringResource(R.string.tv_state_try_again),
                onClick = onRetry,
                icon = R.drawable.ic_ph_arrows_clockwise,
            ),
            secondaryAction = tvGoBackAction(onBack),
            glyphRunPerCharacter = true,
            messageColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun TvUnsupportedScreen(
    target: PlaybackTarget,
    onPlayInVlc: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val vlc = onPlayInVlc?.let { tvOpenInVlcAction(it) }
    TvPlayerStateFrame(target, dimmed = true) {
        TvEmptyState(
            glyph = PutioEmptyGlyph.NoResults,
            headline = stringResource(PlaybackR.string.playback_cant_play_title),
            message = stringResource(R.string.tv_player_unsupported_video_message)
                .takeIf { target.mediaType == PlaybackMediaType.VIDEO },
            action = vlc ?: tvGoBackAction(onBack),
            secondaryAction = vlc?.let { tvGoBackAction(onBack) },
        )
    }
}

@Composable
private fun tvOpenInVlcAction(onClick: () -> Unit): TvEmptyStateAction =
    TvEmptyStateAction(
        label = stringResource(R.string.tv_player_open_in_vlc),
        onClick = onClick,
        icon = R.drawable.ic_ph_traffic_cone,
    )

@Composable
private fun tvGoBackAction(onBack: () -> Unit): TvEmptyStateAction =
    TvEmptyStateAction(label = stringResource(R.string.tv_files_go_back), onClick = onBack)

@StringRes
private fun PlaybackFailure.headlineResource(): Int =
    when {
        this is PlaybackFailure.MediaUnsupported -> PlaybackR.string.playback_cant_play_title
        this is PlaybackFailure.MediaCredentialUnavailable -> R.string.tv_player_error_link_expired_title
        putioFailure is PutioFailure.NetworkUnavailable -> PlaybackR.string.playback_connection_lost
        putioFailure is PutioFailure.Unexpected -> R.string.tv_player_error_crash
        else -> R.string.tv_player_error_title
    }

@StringRes
private fun PlaybackFailure.messageResource(): Int =
    when (this) {
        is PlaybackFailure.MediaCredentialUnavailable -> R.string.tv_player_error_link_expired
        is PlaybackFailure.MediaUnsupported -> PlaybackR.string.playback_cant_play_message
        is PlaybackFailure.Putio -> when {
            failure is PutioFailure.AccessDenied -> PlaybackR.string.playback_error_forbidden
            else -> failure.tvCopy()?.line ?: R.string.tv_player_error_rejected
        }
    }

private const val FRAME_DIM = 0.7f
private const val PERCENT = 100.0
private const val PROGRESS_TRACK_ALPHA = 0.22f
private val PROGRESS_WIDTH = 260.dp
private val PROGRESS_HEIGHT = 4.dp
private val PROGRESS_TOP = 8.dp
private val PERCENT_GAP = 11.dp
private val ACTION_EXTRA_GAP = 3.dp
private val PERCENT_SIZE = 13.sp
private val PERCENT_LINE = 17.sp
private val SHRUG_LIFT = 2.dp

internal fun Boolean.unless(other: Boolean): Boolean = this && !other
