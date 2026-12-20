import org.gradle.api.GradleException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLinksTest {
    private val agents = """
        # Agent Guide

        ## Build, Verify & Proof

        ## Hazards

        ## Hazards

        ### `verify_lane` [docs](docs/guide.md)

        ```
        # Not a heading
        ```
    """.trimIndent()

    private val guide = "# Guide\n\nSee [Agents](../AGENTS.md#hazards-1) and [assets](../design/).\n"

    private val paths = setOf("AGENTS.md", "docs/guide.md", "design/tokens.json", "NOTICE")

    @Test
    fun validFileDirectoryAndHeadingLinksPass() {
        val readme = """
            [Guide](docs/guide.md) [root](/NOTICE) ![logo](./design/tokens.json "Tokens")
            [Proof](AGENTS.md#build-verify--proof) [Lane](AGENTS.md#verify_lane-docs)
            [Proof](https://github.com/putdotio/putio-android/blob/main/AGENTS.md#build-verify--proof)
            [Hazards](#local) [site](https://put.io) [mail](mailto:help@put.io)
            [issues](https://github.com/putdotio/putio-android/issues)

            <a id="local"></a>
        """.trimIndent()

        MarkdownLinks.checkLinks(documents("README.md" to readme), paths + "README.md")
    }

    @Test
    fun aBrokenFileLinkFails() {
        val readme = "# Readme\n\nSee [the guide](docs/gide.md).\n"

        assertRejected(readme, "README.md:3: docs/gide.md points to missing docs/gide.md")
    }

    @Test
    fun aBrokenHeadingAnchorFails() {
        assertRejected(
            "[Proof](AGENTS.md#build-verify-proof)\n",
            "README.md:1: AGENTS.md#build-verify-proof points to missing heading #build-verify-proof in AGENTS.md",
        )
    }

    @Test
    fun theAbsoluteRepositoryFormIsChecked() {
        val readme = "[Proof](https://github.com/putdotio/putio-android/blob/main/AGENTS.md#proof)\n"

        assertRejected(
            readme,
            "README.md:1: https://github.com/putdotio/putio-android/blob/main/AGENTS.md#proof " +
                "points to missing heading #proof in AGENTS.md",
        )
    }

    @Test
    fun aSameFileAnchorMustExist() {
        assertRejected(
            "# Readme\n\n[Top](#readme) [Gone](#gone)\n",
            "README.md:3: #gone points to missing heading #gone in README.md",
        )
    }

    @Test
    fun linksAboveTheRepositoryFail() {
        assertRejected("[Up](../outside.md)\n", "README.md:1: ../outside.md leaves the repository")
    }

    @Test
    fun aLinkWrappedAcrossLinesReportsItsFirstLine() {
        assertRejected(
            "Read the\n[wrapped\nlink](missing.md).\n",
            "README.md:2: missing.md points to missing missing.md",
        )
    }

    @Test
    fun linksInCodeAreIgnored() {
        val readme = """
            `[inline](missing.md)` and ``[double](missing.md)``

            ```kotlin
            val link = "[fenced](missing.md)"
            ```

            ~~~~
            [tilde](missing.md)
            ```
            [still fenced](missing.md)
            ~~~~
        """.trimIndent()

        MarkdownLinks.checkLinks(documents("README.md" to readme), paths + "README.md")
    }

    @Test
    fun emphasisInAHeadingLeavesItsAnchorLikeGitHub() {
        val readme = """
            # Readme

            ## _Optional_ setup

            ## __init__ and `snake_case` and my_var

            ## _private

            ## \_escaped\_

            [Setup](#optional-setup) [Init](#init-and-snake_case-and-my_var) [Private](#_private) [Escaped](#_escaped_)
        """.trimIndent()

        MarkdownLinks.checkLinks(documents("README.md" to readme), paths + "README.md")
    }

    @Test
    fun aHeadingInsideAFenceIsNotAnAnchor() {
        assertRejected(
            "[Fenced](AGENTS.md#not-a-heading)\n",
            "README.md:1: AGENTS.md#not-a-heading points to missing heading #not-a-heading in AGENTS.md",
        )
    }

    private fun documents(vararg extra: Pair<String, String>): Map<String, String> =
        mapOf("AGENTS.md" to agents, "docs/guide.md" to guide) + extra

    private fun assertRejected(readme: String, problem: String) {
        assertEquals(listOf(problem), MarkdownLinks.linkProblems(documents("README.md" to readme), paths + "README.md"))
        val error = assertThrows(GradleException::class.java) {
            MarkdownLinks.checkLinks(documents("README.md" to readme), paths + "README.md")
        }
        assertTrue(error.message, error.message!!.contains("- $problem\n"))
    }
}
