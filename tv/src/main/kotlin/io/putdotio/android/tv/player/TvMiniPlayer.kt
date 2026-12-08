package io.putdotio.android.tv.player

import io.putdotio.android.playback.R as PlaybackR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import io.putdotio.android.design.R as DesignR
import io.putdotio.android.design.fileTypeIconRes
import io.putdotio.android.playback.PlaybackController
import io.putdotio.android.tv.TvButton
import io.putdotio.android.tv.TvButtonSize
import io.putdotio.android.tv.TvMiddleCutText
import io.putdotio.sdk.files.PutioFileType

internal const val TV_MINI_PLAYER_TAG = "tv-mini-player"

@Stable
internal class TvMiniPlayerState {
    var paused by mutableStateOf(true)
        private set
    internal var returnFocus: Boolean = false
        private set
    private var setPlaying: ((Boolean) -> Unit)? = null

    fun togglePlaying(): Boolean {
        val control = setPlaying ?: return false
        control(paused)
        return true
    }

    internal fun openedFromMiniPlayer() {
        returnFocus = true
    }

    internal fun returnFocusHandled() {
        returnFocus = false
    }

    internal fun returnFocusRequester(
        playback: PlaybackController?,
        inBackground: Boolean,
        openFocus: FocusRequester,
    ): FocusRequester? = openFocus.takeIf { playback != null && inBackground && returnFocus }

    internal fun show(paused: Boolean) {
        this.paused = paused
    }

    internal fun bind(control: (Boolean) -> Unit) {
        setPlaying = control
    }

    internal fun unbind(control: (Boolean) -> Unit) {
        if (setPlaying !== control) return
        setPlaying = null
        paused = true
        returnFocus = false
    }
}

@Composable
internal fun TvMiniPlayer(
    playback: PlaybackController?,
    state: TvMiniPlayerState,
    onOpen: () -> Unit,
    openFocus: FocusRequester = remember { FocusRequester() },
) {
    if (playback == null) return
    val playing by playback.state.collectAsStateWithLifecycle()
    TvMiniPlayer(title = playing.target.name, state = state, onOpen = onOpen, openFocus = openFocus)
}

@Composable
internal fun TvMiniPlayer(
    title: String,
    state: TvMiniPlayerState,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    openFocus: FocusRequester = remember { FocusRequester() },
) {
    val size = TvButtonSize.Header
    Row(
        modifier = modifier.testTag(TV_MINI_PLAYER_TAG),
        horizontalArrangement = Arrangement.spacedBy(MINI_PLAYER_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvButton(
            onClick = {
                if (!state.togglePlaying()) {
                    state.openedFromMiniPlayer()
                    onOpen()
                }
            },
            size = size,
        ) {
            Icon(
                painter = painterResource(
                    if (state.paused) DesignR.drawable.ic_ph_play_fill else DesignR.drawable.ic_ph_pause_fill,
                ),
                contentDescription = stringResource(
                    if (state.paused) PlaybackR.string.playback_play else PlaybackR.string.playback_pause,
                ),
                modifier = Modifier.size(size.icon),
            )
        }
        TvButton(
            onClick = {
                state.openedFromMiniPlayer()
                onOpen()
            },
            modifier = Modifier.focusRequester(openFocus),
            size = size,
            hugsLabel = true,
        ) {
            Icon(
                painter = painterResource(fileTypeIconRes(PutioFileType.AUDIO)),
                contentDescription = stringResource(PlaybackR.string.playback_open_player),
                modifier = Modifier.size(size.icon),
            )
            TvMiddleCutText(
                text = title,
                modifier = Modifier.widthIn(max = MINI_PLAYER_TITLE_WIDTH),
            )
        }
    }
}

private val MINI_PLAYER_GAP = 6.dp
private val MINI_PLAYER_TITLE_WIDTH = 240.dp
