package io.putdotio.android.tv

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.android.tv.auth.TvAuthRuntime
import io.putdotio.android.tv.auth.TvAuthState
import io.putdotio.android.tv.player.DefaultTvPlayerFactory
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.account.AccountDownloadToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvLiveTokenRenewalProofTest {
    private val arguments = InstrumentationRegistry.getArguments()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun aStreamWithARefusedDownloadTokenKeepsPlaying() {
        val fileId = arguments.getString("putio.tv.token.renewal.fileId")?.toLongOrNull()
        val runId = arguments.getString("putio.tv.token.renewal.runId")
        assumeTrue("TV token renewal live proof requires a file id and a run id", fileId != null && runId != null)
        val context = instrumentation.targetContext
        runBlocking {
            val runtime = withContext(Dispatchers.Main) { TvAuthRuntime.get(context) }
            withContext(Dispatchers.Main) { runtime.authController.restoreSession(interactive = false) }
            val signedIn = withTimeout(TIMEOUT_MILLIS) {
                runtime.authController.state.first { it is TvAuthState.SignedIn } as TvAuthState.SignedIn
            }
            assertEquals(SHARED_ACCOUNT, signedIn.account.username)
        }
        val refused = AccountDownloadToken("refused-$runId")
        val stream = PutioClient().files.buildAudioStreamUrl(checkNotNull(fileId), refused)
        var player: Player? = null
        var error: PlaybackException? = null
        instrumentation.runOnMainSync {
            player = DefaultTvPlayerFactory.create(context, PlaybackMediaType.AUDIO).apply {
                addListener(
                    object : Player.Listener {
                        override fun onPlayerError(failure: PlaybackException) {
                            error = failure
                        }
                    },
                )
                setMediaItem(MediaItem.fromUri(stream))
                prepare()
                play()
            }
        }
        try {
            val played = awaitMain {
                error != null || checkNotNull(player).currentPosition >= PLAYED_MILLIS
            }
            assertNull("Playback failed: ${error?.errorCodeName} ${error?.cause}", error)
            assertTrue("Playback did not reach $PLAYED_MILLIS ms", played)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
        }
    }

    private fun awaitMain(predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + PLAY_TIMEOUT_MILLIS
        while (System.currentTimeMillis() < deadline) {
            var met = false
            instrumentation.runOnMainSync { met = predicate() }
            if (met) return true
            Thread.sleep(POLL_MILLIS)
        }
        return false
    }

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val PLAY_TIMEOUT_MILLIS = 30_000L
        const val PLAYED_MILLIS = 3_000L
        const val POLL_MILLIS = 250L
        const val SHARED_ACCOUNT = "devs-auto"
    }
}
