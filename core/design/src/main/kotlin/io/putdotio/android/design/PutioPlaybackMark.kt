package io.putdotio.android.design

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource

@Composable
public fun PutioPlaybackMark(
    isAudio: Boolean,
    started: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val alpha = if (started) STARTED_MARK_ALPHA else 1f
    val label = if (started) R.string.playback_state_started else R.string.playback_state_played
    Icon(
        painter = painterResource(if (isAudio) R.drawable.ic_ph_headphones else R.drawable.ic_ph_eye),
        contentDescription = stringResource(label),
        tint = tint.copy(alpha = tint.alpha * alpha),
        modifier = modifier,
    )
}

private const val STARTED_MARK_ALPHA = 0.55f
