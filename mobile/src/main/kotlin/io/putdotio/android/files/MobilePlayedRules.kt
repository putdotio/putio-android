package io.putdotio.android.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import io.putdotio.android.PutioResult

internal data class MobilePlayedRules(
    val threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
    val canMarkPlayed: Boolean = true,
    val details: (suspend (FilesItemId) -> PutioResult<FilesItem>)? = null,
    val heal: ((FilesItem) -> Unit)? = null,
)

internal val LocalPlayedRules = compositionLocalOf { MobilePlayedRules() }

@Composable
internal fun rememberPlayableDetails(item: FilesItem): FilesItem {
    val rules = LocalPlayedRules.current
    val loaded by produceState<FilesItem?>(null, item.id, rules.details) {
        value = null
        val details = rules.details?.takeIf { item.isPlayable && item.id.value > 0L } ?: return@produceState
        value = (details(item.id) as? PutioResult.Success)?.value
    }
    val duration = loaded?.playback?.durationSeconds ?: item.playback?.durationSeconds ?: return item
    val start = item.playback?.startFromSeconds ?: loaded?.playback?.startFromSeconds ?: 0.0
    val playback = FilesPlaybackProgress(start, duration)
    val pastThreshold = savedPosition(start)?.let { rules.threshold.reached(it, playback.durationSeconds) } == true
    val heal = rules.heal?.takeIf { pastThreshold && rules.canMarkPlayed }
    LaunchedEffect(item.id, heal) { heal?.invoke(item) }
    return item.copy(playback = playback)
}
