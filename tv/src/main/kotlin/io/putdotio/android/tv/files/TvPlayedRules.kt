package io.putdotio.android.tv.files

import androidx.compose.runtime.compositionLocalOf
import io.putdotio.android.files.PlayedThreshold

internal data class TvPlayedRules(
    val threshold: PlayedThreshold = PlayedThreshold.DEFAULT,
    val canMarkPlayed: Boolean = true,
)

internal val LocalTvPlayedRules = compositionLocalOf { TvPlayedRules() }
