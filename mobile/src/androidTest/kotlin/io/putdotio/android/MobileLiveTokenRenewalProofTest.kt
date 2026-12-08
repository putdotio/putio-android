package io.putdotio.android

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.auth.MobileAuthState
import io.putdotio.android.auth.MobileOAuthRuntime
import io.putdotio.android.downloads.MobileDownloadCache
import io.putdotio.android.playback.DefaultMobilePlayerFactory
import io.putdotio.android.playback.PlaybackMediaType
import io.putdotio.sdk.PutioClient
import io.putdotio.sdk.account.AccountDownloadToken
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class MobileLiveTokenRenewalProofTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val arguments get() = InstrumentationRegistry.getArguments()

    @Before
    fun optIn() {
        assumeTrue(
            "Live token renewal proof requires opt-in",
            arguments.getString("putio.token.renewal.enabled") == "true",
        )
    }

    @Test
    fun aStreamWithARefusedDownloadTokenKeepsPlaying() {
        val runtime = MobileOAuthRuntime.get(context)
        val downloads = MobileDownloadCache.get(context)
        runtime.ensureSessionRestored(downloads::markSessionSettled)
        val session = runBlocking { runtime.awaitSettledSession(SESSION_TIMEOUT) }
        check(session is MobileAuthState.SignedIn) { "Sign in devs-auto before this proof: $session" }
        val fileId = requireNotNull(arguments.getString("putio.token.renewal.fileId")).toLong()
        val runId = requireNotNull(arguments.getString("putio.token.renewal.runId"))
        val refused = AccountDownloadToken("refused-$runId")
        val stream = PutioClient().files.buildOriginalStreamRequest(fileId, refused).url
        var player: Player? = null
        var error: PlaybackException? = null
        instrumentation.runOnMainSync {
            player = DefaultMobilePlayerFactory.create(context, PlaybackMediaType.AUDIO).apply {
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
            val played = awaitMain(PLAY_TIMEOUT_MILLIS) {
                error != null || checkNotNull(player).currentPosition >= PLAYED_MILLIS
            }
            assertNull("Playback failed: ${error?.errorCodeName} ${error?.cause}", error)
            assertTrue("Playback did not reach $PLAYED_MILLIS ms", played)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
        }
    }

    private fun awaitMain(timeoutMillis: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            var met = false
            instrumentation.runOnMainSync { met = predicate() }
            if (met) return true
            Thread.sleep(POLL_MILLIS)
        }
        return false
    }

    private companion object {
        val SESSION_TIMEOUT = 30.seconds
        const val PLAY_TIMEOUT_MILLIS = 30_000L
        const val PLAYED_MILLIS = 3_000L
        const val POLL_MILLIS = 250L
    }
}
