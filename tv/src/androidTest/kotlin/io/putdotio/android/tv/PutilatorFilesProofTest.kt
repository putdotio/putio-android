package io.putdotio.android.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.MainActivity
import io.putdotio.android.auth.SessionServer
import io.putdotio.android.files.PutilatorFiles
import io.putdotio.android.files.PutilatorFiles.FOLDER
import io.putdotio.android.files.PutilatorFiles.NAME
import io.putdotio.android.tv.auth.TvAuthRuntime
import io.putdotio.android.tv.files.TV_FILES_DETAIL_PRIMARY_TAG
import io.putdotio.android.tv.files.TV_FILES_MOVE_HERE_TAG
import io.putdotio.android.tv.player.tvPlaybackHttp
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class PutilatorFilesProofTest {
    private val args = InstrumentationRegistry.getArguments()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val address = args.getString("putilator.address")
    private val local = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeNotNull(address)
                SessionServer.checkLocalServer(checkNotNull(address))
                InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
                base.evaluate()
                SessionServer.checkLocalServer(address)
            }
        }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(local).around(compose)

    @Test
    fun files() {
        await(hasText("Files"))
        when (val step = args.getString("putilator.step")) {
            "move" -> {
                openFiles()
                compose.pressKey(KEYCODE_DPAD_DOWN)
                chooseAction("Move")
                select(hasText(FOLDER))
                select(hasTestTag(TV_FILES_MOVE_HERE_TAG))
                await(hasContentDescription("Open $FOLDER") and isFocused())
                compose.pressKey(KEYCODE_DPAD_CENTER)
                await(video and isFocused())
            }
            "trash" -> {
                openFiles()
                compose.pressKey(KEYCODE_DPAD_CENTER)
                chooseAction("Move to trash")
                await(hasText("No files whatsoever!"))
            }
            "refuse", "restore" -> {
                compose.openTvTab("Account")
                await(hasText("Library") and isFocused())
                compose.pressKey(KEYCODE_DPAD_RIGHT)
                select(hasText("Manage your trash"))
                select(hasText(NAME))
                val result = if (step == "refuse") {
                    "Couldn’t start restoring “$NAME”."
                } else {
                    "“$NAME” is back in Files."
                }
                await(hasText(result, substring = true))
            }
            "reopen" -> {
                openFiles()
                compose.pressKey(KEYCODE_DPAD_CENTER)
                await(video and isFocused())
                val client = TvAuthRuntime.get(compose.activity).putioClient
                PutilatorFiles.checkStream(client, tvPlaybackHttp, checkNotNull(address))
            }
            else -> error("Missing putilator step")
        }
    }

    private val video = hasContentDescription("Play $NAME")

    private fun openFiles() {
        compose.openTvTab("Files")
        await(hasContentDescription("Open $FOLDER") and isFocused())
    }

    private fun chooseAction(label: String) {
        await(video and isFocused())
        compose.pressKey(KEYCODE_DPAD_RIGHT)
        await(hasTestTag(TV_FILES_DETAIL_PRIMARY_TAG) and isFocused())
        val target = hasText(label) and isFocused()
        repeat(MAX_ACTIONS) {
            if (compose.onAllNodes(target).fetchSemanticsNodes().isNotEmpty()) return select(target)
            compose.pressKey(KEYCODE_DPAD_DOWN)
        }
        error("No focus on $label")
    }

    private fun select(matcher: SemanticsMatcher) {
        await(matcher and isFocused())
        compose.pressKey(KEYCODE_DPAD_CENTER)
    }

    private fun await(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        compose.onNode(matcher).assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT = 15_000L
        const val MAX_ACTIONS = 16
    }
}
