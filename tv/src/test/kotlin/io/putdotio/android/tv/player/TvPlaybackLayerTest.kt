package io.putdotio.android.tv.player

import androidx.activity.ComponentActivity
import io.putdotio.android.tv.setTvContent
import io.putdotio.android.tv.pressCenter
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tv.material3.Text
import io.putdotio.android.files.FilesBrowserState
import io.putdotio.android.files.FilesContent
import io.putdotio.android.files.FilesFolder
import io.putdotio.android.files.FilesFolderState
import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesPaging
import io.putdotio.android.onTab
import io.putdotio.android.openTab
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.tv.TvDestination
import io.putdotio.android.tv.TvShell
import io.putdotio.android.tv.auth.TvAccount
import io.putdotio.android.tv.files.TvFilesScreen
import io.putdotio.sdk.files.PutioFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.putdotio.android.files.filesBrowserState

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-television")
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class TvPlaybackLayerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun selectingAVideoPlaysItAndBackReturnsToItsFilesRow() {
        val player = FakePlayer()
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(row(1, "notes.txt", PutioFileType.TEXT), row(9, "Northbound.mp4", PutioFileType.VIDEO)),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 10L,
        )
        val focusMemory = mutableMapOf<Long, Long>()
        val playing = mutableStateOf<FilesItem?>(null)
        setFilesWithPlayback(files, focusMemory, player, playing)
        compose.openTab(TvDestination.Files)
        compose.onNodeWithContentDescription("notes.txt").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithContentDescription("Play Northbound.mp4").assertIsFocused().performKeyInput { pressCenter() }
        compose.onNodeWithTag(TV_PLAYER_TAG).assertIsFocused()
        compose.onNodeWithContentDescription("Play Northbound.mp4").assertDoesNotExist()
        compose.runOnIdle { assertTrue(player.playWhenReady) }

        compose.back()
        assertTrue(playing.value != null)
        compose.back()

        assertNull(playing.value)
        assertTrue(player.released)
        compose.onNodeWithContentDescription("Play Northbound.mp4").assertIsFocused()
    }

    @Test
    fun backFromNowPlayingReturnsToItsFilesRowAtOnce() {
        val player = FakePlayer()
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(row(1, "notes.txt", PutioFileType.TEXT), row(9, "song.mp3", PutioFileType.AUDIO)),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 10L,
        )
        val playing = mutableStateOf<FilesItem?>(null)
        setFilesWithPlayback(files, mutableMapOf(), player, playing)
        compose.openTab(TvDestination.Files)
        compose.onNodeWithContentDescription("notes.txt").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithContentDescription("Play song.mp3").assertIsFocused().performKeyInput { pressCenter() }
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertIsDisplayed()

        compose.back()

        assertNull(playing.value)
        assertTrue(player.released)
        compose.onNodeWithContentDescription("Play song.mp3").assertIsFocused()
    }

    @Test
    fun backFromAudioKeepsItPlayingUnderAMiniPlayerAndFocusesItsFilesRow() {
        val player = FakePlayer()
        val audio = playAudioWithMiniPlayer(player)

        compose.back()

        compose.onNodeWithContentDescription("Play song.mp3").assertIsFocused()
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TV_MINI_PLAYER_TAG).assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(audio.background)
            assertTrue(audio.playing.value != null)
            assertFalse(player.released)
            assertTrue(player.playWhenReady)
        }
    }

    @Test
    fun theMiniPlayerPausesAndReopensThePlayer() {
        val player = FakePlayer()
        val audio = playAudioWithMiniPlayer(player)
        compose.back()

        compose.onNodeWithContentDescription("Pause").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertFalse(player.playWhenReady) }
        compose.onNodeWithContentDescription("Play").assertIsDisplayed()

        compose.onNodeWithContentDescription("Open player").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TV_MINI_PLAYER_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TV_PLAYER_TAG).assertIsFocused()
        compose.runOnIdle {
            assertFalse(audio.background)
            assertFalse(player.released)
        }
    }

    @Test
    fun backOnTheMiniPlayerActsLikeBackOnTheTabBar() {
        playAudioWithMiniPlayer(FakePlayer())
        compose.back()
        compose.onNodeWithContentDescription("Open player").requestFocus().assertIsFocused()

        compose.back()

        compose.onTab("Home").assertIsFocused()
    }

    @Test
    fun backFromNowPlayingOpenedViaMiniPlayerReturnsFocusToOpenPlayer() {
        val player = FakePlayer()
        val audio = playAudioWithMiniPlayer(player)
        compose.back()
        compose.onNodeWithContentDescription("Open player").requestFocus().assertIsFocused().performKeyInput {
            pressCenter()
        }
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TV_MINI_PLAYER_TAG).assertDoesNotExist()

        compose.back()

        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TV_MINI_PLAYER_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription("Open player").assertIsFocused()
        compose.runOnIdle {
            assertTrue(audio.background)
            assertTrue(player.playWhenReady)
        }
    }

    @Test
    fun stoppingAudioFromNowPlayingOpenedViaMiniPlayerFallsBackToFilesRow() {
        val player = FakePlayer()
        val audio = playAudioWithMiniPlayer(player)
        compose.back()
        compose.onNodeWithContentDescription("Open player").requestFocus().assertIsFocused().performKeyInput {
            pressCenter()
        }
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertIsDisplayed()
        compose.runOnIdle { player.playWhenReady = false }

        compose.back()

        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertDoesNotExist()
        compose.onNodeWithTag(TV_MINI_PLAYER_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("Play song.mp3").assertIsFocused()
        compose.runOnIdle { assertNull(audio.playing.value) }
    }

    private fun playAudioWithMiniPlayer(player: FakePlayer): BackgroundAudio {
        val files = filesBrowserState(
            stack = listOf(
                FilesFolderState(
                    FilesFolder.Root,
                    FilesContent.Ready(
                        listOf(row(1, "notes.txt", PutioFileType.TEXT), row(9, "song.mp3", PutioFileType.AUDIO)),
                        FilesPaging.Complete,
                    ),
                ),
            ),
            nextRequestValue = 10L,
        )
        val audio = BackgroundAudio()
        setFilesWithPlayback(
            files,
            mutableMapOf(),
            player,
            audio.playing,
            background = audio,
        )
        compose.openTab(TvDestination.Files)
        compose.onNodeWithContentDescription("notes.txt").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithContentDescription("Play song.mp3").assertIsFocused().performKeyInput { pressCenter() }
        compose.onNodeWithTag(TV_NOW_PLAYING_TAG).assertIsDisplayed()
        return audio
    }

    @Test
    fun backOnTheShellAfterPlaybackStillReachesTheShell() {
        var shellBacks = 0
        var playing by mutableStateOf(true)
        compose.setTvContent {
            TvPlaybackLayer(
                playing = playing,
                player = {
                    TvPlayerScreen(
                        state = readyState(),
                        onBack = { playing = false },
                        onRetry = {},
                        onPlayerFailure = { _, _ -> },
                        playerFactory = { _, _ -> FakePlayer() },
                    )
                },
            ) {
                BackHandler { shellBacks += 1 }
            }
        }
        compose.back()
        compose.back()
        assertEquals(0, shellBacks)
        compose.back()
        assertEquals(1, shellBacks)
    }

    @Test
    fun theShellKeepsItsSavedStateWhilePlaybackShows() {
        var playing by mutableStateOf(false)
        var nextValue = 3
        compose.setTvContent {
            TvPlaybackLayer(
                playing = playing,
                player = { Text("Player") },
            ) {
                val saved by rememberSaveable { mutableIntStateOf(nextValue++) }
                Text("Shell $saved", modifier = Modifier.testTag("shell"))
            }
        }
        compose.onNodeWithText("Shell 3").assertIsDisplayed()
        playing = true
        compose.onNodeWithText("Player").assertIsDisplayed()
        compose.onNodeWithTag("shell").assertDoesNotExist()
        playing = false
        compose.onNodeWithText("Shell 3").assertIsDisplayed()
    }

    private fun setFilesWithPlayback(
        files: FilesBrowserState,
        focusMemory: MutableMap<Long, Long>,
        player: FakePlayer,
        playing: MutableState<FilesItem?>,
        background: BackgroundAudio? = null,
    ) {
        compose.setTvContent {
            val miniPlayerFocus = remember { FocusRequester() }
            LaunchedEffect(playing.value == null) {
                if (playing.value == null) background?.miniPlayer?.returnFocusHandled()
            }
            TvPlaybackLayer(
                playing = playing.value != null,
                background = background?.background == true,
                player = {
                    val item = checkNotNull(playing.value)
                    TvPlayerScreen(
                        state = readyState(
                            name = item.name,
                            mediaType = checkNotNull(PlaybackMediaType.fromFileType(item.type)),
                        ),
                        onBack = { playing.value = null },
                        onRetry = {},
                        onPlayerFailure = { _, _ -> },
                        playerFactory = { _, _ -> player },
                        background = background?.background == true,
                        onBackground = background?.let { audio -> { audio.background = true } },
                        miniPlayer = background?.miniPlayer,
                    )
                },
            ) {
                TvShell(
                    account = TvAccount(userId = 1, username = "user", email = "user@example.com"),
                    onSignOut = {},
                    filesPane = { paneFocus ->
                        TvFilesScreen(
                            state = files,
                            onEvent = { true },
                            onPlayMedia = { playing.value = it },
                            modifier = Modifier.focusRequester(paneFocus),
                            focusMemory = focusMemory,
                        )
                    },
                    trailingFocus = miniPlayerFocus.takeIf {
                        background != null && background.background && playing.value != null &&
                            background.miniPlayer.returnFocus
                    },
                    onTrailingFocusHandled = { background?.miniPlayer?.returnFocusHandled() },
                    trailing = {
                        val item = playing.value
                        if (background != null && background.background && item != null) {
                            TvMiniPlayer(
                                title = item.name,
                                state = background.miniPlayer,
                                onOpen = { background.background = false },
                                openFocus = miniPlayerFocus,
                            )
                        }
                    },
                )
            }
        }
    }

    private class BackgroundAudio {
        val playing = mutableStateOf<FilesItem?>(null)
        var background by mutableStateOf(false)
        val miniPlayer = TvMiniPlayerState()
    }

    private fun row(id: Long, name: String, type: PutioFileType) = FilesItem(
        id = FilesItemId(id),
        parentId = FilesFolder.Root.id,
        name = name,
        type = type,
        sizeBytes = 1L,
        createdAt = "2026-04-20T10:00:00Z",
    )
}
