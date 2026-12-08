package io.putdotio.android.tv

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.putdotio.android.files.FilesFolder
import io.putdotio.android.files.FilesPage
import io.putdotio.android.search.AppConfigRecentSearchStore
import io.putdotio.android.search.RecentSearchConfig
import io.putdotio.android.search.SEARCH_HISTORY_ENABLED_KEY
import io.putdotio.android.search.SEARCH_HISTORY_KEY
import io.putdotio.sdk.files.PutioFileType
import java.util.Collections
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

@RunWith(AndroidJUnit4::class)
class TvSearchHistoryProofTest {
    private val compose = createAndroidComposeRule<TvProofActivity>()
    private val optIn = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeTrue(
                    "TV search history proof requires opt-in",
                    arguments.getString("putio.tv.searchHistory.enabled") == "true",
                )
                runId()
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(optIn).around(compose)

    private val writes: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var serverConfig = RecentSearchConfig(enabled = true, terms = listOf("earlier"))

    @Test
    fun onlySubmittedAndOpenedSearchesAreKeptAndSettingsToggleAndClearThem() {
        compose.mountTvProofSession(dependencies())
        compose.waitUntil(5_000) { hasContentDescription("Open $HOME_FOLDER") }

        compose.openTvTab("Search")
        compose.waitUntil(5_000) { hasContentDescription("Search again for earlier") }
        screenshot("01-stored-term")

        typeSlowly("map")
        screenshot("02-typed-slowly")
        assertIdleChips("earlier")

        typeSlowly("map")
        focus("Open $FOLDER")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { hasContentDescription(INSIDE) }
        compose.pressKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { isFocused("Open $FOLDER") }
        screenshot("03-opened-result")
        focus("Search files")
        assertIdleChips("map", "earlier")

        submit("harbor")
        compose.waitUntil(5_000) { hasContentDescription("Open $FOLDER") }
        assertIdleChips("harbor", "map", "earlier")
        screenshot("04-submitted-kept")

        compose.pressKey(KeyEvent.KEYCODE_MENU, STEP_MILLIS)
        button("Show search history").assertIsFocused()
        screenshot("05-settings")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, STEP_MILLIS)
        button("Clear search history").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { !hasContentDescription("Search again for harbor") }
        assertChips()
        field().assertIsFocused()
        screenshot("06-cleared")

        submit("river")
        compose.waitUntil(5_000) { hasContentDescription("Open $FOLDER") }
        assertIdleChips("river")
        compose.pressKey(KeyEvent.KEYCODE_MENU, STEP_MILLIS)
        button("Show search history").assertIsFocused()
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { !hasContentDescription("Search again for river") }
        compose.pressKey(KeyEvent.KEYCODE_BACK, STEP_MILLIS)
        field().assertIsFocused()

        submit("meadow")
        compose.waitUntil(5_000) { hasContentDescription("Open $FOLDER") }
        assertIdleChips()
        screenshot("07-off-nothing-kept")
        compose.pressKey(KeyEvent.KEYCODE_MENU, STEP_MILLIS)
        button("Show search history").assertIsFocused()
        assertEquals(0, compose.onAllNodesWithText("Clear search history").fetchSemanticsNodes().size)
        screenshot("08-settings-off")
        compose.pressKey(KeyEvent.KEYCODE_DPAD_CENTER, STEP_MILLIS)
        compose.pressKey(KeyEvent.KEYCODE_BACK, STEP_MILLIS)

        submit("lantern")
        compose.waitUntil(5_000) { hasContentDescription("Open $FOLDER") }
        assertIdleChips("lantern")
        screenshot("09-on-again")
        focus("Search again for lantern")
        screenshot("10-chip-focused")

        compose.waitUntil(5_000) { writes.size == EXPECTED_WRITES.size }
        assertEquals(EXPECTED_WRITES, writes.toList())
    }

    private fun typeSlowly(term: String) {
        field().assertIsFocused().performTextClearance()
        term.forEach { key ->
            field().assertIsFocused().performTextInput(key.toString())
            Thread.sleep(SETTLE_MILLIS)
            compose.waitUntil(5_000) { hasContentDescription("Open $FOLDER") }
        }
    }

    private fun assertIdleChips(vararg terms: String) {
        field().assertIsFocused().performTextClearance()
        compose.waitForIdle()
        assertChips(*terms)
    }

    private fun dependencies(): TvSessionDependencies {
        val home = proofItem(HOME_FOLDER_ID, HOME_FOLDER, PutioFileType.FOLDER, FilesFolder.Root.id)
        val folder = proofItem(FOLDER_ID, FOLDER, PutioFileType.FOLDER, FilesFolder.Root.id)
        val inside = proofItem(INSIDE_ID, INSIDE, PutioFileType.PDF, folder.id)
        return tvProofDependencies(
            listings = mapOf(
                FilesFolder.Root.id to FilesPage(listOf(home), null),
                folder.id to FilesPage(listOf(inside), null, parent = folder),
            ),
            searchResults = listOf(folder),
            recentSearchStore = { scope ->
                AppConfigRecentSearchStore(
                    loadConfig = { serverConfig },
                    saveTerms = {
                        serverConfig = serverConfig.copy(terms = it)
                        writes += "$SEARCH_HISTORY_KEY=$it"
                    },
                    saveEnabled = {
                        serverConfig = serverConfig.copy(enabled = it)
                        writes += "$SEARCH_HISTORY_ENABLED_KEY=$it"
                    },
                    parentScope = scope,
                )
            },
        )
    }

    private fun submit(term: String) {
        field().assertIsFocused().performTextClearance()
        field().performTextInput(term)
        field().performImeAction()
        compose.waitForIdle()
    }

    private fun assertChips(vararg terms: String) {
        val shown = compose.onAllNodesWithContentDescription("Search again for ", substring = true)
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                    ?.removePrefix("Search again for ")
            }
        assertEquals(terms.toList(), shown)
    }

    private fun field(): SemanticsNodeInteraction = compose.onNodeWithContentDescription("Search files")

    private fun button(label: String): SemanticsNodeInteraction = compose.onNode(hasText(label) and hasClickAction())

    private fun hasContentDescription(label: String) =
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()

    private fun isFocused(label: String) = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
        .any { it.config.getOrNull(SemanticsProperties.Focused) == true }

    private fun focus(label: String) {
        repeat(MAX_STEPS) { if (!isFocused(label)) compose.pressKey(KeyEvent.KEYCODE_DPAD_DOWN, STEP_MILLIS) }
        repeat(MAX_STEPS) { if (!isFocused(label)) compose.pressKey(KeyEvent.KEYCODE_DPAD_UP, STEP_MILLIS) }
        compose.onNodeWithContentDescription(label).assertIsFocused()
    }

    private fun screenshot(label: String) =
        compose.captureProof(proofDirectory("tv-search-history-proof-${runId()}"), label)

    private fun runId(): UUID = UUID.fromString(requireNotNull(arguments.getString("putio.tv.searchHistory.runId")))
    private val arguments get() = InstrumentationRegistry.getArguments()

    private companion object {
        const val HOME_FOLDER_ID = 43L
        const val HOME_FOLDER = "Other folder"
        const val FOLDER_ID = 44L
        const val INSIDE_ID = 45L
        const val FOLDER = "Sample folder"
        const val INSIDE = "notes.pdf"
        const val MAX_STEPS = 8
        const val STEP_MILLIS = 400L
        const val SETTLE_MILLIS = 800L
        val EXPECTED_WRITES = listOf(
            "$SEARCH_HISTORY_KEY=[map, earlier]",
            "$SEARCH_HISTORY_KEY=[harbor, map, earlier]",
            "$SEARCH_HISTORY_KEY=[]",
            "$SEARCH_HISTORY_KEY=[river]",
            "$SEARCH_HISTORY_KEY=[]",
            "$SEARCH_HISTORY_ENABLED_KEY=false",
            "$SEARCH_HISTORY_ENABLED_KEY=true",
            "$SEARCH_HISTORY_KEY=[lantern]",
        )
    }
}
