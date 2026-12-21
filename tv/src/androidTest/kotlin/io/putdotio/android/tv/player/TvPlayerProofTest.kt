package io.putdotio.android.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.design.PutioTvTheme
import io.putdotio.android.files.FilesContent
import io.putdotio.android.files.FilesFolder
import io.putdotio.android.files.FilesFolderState
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesPaging
import io.putdotio.android.files.filesBrowserState
import io.putdotio.android.playback.PlaybackContent
import io.putdotio.android.playback.PlaybackController
import io.putdotio.android.playback.PlaybackEvent
import io.putdotio.android.playback.PlaybackFailure
import io.putdotio.android.playback.PlaybackRepository
import io.putdotio.android.playback.PlaybackRepositoryResult
import io.putdotio.android.playback.PlaybackRequestId
import io.putdotio.android.playback.PlaybackResolution
import io.putdotio.android.playback.SUBTITLE_CUES_TAG
import io.putdotio.android.playback.SubtitleStartupPolicy
import io.putdotio.android.playback.playbackAudioTracks
import io.putdotio.android.playback.playbackState
import io.putdotio.android.playback.playbackSubtitleTracks
import io.putdotio.android.settings.AccountSettingsEvent
import io.putdotio.android.settings.AccountSettingsPreferences
import io.putdotio.android.settings.AccountSettingsReducer
import io.putdotio.android.settings.AccountSettingsRequestId
import io.putdotio.android.settings.AccountSettingsState
import io.putdotio.android.tv.answerResumePrompts
import io.putdotio.android.tv.TvProofActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.playback.PlaybackTarget
import io.putdotio.android.playback.PlaybackUpNext
import io.putdotio.android.playback.PlaybackUpNextLookup
import io.putdotio.android.tv.TvShell
import io.putdotio.android.tv.captureProof
import io.putdotio.android.tv.openTvTab
import io.putdotio.android.tv.pressKey
import io.putdotio.android.tv.proofDirectory
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.files.TvFilesScreen
import io.putdotio.sdk.errors.PutioConfigurationException
import io.putdotio.sdk.files.PlaybackConversionState
import io.putdotio.sdk.files.PlaybackSource
import io.putdotio.sdk.files.PlaybackSourceKind
import io.putdotio.sdk.files.PlaybackSubtitle
import io.putdotio.sdk.files.PlaybackSubtitles
import io.putdotio.sdk.files.PutioCredentialUrl
import io.putdotio.sdk.files.PutioFileType
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import io.putdotio.android.PutioFailure

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class TvPlayerProofTest {
    private val compose = createAndroidComposeRule<TvProofActivity>()
    private val optIn = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeTrue(
                    "TV player proof requires opt-in",
                    arguments.getString("putio.tv.player.enabled") == "true",
                )
                runId()
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(optIn).around(compose)

    @Test
    fun selectPlaysTheFixtureAndBackReturnsToItsRow() {
        val factory = mountFilesWithPlayer()
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        pause()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
        screenshot("01-files-row-focused")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) {
            it.playbackState == Player.STATE_READY && it.isPlaying && factory.renderedFrame &&
                it.currentPosition > 1_000L && it.videoSize.width > 0
        }
        compose.onNodeWithTag(TV_PLAYER_TAG).assertIsFocused()
        screenshot("02-playing-controls")
        elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + 1_500L)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        screenshot("03-playing-clean")

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }
        compose.onNodeWithContentDescription("Play").assertExists()
        screenshot("04-paused")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying }
        pause()

        val player = factory.current()
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.runOnIdle { playing == null } }
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
        compose.runOnIdle {
            assertNull(playing)
            assertTrue("Leaving playback releases the player", factory.released(player))
        }
        screenshot("05-back-on-files-row")
        pause()
    }

    @Test
    fun dpadSkippingAndBackWalkTheOverlayStack() {
        val factory = mountFilesWithPlayer()
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) {
            it.playbackState == Player.STATE_READY && it.isPlaying && factory.renderedFrame &&
                it.currentPosition > 1_000L
        }
        elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + 1_000L)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        screenshot("10-playing-clean")

        val before = compose.runOnIdle { factory.current().currentPosition }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertExists()
        val skipped = compose.runOnIdle { factory.current().currentPosition }
        assertTrue("Two taps skip 20 s from ${before / 1_000L} s", skipped >= before + 20_000L - 1_000L)
        awaitPlayer(factory) { it.isPlaying }
        screenshot("11-skipped-forward")
        pause()

        val beforeRewind = compose.runOnIdle { factory.current().currentPosition }
        compose.pressKey(KeyEvent.KEYCODE_MEDIA_REWIND)
        val rewound = compose.runOnIdle { factory.current().currentPosition }
        assertTrue("Rewind skips back 10 s", rewound <= beforeRewind - 10_000L + 1_000L)
        awaitPlayer(factory) { it.isPlaying }
        screenshot("12-skipped-back")
        pause()

        val beforeHold = compose.runOnIdle { factory.current().currentPosition }
        val elapsed = hold(KeyEvent.KEYCODE_DPAD_RIGHT, HOLD_MILLIS)
        val held = compose.runOnIdle { factory.current().currentPosition } - beforeHold
        assertTrue("A held right moves farther than two taps, $held ms", held >= 3L * TV_SKIP_MILLIS)
        assertTrue("First stage overshot: $held ms in $elapsed ms", held <= TV_SKIP_MILLIS + 40 * elapsed + 1_000L)
        awaitPlayer(factory) { it.isPlaying }
        screenshot("13-held-forward")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TV_PLAYER_TAG).assertIsFocused()
        awaitPlayer(factory) { it.isPlaying }
        assertNotNull("Still playing", playing)
        screenshot("15-controls-dismissed")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }
        compose.onNodeWithContentDescription("Play").assertExists()
        screenshot("16-paused-controls")
        pause()
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        elapse(STEP_PAUSE_MILLIS)
        compose.runOnIdle {
            assertFalse("Still paused", factory.current().playWhenReady)
            assertNotNull("Still in playback", playing)
        }
        screenshot("17-paused-clean")

        val player = factory.current()
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.runOnIdle { playing == null } }
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
        compose.runOnIdle { assertTrue(factory.released(player)) }
        screenshot("18-back-on-files-row")
        pause()
    }

    @Test
    fun aSavedPositionResumesWithoutAskingAndWritesBack() {
        val server = ProofPositionServer(startFromSeconds = SAVED_SECONDS)
        val factory = mountFilesWithResume(server)
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame && it.currentPosition >= SAVED_SECONDS * 1_000L }
        compose.onAllNodesWithText(RESUME_PREFIX, substring = true).assertCountEquals(0)
        compose.onNodeWithTag(TV_PLAYER_TAG).assertIsFocused()
        screenshot("20-resumed-without-asking")

        elapse(POSITION_INTERVAL_MILLIS + 1_000L)
        compose.runOnIdle { assertEquals(1, server.writes.size) }
        leavePlayback()
        compose.waitUntil(10_000) { compose.runOnIdle { server.writes.size == 2 } }
        val (periodic, exit) = server.writes
        assertTrue("Periodic write $periodic s", periodic >= SAVED_SECONDS + POSITION_INTERVAL_MILLIS / 1_000.0 - 1.0)
        assertTrue("Exit write $exit s after $periodic s", exit >= periodic)
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
        screenshot("21-back-on-files-row")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && it.currentPosition >= (exit * 1_000L).toLong() - 1_000L }
        compose.onAllNodesWithText(RESUME_PREFIX, substring = true).assertCountEquals(0)
        screenshot("22-resumed-from-the-exit-write")
        pause()
        leavePlayback()
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
    }

    @Test
    fun aVideoPlayedToItsEndOpensAgainWithoutAsking() {
        val server = ProofPositionServer(startFromSeconds = NEAR_END_SAVED_SECONDS)
        val factory = mountFilesWithResume(server)
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame }
        compose.onAllNodesWithText(RESUME_PREFIX, substring = true).assertCountEquals(0)
        compose.runOnIdle {
            assertTrue("Resumed near the end", factory.current().currentPosition >= NEAR_END_SAVED_SECONDS * 1_000L)
        }
        screenshot("91-playing-to-the-end")

        compose.waitUntil(FIXTURE_SECONDS.toLong() * 1_000L) { compose.runOnIdle { controller == null } }
        compose.waitUntil(10_000) {
            compose.runOnIdle { (server.writes.lastOrNull() ?: 0.0) >= FIXTURE_SECONDS - 1.0 }
        }
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
        screenshot("92-finished-back-on-the-row")
        pause()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame }
        compose.onAllNodesWithText(RESUME_PREFIX, substring = true).assertCountEquals(0)
        compose.runOnIdle { assertTrue("Plays from the start", factory.current().currentPosition < 10_000L) }
        screenshot("93-opened-from-the-start")
        pause()
        leavePlayback()
    }

    @Test
    fun savedAudioContinuesWithoutAsking() {
        val fixture = arguments.getString("putio.tv.player.audioFixture")
        assumeTrue("Needs an audio fixture", fixture != null)
        val server = ProofPositionServer(startFromSeconds = SAVED_SECONDS)
        val factory = mountFilesWithResume(server, localSource(checkNotNull(fixture)), PlaybackMediaType.AUDIO)
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && it.currentPosition >= SAVED_SECONDS * 1_000L }
        compose.onAllNodesWithText(RESUME_PREFIX, substring = true).assertCountEquals(0)
        compose.runOnIdle {
            assertTrue(
                "Continued from the saved position",
                factory.current().currentPosition < (SAVED_SECONDS + 10) * 1_000L,
            )
        }
        screenshot("95-audio-continued")
        pause()
        leavePlayback()
        compose.onNodeWithContentDescription("Play $AUDIO_TITLE").assertIsFocused()
    }

    @Test
    fun playerControlsAndSheetsFollowTheBoards() {
        val fixture = arguments.getString("putio.tv.player.boardsFixture")
        val found = arguments.getString("putio.tv.player.foundSubtitle")
        val poster = arguments.getString("putio.tv.player.boardsPoster")?.let { Uri.fromFile(File(it)).toString() }
        assumeTrue("Needs the boards fixture and its found subtitle", fixture != null && found != null)
        val source = localSource(requireNotNull(fixture)).copy(
            startFromSeconds = BOARD_RESUME_SECONDS,
            subtitles = PlaybackSubtitles.Sidecar(listOf(foundSubtitle(requireNotNull(found)))),
        )
        val factory = ProofPlayerFactory()
        val content = PlaybackContent.Ready(source)
        compose.setContent {
            PutioTvTheme {
                TvPlayerScreen(
                    state = playbackState(
                        target = PlaybackTarget(
                            FilesItemId(FIXTURE_FILE_ID),
                            BOARD_TITLE,
                            PlaybackMediaType.VIDEO,
                            posterUrl = poster,
                        ),
                        content = content,
                        nextRequestValue = 2L,
                    ),
                    onBack = {},
                    onRetry = { error("Unexpected retry") },
                    onPlayerFailure = { failure, _ -> error("Local playback failed: $failure") },
                    playerFactory = factory,
                    subtitleStartupPolicy = SubtitleStartupPolicy(showSubtitles = true, autoSelectSubtitles = true),
                    nextEpisode = PlaybackTarget(FilesItemId(FIXTURE_FILE_ID + 1), BOARD_NEXT_TITLE),
                )
            }
        }
        awaitPlayer(factory) {
            it.isPlaying && factory.renderedFrame && it.currentTracks.playbackAudioTracks().size == 2 &&
                it.currentTracks.playbackSubtitleTracks().size == 3
        }
        elapse(BOARD_PLAY_MILLIS)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription(SUBTITLES, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("In this file").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("English") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        awaitPlayer(factory) { selectedSubtitleLanguage(it) == "en" }
        elapse(DIALOG_EXIT_MILLIS)

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("In this file").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Size and timing") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Text size").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(BOARD_OFFSET_STEPS) { compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER) }
        compose.onNodeWithText("+0.5 s").assertExists()
        compose.onNodeWithContentDescription("Later by 0.1 seconds").assertIsFocused()
        compose.runOnIdle { factory.current().play() }
        awaitPlayer(factory) { it.isPlaying && it.currentCues.cues.isNotEmpty() }
        compose.runOnIdle { factory.current().pause() }
        awaitPlayer(factory) { !it.playWhenReady }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(SUBTITLE_CUES_TAG).fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        compose.onNodeWithContentDescription("Later by 0.1 seconds").assertIsFocused()
        screenshot("androidtv-st-p7-timing")

        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Medium · +0.5 s").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        compose.onNode(hasText("Size and timing") and hasClickAction()).assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("In this file").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription(SUBTITLES, substring = true).assertIsSelected()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Medium · +0.5 s").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        compose.onNode(hasText("English") and hasClickAction()).assertIsFocused()
        screenshot("androidtv-rde2-09-subtitles")
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("In this file").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription(SUBTITLES, substring = true).assertIsSelected()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("AAC · stereo").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-st-p5-audio")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { selectedAudioLanguage(it) == "tr" }
        elapse(DIALOG_EXIT_MILLIS)
        compose.onNodeWithContentDescription("Audio: Turkish").assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("AAC · stereo").fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { selectedAudioLanguage(it) == "en" }
        elapse(DIALOG_EXIT_MILLIS)

        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription(SPEED, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Speed").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.playbackParameters.speed == 1.25f }
        compose.onNodeWithContentDescription("Faster, 1.5×").assertIsFocused()
        screenshot("androidtv-st-p6-speed")
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Speed").fetchSemanticsNodes().isEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Speed").fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.playbackParameters.speed == 1f }
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Speed").fetchSemanticsNodes().isEmpty() }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithContentDescription("Play").assertIsSelected()
        elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + DIALOG_EXIT_MILLIS)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertExists()
        compose.runOnIdle { assertFalse(factory.current().playWhenReady) }
        screenshot("androidtv-rde2-08-player")
    }

    @Test
    fun playerStatesFollowTheBoards() {
        val fixture = arguments.getString("putio.tv.player.boardsFixture")
        val poster = arguments.getString("putio.tv.player.boardsPoster")?.let { Uri.fromFile(File(it)).toString() }
        assumeTrue("Needs the boards fixture and its poster", fixture != null && poster != null)
        val source = localSource(requireNotNull(fixture))
        val factory = ProofPlayerFactory()
        var content by mutableStateOf<PlaybackContent>(PlaybackContent.Loading(PlaybackRequestId(1L)))
        var playInVlc by mutableStateOf<(() -> Unit)?>(null)
        compose.setContent {
            PutioTvTheme {
                TvPlayerScreen(
                    state = playbackState(
                        target = PlaybackTarget(
                            FilesItemId(FIXTURE_FILE_ID),
                            STATES_TITLE,
                            PlaybackMediaType.VIDEO,
                            posterUrl = poster,
                        ),
                        content = content,
                        nextRequestValue = 2L,
                    ),
                    onBack = {},
                    onRetry = {},
                    onPlayerFailure = { failure, _ -> error("Local playback failed: $failure") },
                    playerFactory = factory,
                    autoplayNextVideo = true,
                    onPlaybackEnded = { true },
                    nextEpisode = PlaybackTarget(FilesItemId(FIXTURE_FILE_ID + 1), STATES_NEXT_TITLE),
                    upNext = PlaybackUpNextLookup.Found(
                        PlaybackUpNext(
                            PlaybackTarget(FilesItemId(FIXTURE_FILE_ID + 1), STATES_NEXT_TITLE),
                            STATES_FOLDER,
                        ),
                    ),
                    onOpenInVlc = {},
                    onPlayInVlc = playInVlc,
                )
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Loading").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-st-p1-loading")

        content = PlaybackContent.Failed(PlaybackFailure.MediaCredentialUnavailable(IOException()))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Try again").assertIsFocused()
        elapse(POSTER_MILLIS)
        screenshot("androidtv-st-p2-error")

        content = PlaybackContent.Failed(PlaybackFailure.MediaUnsupported(IOException()))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Open in VLC").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Open in VLC").assertIsFocused()
        elapse(POSTER_MILLIS)
        screenshot("androidtv-st-p3-unsupported")

        content = PlaybackContent.Loading(PlaybackRequestId(1L))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Loading").fetchSemanticsNodes().isNotEmpty() }
        content = PlaybackContent.Conversion(PlaybackConversionState.Converting(BOARD_CONVERSION_PERCENT))
        awaitConversionStatus("42%")
        elapse(POSTER_MILLIS)
        compose.onNodeWithText("Check again").assertIsFocused()
        screenshot("androidtv-st-p4-mp4")
        playInVlc = {}
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Play in VLC now").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Check again").assertIsFocused()
        screenshot("androidtv-st-p4-mp4-vlc")

        content = PlaybackContent.Ready(source)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame && it.duration > 0L }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { factory.current().let { it.seekTo(it.duration - UP_NEXT_LEAD_MILLIS) } }
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag(TV_UP_NEXT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Playing in 10").assertExists()
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeBy(UP_NEXT_STEP_MILLIS)
            compose.onAllNodesWithText("Playing in 8").fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.advanceTimeBy(UP_NEXT_STEP_MILLIS * 2)
        compose.onNodeWithText("Play now").assertIsFocused()
        screenshot("androidtv-st-p8-upnext")
    }

    @Test
    fun failureScreensAlwaysFocusAnAction() {
        var content by mutableStateOf<PlaybackContent>(
            PlaybackContent.Failed(PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IOException("proof")))),
        )
        var openInVlc by mutableStateOf<(() -> Unit)?>(null)
        var playInVlc by mutableStateOf<(() -> Unit)?>(null)
        compose.setContent {
            PutioTvTheme {
                TvPlayerScreen(
                    state = playbackState(
                        target = PlaybackTarget(FilesItemId(FIXTURE_FILE_ID), STATES_TITLE, PlaybackMediaType.VIDEO),
                        content = content,
                        nextRequestValue = 2L,
                    ),
                    onBack = {},
                    onRetry = {},
                    onPlayerFailure = { _, _ -> },
                    playerFactory = ProofPlayerFactory(),
                    autoplayNextVideo = false,
                    onPlaybackEnded = { true },
                    onOpenInVlc = openInVlc,
                    onPlayInVlc = playInVlc,
                )
            }
        }
        captureFocused("Connection lost", "Try again", "failure-01-connection-lost")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Go back").assertIsFocused()
        screenshot("failure-02-connection-lost-go-back")

        fun retryInto(next: PlaybackContent) {
            content = PlaybackContent.Loading(PlaybackRequestId(2L))
            compose.waitForIdle()
            content = next
        }

        val crash = PutioFailure.Unexpected(IllegalStateException("proof"))
        retryInto(PlaybackContent.Failed(PlaybackFailure.Putio(crash)))
        captureFocused("Playback error", "Try again", "failure-03-playback-error")

        retryInto(PlaybackContent.Failed(PlaybackFailure.MediaCredentialUnavailable(IOException())))
        captureFocused("Playback link expired", "Try again", "failure-04-link-expired")

        val cause = PutioConfigurationException("proof")
        retryInto(PlaybackContent.Failed(PlaybackFailure.Putio(PutioFailure.AccessDenied(cause))))
        captureFocused("You don’t have access to this file.", "Go back", "failure-05-access-denied")

        val cantPlay = PlaybackContent.Failed(PlaybackFailure.MediaUnsupported(IOException()))
        retryInto(cantPlay)
        captureFocused("Can’t play this here", "Go back", "failure-06-cant-play-no-vlc")
        openInVlc = {}
        retryInto(cantPlay)
        captureFocused("This format needs another player.", "Open in VLC", "failure-07-cant-play-vlc")

        val unsupported = PlaybackContent.Unsupported(PutioFileType.VIDEO)
        retryInto(unsupported)
        captureFocused("Can’t play this here", "Go back", "failure-08-no-converted-no-vlc")
        playInVlc = {}
        retryInto(unsupported)
        captureFocused("Can’t play this here", "Open in VLC", "failure-09-no-converted-vlc")
    }

    private fun captureFocused(text: String, focused: String, label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(focused).fetchSemanticsNodes().any {
                it.config.getOrNull(SemanticsProperties.Focused) == true
            }
        }
        compose.onNodeWithText(focused).assertIsFocused()
        elapse(POSTER_MILLIS)
        screenshot(label)
    }

    @Test
    fun audioSubtitlesAndSpeedSheetsJoinTheBackStack() {
        val factory = mountFilesWithPlayer(SubtitleStartupPolicy(showSubtitles = true, autoSelectSubtitles = true))
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) {
            it.isPlaying && factory.renderedFrame && it.currentPosition > 1_000L &&
                it.currentTracks.playbackAudioTracks().size == 2 && selectedSubtitle(it) != null
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(SUBTITLE_CUES_TAG).fetchSemanticsNodes().isNotEmpty() }
        screenshot("30-subtitles-automatic")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription(AUDIO, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        screenshot("32-audio-sheet")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { selectedAudioLanguage(it) == "de" }
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription(AUDIO, substring = true).assertIsSelected()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription(SUBTITLES, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Off").fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        screenshot("34-subtitles-sheet")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { C.TRACK_TYPE_TEXT in it.trackSelectionParameters.disabledTrackTypes }
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(SUBTITLE_CUES_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("$SUBTITLES Off").assertIsSelected()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        awaitPlayer(factory) { !it.playWhenReady }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.runOnIdle { assertFalse("A skip keeps the pause", factory.current().playWhenReady) }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying }
        elapse(STEP_PAUSE_MILLIS)
        compose.runOnIdle {
            assertTrue(C.TRACK_TYPE_TEXT in factory.current().trackSelectionParameters.disabledTrackTypes)
            assertNull(selectedSubtitle(factory.current()))
            assertEquals("de", selectedAudioLanguage(factory.current()))
        }
        compose.onNodeWithTag(SUBTITLE_CUES_TAG).assertDoesNotExist()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription(SPEED, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertExists()
        compose.onNodeWithContentDescription(SPEED, substring = true).assertIsSelected()
        compose.runOnIdle { assertNotNull("Still in playback", playing) }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.playbackParameters.speed == 1.25f }
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("$SPEED 1.25×").assertIsSelected()

        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        compose.runOnIdle { assertNotNull(playing) }
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.runOnIdle { playing == null } }
        compose.onNodeWithContentDescription("Play $FIXTURE_TITLE").assertIsFocused()
    }

    @Test
    fun subtitleSheetNamesSourcesAndShowsEmptyAndFailedStates() {
        val plain = arguments.getString("putio.tv.player.noSubtitlesFixture")
        val hls = arguments.getString("putio.tv.player.hlsSubtitlesFixture")
        assumeTrue("Needs the no-subtitles and HLS subtitles fixtures", plain != null && hls != null)
        val empty = localSource(requireNotNull(plain))
        val missingSidecar = empty.copy(
            subtitles = PlaybackSubtitles.Sidecar(
                listOf(foundSubtitle(File(File(requireNotNull(plain)).parentFile, "missing.srt").path)),
            ),
        )
        val standard = localSource(requireNotNull(hls)).copy(subtitles = PlaybackSubtitles.Embedded)
        val factory = ProofPlayerFactory()
        var content by mutableStateOf<PlaybackContent>(PlaybackContent.Ready(empty))
        compose.setContent {
            PutioTvTheme {
                TvPlayerScreen(
                    state = playbackState(
                        target = PlaybackTarget(FilesItemId(FIXTURE_FILE_ID), SHEET_TITLE, PlaybackMediaType.VIDEO),
                        content = content,
                        nextRequestValue = 2L,
                    ),
                    onBack = {},
                    onRetry = {},
                    onPlayerFailure = { failure, _ -> error("Local playback failed: $failure") },
                    playerFactory = factory,
                    subtitleStartupPolicy = SubtitleStartupPolicy(showSubtitles = true, autoSelectSubtitles = false),
                )
            }
        }

        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame }
        openSubtitlesSheet()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(NO_CAPTIONS).fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-650-no-captions")
        compose.pressKey(KeyEvent.KEYCODE_BACK)

        compose.runOnIdle { content = PlaybackContent.Ready(missingSidecar) }
        awaitPlayer(factory) {
            it.isPlaying && factory.renderedFrame && it.currentTracks.playbackSubtitleTracks().size == 1
        }
        openSubtitlesSheet()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Türkçe", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText("Türkçe", substring = true) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(15_000) { compose.onAllNodesWithText(SUBTITLES_FAILED).fetchSemanticsNodes().isNotEmpty() }
        awaitPlayer(factory) { it.playbackState == Player.STATE_READY && selectedSubtitle(it) == null }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-650-subtitles-failed")

        compose.runOnIdle {
            content = PlaybackContent.Ready(standard)
        }
        awaitPlayer(factory) { it.isPlaying && it.currentTracks.playbackSubtitleTracks().size == 2 }
        openSubtitlesSheet()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Size and timing").fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-650-standard-sources")
        assertTrue(compose.onAllNodesWithText("In this file").fetchSemanticsNodes().isEmpty())
        compose.onNode(hasText("Size and timing") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(CAPTION_FOOTNOTE).fetchSemanticsNodes().isNotEmpty() }
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("androidtv-650-size-and-timing")
    }

    @Test
    fun anAudioRenditionThatFailsToLoadRestoresTheTrackThatPlayed() {
        val fixture = arguments.getString("putio.tv.player.failingAudioFixture")
        assumeTrue("Needs the HLS fixture whose second audio rendition is missing", fixture != null)
        val factory = ProofPlayerFactory()
        var failure by mutableStateOf<PlaybackFailure?>(null)
        compose.setContent {
            PutioTvTheme {
                TvPlayerScreen(
                    state = playbackState(
                        target = PlaybackTarget(FilesItemId(FIXTURE_FILE_ID), RENDITION_TITLE, PlaybackMediaType.VIDEO),
                        content = PlaybackContent.Ready(localSource(requireNotNull(fixture))),
                        nextRequestValue = 2L,
                    ),
                    onBack = {},
                    onRetry = {},
                    onPlayerFailure = { value, _ -> failure = value },
                    playerFactory = factory,
                )
            }
        }

        awaitPlayer(factory) {
            it.isPlaying && factory.renderedFrame && it.currentTracks.playbackAudioTracks().size == 2 &&
                selectedAudioLanguage(it) == "en"
        }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { !it.playWhenReady }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription(AUDIO, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        elapse(DIALOG_EXIT_MILLIS)
        screenshot("720-01-audio-sheet")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)

        compose.waitUntil(30_000) { compose.onAllNodesWithText(AUDIO_FAILED).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(30_000) {
            compose.runOnIdle {
                val player = factory.current()
                player.playerError == null && player.playbackState == Player.STATE_READY &&
                    selectedAudioLanguage(player) == "en"
            }
        }
        screenshot("720-02-audio-restored")
        compose.runOnIdle { assertNull("Playback kept going", failure) }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_UP)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && selectedAudioLanguage(it) == "en" }
        val resumedAt = compose.runOnIdle { factory.current().currentPosition }
        elapse(BOARD_PLAY_MILLIS)
        awaitPlayer(factory) { it.currentPosition > resumedAt }
        screenshot("720-03-playing-on")
        compose.runOnIdle { assertNull(failure) }
    }

    private fun openSubtitlesSheet() {
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription(SUBTITLES, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        val subtitlesChip = hasContentDescription(SUBTITLES, substring = true) and isSelected()
        repeat(CHIP_ROW_MAX) {
            if (compose.onAllNodes(subtitlesChip).fetchSemanticsNodes().isEmpty()) {
                compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
        }
        compose.onNode(subtitlesChip).assertExists()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun foundSubtitle(path: String): PlaybackSubtitle {
        val file = File(path).canonicalFile
        require(file.toPath().startsWith(requireNotNull(context.getExternalFilesDir(null)).canonicalFile.toPath()))
        val url = PutioCredentialUrl::class.java.getDeclaredConstructor(String::class.java)
            .newInstance(Uri.fromFile(file).toString())
        return PlaybackSubtitle(
            format = "srt",
            key = "found-tr",
            language = "Turkish",
            languageCode = "tur",
            name = "Türkçe",
            source = "opensubtitles",
            url = url,
        )
    }

    @Test
    fun automaticSubtitlesStartOnTheAccountsDefaultOverTheCaptionLanguage() {
        val fixture = arguments.getString("putio.tv.player.defaultSubtitleFixture")
        assumeTrue("Needs the two-subtitle fixture", fixture != null)
        val enabled = shellOutput("settings get secure accessibility_captioning_enabled")
        val locale = shellOutput("settings get secure accessibility_captioning_locale")
        shell("settings put secure accessibility_captioning_enabled 1")
        shell("settings put secure accessibility_captioning_locale en_US")
        try {
            val factory = mountFilesWithPlayer(
                SubtitleStartupPolicy(showSubtitles = true, autoSelectSubtitles = true),
                localSource(requireNotNull(fixture)),
            )
            compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitPlayer(factory) {
                it.isPlaying && factory.renderedFrame && it.currentPosition > 1_000L &&
                    it.currentTracks.playbackSubtitleTracks().size == 2 && selectedSubtitle(it) != null
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag(SUBTITLE_CUES_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            compose.runOnIdle { assertEquals("de", selectedSubtitleLanguage(factory.current())) }
            screenshot("70-account-default-subtitle")
            pause()
        } finally {
            restoreSecureSetting("accessibility_captioning_enabled", enabled)
            restoreSecureSetting("accessibility_captioning_locale", locale)
        }
    }

    @Test
    fun hideSubtitlesLeavesNoSubtitlesChip() {
        val factory = mountFilesWithPlayer(SubtitleStartupPolicy(showSubtitles = false, autoSelectSubtitles = true))
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) {
            it.isPlaying && factory.renderedFrame && it.currentPosition > 1_000L &&
                it.currentTracks.playbackAudioTracks().size == 2
        }
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription(AUDIO, substring = true).assertIsSelected()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription(SPEED, substring = true).assertIsSelected()
        compose.onNodeWithContentDescription(SUBTITLES, substring = true).assertDoesNotExist()
        compose.onNodeWithTag(SUBTITLE_CUES_TAG).assertDoesNotExist()
        compose.runOnIdle { assertNull(selectedSubtitle(factory.current())) }
        screenshot("80-hidden-subtitles-no-chip")
        pause()
    }

    private fun selectedSubtitle(player: Player) =
        player.currentTracks.playbackSubtitleTracks().singleOrNull { it.selected }

    private fun selectedSubtitleLanguage(player: Player) =
        selectedSubtitle(player)?.let { it.group.getFormat(it.trackIndex).language }

    private fun selectedAudioLanguage(player: Player) =
        player.currentTracks.playbackAudioTracks().singleOrNull { it.selected }
            ?.let { it.group.getFormat(it.trackIndex).language }

    @Test
    fun conversionThenSessionControlsAndARecoverableError() {
        val conversionStarts = AtomicInteger()
        val factory = mountFilesWithSessionRoute(conversionStarts)
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("Play $CONVERTING_TITLE").assertIsFocused()

        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag(TV_CONVERSION_PROGRESS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(
            "It keeps going if you leave, and playback starts when it’s done.",
        ).assertExists()
        screenshot("49-conversion-starting")
        awaitConversionStatus("35%")
        screenshot("51-conversion-35")
        awaitConversionStatus("80%")
        screenshot("52-conversion-80")
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame && it.currentPosition > 1_000L }
        screenshot("53-converted-playing")
        assertEquals("One conversion start per opening", 1, conversionStarts.get())
        elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + 1_000L)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()

        shell("input keyevent KEYCODE_MEDIA_PLAY_PAUSE")
        awaitPlayer(factory) { !it.playWhenReady }
        compose.onNodeWithContentDescription("Play").assertExists()
        screenshot("54-remote-paused")
        pause()
        shell("input keyevent KEYCODE_MEDIA_PLAY_PAUSE")
        awaitPlayer(factory) { it.isPlaying }
        screenshot("55-remote-playing")

        val system = sessionController()
        assertEquals(CONVERTING_TITLE, system.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE))
        assertEquals(android.media.session.PlaybackState.STATE_PLAYING, system.playbackState?.state)
        elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + 1_000L)
        compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
        system.transportControls.pause()
        awaitPlayer(factory) { !it.playWhenReady }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(TV_PLAYER_CONTROLS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Play").assertExists()
        screenshot("56-system-paused")
        pause()
        system.transportControls.play()
        awaitPlayer(factory) { it.isPlaying }
        screenshot("57-system-playing")
        leavePlayback()
        compose.waitUntil(5_000) { activeSessions().isEmpty() }

        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("Play $OFFLINE_TITLE").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Check your internet connection.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Try again").assertIsFocused()
        screenshot("58-network-error")
        pause()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame && it.currentPosition > 1_000L }
        screenshot("59-retried-playing")
        leavePlayback()
        compose.onNodeWithContentDescription("Play $OFFLINE_TITLE").assertIsFocused()
        screenshot("60-back-on-files-row")
        pause()
    }

    private fun awaitConversionStatus(text: String) {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag(TV_CONVERSION_PERCENT_TAG).fetchSemanticsNodes().any { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } == text
            }
        }
    }

    private fun shell(command: String) {
        shellOutput(command)
        compose.waitForIdle()
    }

    private fun restoreSecureSetting(key: String, value: String) =
        shell(if (value.isEmpty()) "settings delete secure $key" else "settings put secure $key $value")

    private fun shellOutput(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
            .decodeToString().trim().takeUnless { it == "null" }.orEmpty()
    }

    private fun activeSessions(): List<android.media.session.MediaController> {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.adoptShellPermissionIdentity(android.Manifest.permission.MEDIA_CONTENT_CONTROL)
        return try {
            context.getSystemService(android.media.session.MediaSessionManager::class.java)
                .getActiveSessions(null)
                .filter { it.packageName == context.packageName }
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun sessionController(): android.media.session.MediaController {
        compose.waitUntil(5_000) { activeSessions().size == 1 }
        return activeSessions().single()
    }

    private fun mountFilesWithSessionRoute(conversionStarts: AtomicInteger): ProofPlayerFactory {
        val source = localSource()
        val factory = ProofPlayerFactory()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val conversion = ArrayDeque(
            listOf(
                PlaybackResolution.Conversion(PlaybackConversionState.NotAvailable),
                PlaybackResolution.Conversion(PlaybackConversionState.Queued),
                PlaybackResolution.Conversion(PlaybackConversionState.Converting(35.0)),
                PlaybackResolution.Conversion(PlaybackConversionState.Converting(80.0)),
            ),
        )
        var offlineFailed = false
        val repository = object : PlaybackRepository {
            override suspend fun resolve(
                target: PlaybackTarget,
                convertedOnly: Boolean,
            ): PlaybackRepositoryResult<PlaybackResolution> =
                when {
                    target.fileId.value == FIXTURE_FILE_ID && conversion.isNotEmpty() ->
                        PlaybackRepositoryResult.Success(conversion.removeFirst())
                    target.fileId.value == OFFLINE_FILE_ID && !offlineFailed -> {
                        offlineFailed = true
                        PlaybackRepositoryResult.Failure(
                            PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(IOException("proof: offline"))),
                        )
                    }
                    else -> PlaybackRepositoryResult.Success(PlaybackResolution.Ready(source))
                }

            override suspend fun startConversion(
                target: PlaybackTarget,
                convertedOnly: Boolean,
            ): PlaybackRepositoryResult<PlaybackResolution> {
                check(target.fileId.value == FIXTURE_FILE_ID)
                conversionStarts.incrementAndGet()
                delay(2_000L)
                return resolve(target)
            }

            override suspend fun findNextVideo(target: PlaybackTarget) = error("No next video expected")
        }
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(
                            row(1, "Documents", PutioFileType.FOLDER),
                            row(FIXTURE_FILE_ID, CONVERTING_TITLE, PutioFileType.VIDEO),
                            row(OFFLINE_FILE_ID, OFFLINE_TITLE, PutioFileType.VIDEO),
                        ),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 1L,
        )
        val focusMemory = mutableMapOf<Long, Long>()
        compose.setContent {
            PutioTvTheme {
                TvPlaybackLayer(
                    playing = controller != null,
                    player = {
                        TvPlaybackRoute(
                            controller = checkNotNull(controller),
                            onExit = {
                                controller?.close()
                                controller = null
                            },
                            onSessionRejected = { error("Unexpected rejection") },
                            playerFactory = factory,
                        )
                    },
                ) {
                    TvShell(
                        account = TvAccount(userId = 1, username = "proof", email = "proof@example.invalid"),
                        onSignOut = {},
                        filesPane = { paneFocus ->
                            TvFilesScreen(
                                state = files,
                                onEvent = { true },
                                onPlayMedia = { item ->
                                    controller = PlaybackController(
                                        PlaybackTarget(item.id, item.name, PlaybackMediaType.VIDEO, FIXTURE_SECONDS),
                                        repository,
                                        scope,
                                    )
                                },
                                modifier = Modifier.focusRequester(paneFocus),
                                focusMemory = focusMemory,
                            )
                        },
                    )
                }
            }
        }
        compose.openTvTab("Files")
        return factory
    }

    private var playing by mutableStateOf<FilesItem?>(null)
    private var controller by mutableStateOf<PlaybackController?>(null)

    private fun leavePlayback() {
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        if (compose.runOnIdle { controller != null }) compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.runOnIdle { controller == null } }
    }

    private fun mountFilesWithResume(
        server: ProofPositionServer,
        source: PlaybackSource = localSource(),
        mediaType: PlaybackMediaType = PlaybackMediaType.VIDEO,
    ): ProofPlayerFactory {
        val factory = ProofPlayerFactory()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = object : PlaybackRepository {
            override suspend fun resolve(
                target: PlaybackTarget,
                convertedOnly: Boolean,
            ) = PlaybackRepositoryResult.Success(
                PlaybackResolution.Ready(source.copy(startFromSeconds = server.startFromSeconds), useStartFrom = true),
            )

            override suspend fun findNextVideo(target: PlaybackTarget) = error("No next video expected")
        }
        val reporting = TvPlaybackReporting(
            scope = scope,
            settings = MutableStateFlow(resumeOnSettings()),
            sessionCurrent = { true },
            write = server::write,
            onSaved = { _, _ -> },
        )
        val media = if (mediaType == PlaybackMediaType.AUDIO) {
            row(FIXTURE_FILE_ID, AUDIO_TITLE, PutioFileType.AUDIO)
        } else {
            row(FIXTURE_FILE_ID, FIXTURE_TITLE, PutioFileType.VIDEO)
        }
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(
                            row(1, "Documents", PutioFileType.FOLDER),
                            media,
                            row(3, "notes.txt", PutioFileType.TEXT),
                        ),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 1L,
        )
        val focusMemory = mutableMapOf<Long, Long>()
        compose.setContent {
            PutioTvTheme {
                TvPlaybackLayer(
                    playing = controller != null,
                    player = {
                        TvPlaybackRoute(
                            controller = checkNotNull(controller),
                            onExit = {
                                controller?.close()
                                controller = null
                            },
                            onSessionRejected = { error("Unexpected rejection") },
                            playerFactory = factory,
                            reporter = reporting,
                        )
                    },
                ) {
                    TvShell(
                        account = TvAccount(userId = 1, username = "proof", email = "proof@example.invalid"),
                        onSignOut = {},
                        filesPane = { paneFocus ->
                            TvFilesScreen(
                                state = files,
                                onEvent = { true },
                                onPlayMedia = { item ->
                                    reporting.startPlayback()
                                    controller = PlaybackController(
                                        PlaybackTarget(item.id, item.name, mediaType, FIXTURE_SECONDS),
                                        repository,
                                        scope,
                                    ).also { started ->
                                        scope.launch { started.answerResumePrompts(item.id, PlaybackEvent.Resume) }
                                    }
                                },
                                modifier = Modifier.focusRequester(paneFocus),
                                focusMemory = focusMemory,
                            )
                        },
                    )
                }
            }
        }
        compose.openTvTab("Files")
        return factory
    }

    private fun resumeOnSettings(): AccountSettingsState =
        AccountSettingsReducer.reduce(
            AccountSettingsReducer.start().state,
            AccountSettingsEvent.LoadSucceeded(
                AccountSettingsRequestId(1),
                AccountSettingsPreferences(
                    historyEnabled = true,
                    trashEnabled = true,
                    showSubtitles = true,
                    autoSelectSubtitles = true,
                    resumePlayback = true,
                ),
            ),
        ).state

    private fun mountFilesWithPlayer(
        subtitleStartupPolicy: SubtitleStartupPolicy? = null,
        source: PlaybackSource = localSource(),
    ): ProofPlayerFactory {
        val factory = ProofPlayerFactory()
        val video = row(FIXTURE_FILE_ID, FIXTURE_TITLE, PutioFileType.VIDEO)
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(
                            row(1, "Documents", PutioFileType.FOLDER),
                            video,
                            row(3, "notes.txt", PutioFileType.TEXT),
                        ),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 1L,
        )
        val focusMemory = mutableMapOf<Long, Long>()
        compose.setContent {
            PutioTvTheme {
                TvPlaybackLayer(
                    playing = playing != null,
                    player = {
                        val item = checkNotNull(playing)
                        TvPlayerScreen(
                            state = playbackState(
                                target = PlaybackTarget(item.id, item.name, PlaybackMediaType.VIDEO),
                                content = PlaybackContent.Ready(source),
                                nextRequestValue = 2L,
                            ),
                            onBack = { playing = null },
                            onRetry = { error("Unexpected retry") },
                            onPlayerFailure = { failure, _ -> error("Local playback failed: $failure") },
                            playerFactory = factory,
                            subtitleStartupPolicy = subtitleStartupPolicy,
                        )
                    },
                ) {
                    TvShell(
                        account = TvAccount(userId = 1, username = "proof", email = "proof@example.invalid"),
                        onSignOut = {},
                        filesPane = { paneFocus ->
                            TvFilesScreen(
                                state = files,
                                onEvent = { true },
                                onPlayMedia = { playing = it },
                                modifier = Modifier.focusRequester(paneFocus),
                                focusMemory = focusMemory,
                            )
                        },
                    )
                }
            }
        }
        compose.openTvTab("Files")
        return factory
    }

    @Test
    fun longHlsHoldAcceleratesThroughAllThreeStages() {
        val fixture = arguments.getString("putio.tv.player.longHlsFixture")
        assumeTrue("Needs a twelve-minute HLS fixture", fixture != null)
        val source = localSource(requireNotNull(fixture))
        require(source.kind == PlaybackSourceKind.HLS)
        val factory = mountFilesWithPlayer(source = source)
        compose.onNodeWithContentDescription("Open Documents").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitPlayer(factory) { it.isPlaying && factory.renderedFrame && it.duration >= 720_000L }
        for (duration in listOf(3_000L, 5_500L)) {
            elapse(TV_PLAYER_CONTROLS_HIDE_DELAY_MILLIS + 1_000L)
            compose.onNodeWithTag(TV_PLAYER_CONTROLS_TAG).assertDoesNotExist()
            val before = compose.runOnIdle { factory.current().currentPosition }
            val elapsed = hold(KeyEvent.KEYCODE_DPAD_RIGHT, duration)
            val travel = compose.runOnIdle { factory.current().currentPosition } - before
            fun expected(ms: Long) = 10_000L + 40 * ms.coerceAtMost(2_000L) +
                80 * (ms - 2_000L).coerceIn(0L, 2_000L) + 160 * (ms - 4_000L).coerceAtLeast(0L)
            val range = (expected(elapsed - 250L) - 1_000L)..(expected(elapsed) + 1_000L)
            assertTrue("Held $elapsed ms, moved $travel ms, expected $range", travel in range)
            awaitPlayer(factory) { it.isPlaying && it.playbackState == Player.STATE_READY }
            compose.runOnIdle { factory.current().seekTo(0L) }
            awaitPlayer(factory) { it.isPlaying && it.currentPosition < 5_000L }
        }
    }

    private fun hold(keyCode: Int, millis: Long): Long {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downAt = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(downAt, downAt, KeyEvent.ACTION_DOWN, keyCode, 0))
        var repeats = 0
        var lastDown = downAt
        while (SystemClock.uptimeMillis() - downAt < millis) {
            SystemClock.sleep(KEY_REPEAT_MILLIS)
            repeats += 1
            lastDown = SystemClock.uptimeMillis()
            instrumentation.sendKeySync(
                KeyEvent(downAt, lastDown, KeyEvent.ACTION_DOWN, keyCode, repeats),
            )
        }
        instrumentation.sendKeySync(KeyEvent(downAt, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0))
        compose.waitForIdle()
        return lastDown - downAt
    }

    private fun pause() = elapse(STEP_PAUSE_MILLIS)

    private fun elapse(millis: Long) {
        var remaining = millis
        while (remaining > 0) {
            val step = minOf(ELAPSE_STEP_MILLIS, remaining)
            Thread.sleep(step)
            compose.mainClock.advanceTimeBy(step)
            remaining -= step
        }
    }

    private fun awaitPlayer(factory: ProofPlayerFactory, predicate: (Player) -> Boolean) {
        compose.waitUntil(30_000) {
            compose.runOnIdle {
                factory.player?.let {
                    check(it.playerError == null) { "Playback failed: ${it.playerError?.errorCodeName}" }
                    predicate(it)
                } == true
            }
        }
    }

    private fun localSource(
        fixture: String = requireNotNull(arguments.getString("putio.tv.player.fixture")),
    ): PlaybackSource {
        val file = File(fixture).canonicalFile
        require(file.toPath().startsWith(requireNotNull(context.getExternalFilesDir(null)).canonicalFile.toPath()))
        require(file.isFile && file.canRead()) { "Fixture is not readable: $file" }
        val url = PutioCredentialUrl::class.java.getDeclaredConstructor(String::class.java)
            .newInstance(Uri.fromFile(file).toString())
        return PlaybackSource(
            fileId = FIXTURE_FILE_ID,
            kind = if (file.extension == "m3u8") PlaybackSourceKind.HLS else PlaybackSourceKind.ORIGINAL,
            url = url,
            startFromSeconds = 0.0,
            subtitles = PlaybackSubtitles.None,
        )
    }

    private fun row(id: Long, name: String, type: PutioFileType) = FilesItem(
        id = FilesItemId(id),
        parentId = FilesFolder.Root.id,
        name = name,
        type = type,
        sizeBytes = 1L,
        createdAt = "2026-09-30T10:00:00Z",
    )

    private fun screenshot(label: String) =
        compose.captureProof(proofDirectory("tv-player-proof-${runId()}"), label)

    private fun runId(): UUID = UUID.fromString(requireNotNull(arguments.getString("putio.tv.player.runId")))
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private companion object {
        const val FIXTURE_FILE_ID = 9_340_001L
        const val FIXTURE_TITLE = "TV player proof.mp4"
        const val CONVERTING_TITLE = "Needs conversion.avi"
        const val OFFLINE_TITLE = "Offline first.mp4"
        const val OFFLINE_FILE_ID = 9_340_002L
        const val STEP_PAUSE_MILLIS = 1_500L
        const val HOLD_MILLIS = 850L
        const val KEY_REPEAT_MILLIS = 50L
        const val ELAPSE_STEP_MILLIS = 100L
        const val FIXTURE_SECONDS = 90.0
        const val SAVED_SECONDS = 45.0
        const val NEAR_END_SAVED_SECONDS = 70.0
        const val AUDIO_TITLE = "Harbor tune.m4a"
        const val POSITION_INTERVAL_MILLIS = 10_000L
        const val RESUME_PREFIX = "Resume from"
        const val AUDIO = "Audio:"
        const val SUBTITLES = "Subtitles:"
        const val SPEED = "Playback speed"
        const val BOARD_TITLE = "TV player proof.mkv"
        const val BOARD_RESUME_SECONDS = 190.0
        const val BOARD_NEXT_TITLE = "TV player proof 2.mkv"
        const val BOARD_OFFSET_STEPS = 5
        const val BOARD_PLAY_MILLIS = 1_500L
        const val DIALOG_EXIT_MILLIS = 500L
        const val POSTER_MILLIS = 1_500L
        const val UP_NEXT_LEAD_MILLIS = 1_500L
        const val UP_NEXT_STEP_MILLIS = 100L
        const val BOARD_CONVERSION_PERCENT = 42.0
        const val STATES_TITLE = "Low Tide.mp4"
        const val SHEET_TITLE = "Subtitle sheet proof.mp4"
        const val CHIP_ROW_MAX = 4
        const val NO_CAPTIONS = "No captions available"
        const val SUBTITLES_FAILED = "Couldn’t load subtitles"
        const val AUDIO_FAILED = "Couldn’t switch audio track"
        const val RENDITION_TITLE = "Audio rendition proof.mp4"
        const val CAPTION_FOOTNOTE = "Font and colours follow your TV’s caption settings."
        const val STATES_NEXT_TITLE = "Low Tide.part2.mp4"
        const val STATES_FOLDER = "Low Tide"
    }
}

private class ProofPositionServer(var startFromSeconds: Double) {
    val writes = mutableListOf<Double>()

    @Suppress("UNUSED_PARAMETER")
    suspend fun write(fileId: Long, seconds: Double): PlaybackRepositoryResult<Unit> {
        writes += seconds
        startFromSeconds = seconds
        return PlaybackRepositoryResult.Success(Unit)
    }
}

@UnstableApi
private class ProofPlayerFactory : TvPlayerFactory {
    var player: Player? = null
        private set
    var renderedFrame = false
        private set
    fun current(): Player = checkNotNull(player)

    fun released(player: Player): Boolean = (player as ExoPlayer).isReleased

    override fun create(context: Context, mediaType: PlaybackMediaType): Player =
        DefaultTvPlayerFactory.create(context, mediaType).also { created ->
            player = created
            renderedFrame = false
            created.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    renderedFrame = true
                }
            })
        }

    override fun publish(context: Context, player: Player): java.io.Closeable =
        DefaultTvPlayerFactory.publish(context, player)
}
