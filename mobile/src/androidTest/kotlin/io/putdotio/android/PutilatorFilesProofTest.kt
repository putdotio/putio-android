package io.putdotio.android

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.auth.MobileOAuthRuntime
import io.putdotio.android.auth.SessionServer
import io.putdotio.android.downloads.MobileDownloadCache
import io.putdotio.android.files.MOBILE_FILES_LIST_TAG
import io.putdotio.android.files.MOBILE_FILES_MOVE_ACTION_TAG
import io.putdotio.android.files.MOBILE_FILES_MOVE_HERE_TAG
import io.putdotio.android.files.PutilatorFiles
import io.putdotio.android.files.PutilatorFiles.FOLDER
import io.putdotio.android.files.PutilatorFiles.NAME
import io.putdotio.android.files.mobileFilesMoveFolderTag
import io.putdotio.android.trash.MOBILE_MANAGE_TRASH_TAG
import io.putdotio.android.trash.MOBILE_TRASH_ITEM_RESTORE_TAG
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PutilatorFilesProofTest {
    private val args = InstrumentationRegistry.getArguments()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val address = args.getString("putilator.address")
    private val local = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeNotNull(address)
                SessionServer.checkLocalServer(checkNotNull(address))
                base.evaluate()
                SessionServer.checkLocalServer(address)
            }
        }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(local).around(compose)

    @Test
    fun files() {
        when (val step = args.getString("putilator.step")) {
            "move" -> {
                fileActions()
                await(hasTestTag(MOBILE_FILES_MOVE_ACTION_TAG)).performClick()
                await(hasTestTag(mobileFilesMoveFolderTag(PutilatorFiles.destination))).performClick()
                await(hasTestTag(MOBILE_FILES_MOVE_HERE_TAG) and isEnabled()).performClick()
                compose.waitUntil(TIMEOUT) { compose.onAllNodes(row(NAME)).fetchSemanticsNodes().isEmpty() }
                await(row(FOLDER)).performClick()
                await(row(NAME)).assertIsDisplayed()
            }
            "trash" -> {
                await(row(FOLDER)).performClick()
                fileActions()
                await(hasText("Move to trash") and isEnabled()).performClick()
                await(hasText("No files whatsoever!")).assertIsDisplayed()
            }
            "refuse", "restore" -> {
                await(hasText("Account") and hasAnyAncestor(hasTestTag(MOBILE_NAV_BAR_TAG))).performClick()
                await(hasTestTag(MOBILE_MANAGE_TRASH_TAG)).performScrollTo().performClick()
                await(hasContentDescription("Actions for $NAME")).performClick()
                await(hasTestTag(MOBILE_TRASH_ITEM_RESTORE_TAG)).performClick()
                val result = if (step == "refuse") "Couldn’t start the restore." else "Available again: $NAME"
                await(hasText(result)).assertIsDisplayed()
            }
            "reopen" -> {
                await(row(FOLDER)).performClick()
                await(row(NAME)).assertIsDisplayed()
                val context = compose.activity.applicationContext
                PutilatorFiles.checkStream(
                    MobileOAuthRuntime.get(context).putioClient,
                    MobileDownloadCache.get(context).httpClient,
                    checkNotNull(address),
                )
            }
            else -> error("Missing putilator step")
        }
    }

    private fun fileActions() {
        await(row(NAME)).assertIsDisplayed()
        await(hasContentDescription("Actions for $NAME")).performClick()
    }

    private fun row(name: String) = hasText(name) and hasAnyAncestor(hasTestTag(MOBILE_FILES_LIST_TAG))

    private fun await(matcher: SemanticsMatcher) = compose.onNode(matcher).also {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private companion object { const val TIMEOUT = 15_000L }
}
