package io.putdotio.android

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.putdotio.android.design.rememberMoonrise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MoonriseLaunchTest {
    @get:Rule val compose = createComposeRule()

    private var restoring by mutableStateOf(true)
    private var interrupted by mutableStateOf(false)

    private fun launch() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val intro = rememberMoonrise(restoring, interrupted)
            BasicText(if (intro == null) "Ready" else "Launch")
        }
        compose.mainClock.advanceTimeBy(300)
    }

    @Test
    fun fastRestoreNeitherCutsShortNorRestartsTheSequence() {
        launch()
        Snapshot.withMutableSnapshot { restoring = false }
        compose.mainClock.advanceTimeBy(1900)
        compose.onNodeWithText("Launch").assertExists()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Ready").assertExists()
    }

    @Test
    fun slowRestoreHoldsUntilReadyWithoutASecondDelay() {
        launch()
        compose.mainClock.advanceTimeBy(3000)
        compose.onNodeWithText("Launch").assertExists()
        Snapshot.withMutableSnapshot { restoring = false }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Ready").assertExists()
    }

    @Test
    fun warmRelaunchWithAReadySessionSkipsTheIntro() {
        restoring = false
        launch()
        compose.onNodeWithText("Ready").assertExists()
    }

    @Test
    fun consumingANavigationRequestDoesNotReplayTheIntro() {
        launch()
        Snapshot.withMutableSnapshot {
            interrupted = true
            restoring = false
        }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Ready").assertExists()
        Snapshot.withMutableSnapshot { interrupted = false }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("Ready").assertExists()
    }
}
