package io.putdotio.android.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.design.PutioTvTheme
import io.putdotio.android.tv.auth.TvLinkPhase
import io.putdotio.android.tv.auth.TvLinkStop
import java.util.UUID
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class TvSignInProofTest {
    private val arguments = InstrumentationRegistry.getArguments()
    private val compose = createAndroidComposeRule<TvProofActivity>()
    private val optIn = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeTrue("TV sign-in proof requires opt-in", arguments.getString("putio.tv.signin.enabled") == "true")
                runId()
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(optIn).around(compose)

    @Before
    fun leaveTouchMode() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @Test
    fun signIn() {
        capture("androidtv-rde2-01-sign-in", "Get a new code") {
            TvLinkScreen(phase = TvLinkPhase.AwaitingLink(CODE), sessionExpired = false, onRequestNewCode = {})
        }
    }

    @Test
    fun signInOffline() {
        capture("androidtv-sign-in-no-connection", "No connection") {
            TvLinkScreen(
                phase = TvLinkPhase.AwaitingLink(CODE),
                sessionExpired = false,
                onRequestNewCode = {},
                offline = true,
            )
        }
    }

    @Test
    fun codeExpired() {
        capture("androidtv-st-s9-code-expired", "This code expired.") {
            TvLinkScreen(
                phase = TvLinkPhase.Stopped(TvLinkStop.CodeExpired, code = CODE),
                sessionExpired = false,
                onRequestNewCode = {},
            )
        }
    }

    @Test
    fun storedSessionUnreadable() {
        capture("androidtv-storage-unreadable", "Try again") {
            TvLinkScreen(
                phase = TvLinkPhase.Stopped(TvLinkStop.SessionUnreadable),
                sessionExpired = false,
                onRequestNewCode = {},
            )
        }
    }

    @Test
    fun sessionExpired() {
        capture("androidtv-st-s8-session-expired", "Welcome back!") {
            TvLinkScreen(phase = TvLinkPhase.AwaitingLink(CODE), sessionExpired = true, onRequestNewCode = {})
        }
    }

    @Test
    fun checkingSession() {
        capture("androidtv-st-s7-session", "Checking your session") {
            TvStartupScreen("Checking your session")
        }
    }

    @Test
    fun offline() {
        capture("androidtv-st-s6-offline", "Try now") { TvOfflineScreen(onTryNow = {}) }
    }

    private fun capture(label: String, waitFor: String, content: @Composable () -> Unit) {
        compose.setContent { PutioTvTheme { content() } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(waitFor).fetchSemanticsNodes().isNotEmpty() }
        compose.captureProof(proofDirectory("tv-signin-proof-${runId()}"), label, STEP_MILLIS)
    }

    private fun runId(): UUID = UUID.fromString(requireNotNull(arguments.getString("putio.tv.signin.runId")))

    private companion object {
        const val CODE = "FXWNPH"
        const val STEP_MILLIS = 400L
    }
}
