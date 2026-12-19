package io.putdotio.android.design

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

private const val END_MS = 2300L
private const val STILL_MS = 3200L
private const val SLOW_MS = 1500L

public enum class MoonriseIdentity { CHARCOAL, STARFIELD, BLUEPRINT }

// The guide fixes the mark and saucer widths per 350-unit viewport.
@Suppress("MagicNumber")
internal enum class MoonriseFormat(val mark: Float, val ship: Float) {
    PHONE(224f, 85f),
    TABLET(190f, 85f),
    TV(143f, 48f),
}

public class MoonrisePlayback internal constructor(internal val frame: LongState, public val restoring: Boolean)

@Composable
public fun rememberMoonrise(restoring: Boolean, interrupted: Boolean): MoonrisePlayback? {
    val frame = rememberSaveable { mutableLongStateOf(0L) }
    val finished by remember { derivedStateOf { frame.longValue >= END_MS } }
    val warm = rememberSaveable { !restoring }
    val skip = !finished && (warm || interrupted || rememberAnimationsOff())
    if (!finished) {
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { frame.longValue = STILL_MS }
        LaunchedEffect(skip) {
            if (skip) {
                frame.longValue = STILL_MS
            } else {
                val origin = withFrameMillis { it } - frame.longValue
                while (frame.longValue < END_MS) {
                    withFrameMillis {
                        if (frame.longValue < END_MS) frame.longValue = (it - origin).coerceIn(0, END_MS)
                    }
                }
            }
        }
    }
    if ((finished || skip) && !restoring) return null
    return remember(restoring, skip) {
        MoonrisePlayback(if (skip) mutableLongStateOf(STILL_MS) else frame, restoring)
    }
}

@Composable
public fun Moonrise(
    identity: MoonriseIdentity,
    message: String,
    television: Boolean,
    playback: MoonrisePlayback,
    modifier: Modifier = Modifier,
) {
    val start = rememberSaveable { SystemClock.elapsedRealtime() }
    val restoring = playback.restoring
    var slow by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(start) {
        delay((SLOW_MS - (SystemClock.elapsedRealtime() - start)).coerceAtLeast(0))
        slow = true
    }
    val background = when (identity) {
        MoonriseIdentity.CHARCOAL -> Color(0xff333333)
        MoonriseIdentity.STARFIELD -> Color(0xff050505)
        MoonriseIdentity.BLUEPRINT -> Color(0xff1978e6)
    }
    Box(
        modifier.fillMaxSize().background(background).clearAndSetSemantics {
            if (restoring) {
                contentDescription = message
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                liveRegion = LiveRegionMode.Polite
            }
        },
    ) {
        val format = when {
            television -> MoonriseFormat.TV
            LocalConfiguration.current.smallestScreenWidthDp >= 600 -> MoonriseFormat.TABLET
            else -> MoonriseFormat.PHONE
        }
        val art = rememberMoonriseArt(identity, format)
        Canvas(Modifier.fillMaxSize()) {
            val time = playback.frame.longValue
            drawIntoCanvas { art.draw(it.nativeCanvas, identity, time, size.width, size.height) }
        }
        if (slow && restoring) {
            Text(
                message,
                Modifier.align(Alignment.BottomCenter).padding(40.dp)
                    .background(Color.Black.copy(alpha = .72f)).padding(horizontal = 16.dp, vertical = 8.dp),
                color = Color.White,
            )
        }
    }
}

@Composable
internal fun rememberMoonriseArt(identity: MoonriseIdentity, format: MoonriseFormat): MoonriseArt {
    val resources = LocalResources.current
    return remember(resources, LocalConfiguration.current, identity, format) {
        val logo = resources.getDrawable(R.drawable.putio_wordmark, null).mutate()
        if (identity == MoonriseIdentity.BLUEPRINT) logo.setTint(android.graphics.Color.WHITE)
        val sky = if (identity == MoonriseIdentity.STARFIELD) {
            NightSky(
                BitmapFactory.decodeResource(resources, R.drawable.nightly_starfield),
                BitmapFactory.decodeResource(resources, R.drawable.nightly_fullmoon),
                BitmapFactory.decodeResource(resources, R.drawable.nightly_saucer),
            )
        } else null
        MoonriseArt(logo.toBitmap(1128, 336), sky, format)
    }
}
