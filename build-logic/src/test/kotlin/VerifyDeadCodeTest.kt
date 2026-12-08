import org.junit.Assert.assertEquals
import org.junit.Test

class VerifyDeadCodeTest {
    @Test
    fun reportsRemovedMembersWithNoReferenceOutsideTheirDeclaration() {
        val usage = """
            io.putdotio.android.tv.TvPaneFocusOwner:
                public final void claim(androidx.compose.ui.focus.FocusRequester,androidx.compose.ui.focus.FocusRequester)
                public final void release()
            io.putdotio.android.tv.TvShellKt:
                private static final float PANE_INSET
                public static final float getPANE_INSET()
            io.putdotio.android.playback.TabletopFoldKt:
                public static final float videoClearance-3ABfNKs(io.putdotio.android.playback.TabletopFold,float)
        """.trimIndent().lines()
        val sources = mapOf(
            "tv/src/main/kotlin/TvPaneFocusOwner.kt" to """
                package io.putdotio.android.tv
                internal class TvPaneFocusOwner {
                    fun claim(requester: FocusRequester, from: FocusRequester) {}
                    fun release() {}
                }
            """.trimIndent(),
            "tv/src/main/kotlin/TvShell.kt" to "package io.putdotio.android.tv\ninternal val PANE_INSET = 16.dp\n",
            "tv/src/test/kotlin/TvShellTest.kt" to "fun releases() = owner.release()\n",
            "mobile/src/main/kotlin/TabletopFold.kt" to
                "package io.putdotio.android.playback\ninternal fun TabletopFold?.videoClearance(footer: Dp): Dp = footer\n",
        )

        assertEquals(
            listOf(
                "mobile/src/main/kotlin/TabletopFold.kt:2: videoClearance",
                "tv/src/main/kotlin/TvPaneFocusOwner.kt:3: claim",
                "tv/src/main/kotlin/TvShell.kt:2: PANE_INSET",
            ),
            findDeadCode(usage, sources, "io.putdotio."),
        )
    }

    @Test
    fun reportsEveryUnreferencedTopLevelDeclarationOfARemovedFileFacade() {
        val usage = """
            io.putdotio.android.tv.TvStatusScreenKt${'$'}TvStatusScreen${'$'}3${'$'}1
            io.putdotio.android.tv.TvStatusScreenKt
            io.putdotio.android.tv.ComposableSingletons${'$'}TvStatusScreenKt
        """.trimIndent().lines()
        val sources = mapOf(
            "tv/src/main/kotlin/io/putdotio/android/tv/TvStatusScreen.kt" to """
                package io.putdotio.android.tv

                @Composable
                internal fun TvStatusScreen(
                    title: String,
                ) {
                    val shown = title
                }

                internal fun tvStatusTitle(): String = "used"
            """.trimIndent(),
            "tv/src/main/kotlin/io/putdotio/android/tv/TvShell.kt" to "val title = tvStatusTitle()\n",
        )

        assertEquals(
            listOf("tv/src/main/kotlin/io/putdotio/android/tv/TvStatusScreen.kt:4: TvStatusScreen"),
            findDeadCode(usage, sources, "io.putdotio."),
        )
    }

    @Test
    fun keepsEqualityPropertiesOverridesNonMainSourcesAndOtherPackages() {
        val usage = """
            io.putdotio.android.viewer.ViewerPageAsk${'$'}Retry:
                public final int getFromPage()
            io.putdotio.android.viewer.Lines:
                public final int getHeight()
                public java.lang.String describe()
            io.putdotio.android.debug.DebugTools:
                public final void debugOnly()
            com.example.Library:
                public final void unreferencedLibraryMember()
        """.trimIndent().lines()
        val sources = mapOf(
            "mobile/src/main/kotlin/Viewer.kt" to """
                private sealed interface ViewerPageAsk {
                    data class Retry(val fromPage: Int) : ViewerPageAsk
                }
                @JvmInline
                value class Lines(
                    val height: Int,
                ) {
                    override fun describe(): String = ""
                }
            """.trimIndent(),
            "mobile/src/debug/kotlin/DebugTools.kt" to "class DebugTools { fun debugOnly() {} }\n",
            "mobile/src/main/kotlin/Library.kt" to "fun unreferencedLibraryMember() {}\n",
        )

        assertEquals(emptyList<String>(), findDeadCode(usage, sources, "io.putdotio."))
    }

    @Test
    fun countsManifestAndResourceReferences() {
        val usage = listOf("io.putdotio.android.ShareTarget")
        val sources = mapOf(
            "mobile/src/main/kotlin/ShareTarget.kt" to "class ShareTarget\n",
            "mobile/src/main/AndroidManifest.xml" to "<activity android:name=\".ShareTarget\" />\n",
        )

        assertEquals(emptyList<String>(), findDeadCode(usage, sources, "io.putdotio."))
    }
}
