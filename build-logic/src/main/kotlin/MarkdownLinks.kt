import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import org.gradle.api.GradleException

object MarkdownLinks {
    fun checkLinks(documents: Map<String, String>, repositoryPaths: Set<String>) {
        val problems = linkProblems(documents, repositoryPaths)
        if (problems.isNotEmpty()) {
            throw GradleException(
                problems.joinToString("\n", prefix = "$PROBLEMS_HEADER\n", postfix = "\n") { "- $it" },
            )
        }
    }

    internal fun linkProblems(documents: Map<String, String>, repositoryPaths: Set<String>): List<String> {
        val directories = repositoryPaths.flatMap { path ->
            path.indices.filter { path[it] == '/' }.map { path.substring(0, it) }
        }.toSet()
        val anchorsByDocument = mutableMapOf<String, Set<String>>()
        return documents.toSortedMap().flatMap { (source, text) ->
            links(text).mapNotNull { link ->
                val target = resolve(source, link.target) ?: return@mapNotNull null
                val where = "$source:${link.line}: ${link.target}"
                val path = target.path
                when {
                    path == null -> "$where leaves the repository"
                    path.isNotEmpty() && path !in repositoryPaths && path !in directories ->
                        "$where points to missing $path"
                    target.fragment.isEmpty() || !path.endsWith(".md") -> null
                    target.fragment in anchorsByDocument.getOrPut(path) { anchors(documents[path].orEmpty()) } -> null
                    else -> "$where points to missing heading #${target.fragment} in $path"
                }
            }
        }
    }

    private fun gitHubSlug(heading: String): String =
        heading.replace(HEADING_LINK, "\$1")
            .replace(HTML_TAG, "")
            .let(::withoutUnderscoreEmphasis)
            .trim()
            .lowercase()
            .replace(SLUG_DROPPED, "")
            .replace(' ', '-')

    private fun withoutUnderscoreEmphasis(heading: String): String {
        var end = 0
        return buildString {
            INLINE_CODE.findAll(heading).forEach { code ->
                append(heading.substring(end, code.range.first).replace(UNDERSCORE_EMPHASIS, "$2"))
                append(code.value)
                end = code.range.last + 1
            }
            append(heading.substring(end).replace(UNDERSCORE_EMPHASIS, "$2"))
        }
    }

    private fun links(text: String): List<Link> {
        val prose = INLINE_CODE.replace(proseLines(text).joinToString("\n")) { it.value.replace(NOT_NEWLINE, " ") }
        return LINK.findAll(prose).map { match ->
            val line = 1 + prose.substring(0, match.range.first).count { it == '\n' }
            Link(line, match.groupValues[1].removeSurrounding("<", ">"))
        }.toList()
    }

    private fun proseLines(text: String): List<String> {
        var fence: String? = null
        return text.lines().map { line ->
            val trimmed = line.trimStart()
            val marker = FENCE.find(trimmed)?.value
            val open = fence
            when {
                open != null -> {
                    val closes = marker != null && marker[0] == open[0] && marker.length >= open.length &&
                        trimmed.substring(marker.length).isBlank()
                    if (closes) fence = null
                    ""
                }
                marker != null -> {
                    fence = marker
                    ""
                }
                else -> line
            }
        }
    }

    private fun anchors(text: String): Set<String> {
        val counts = mutableMapOf<String, Int>()
        return proseLines(text).flatMap { line ->
            val heading = HEADING.matchEntire(line)?.let { match ->
                val slug = gitHubSlug(match.groupValues[1])
                val seen = counts.getOrDefault(slug, 0)
                counts[slug] = seen + 1
                if (seen == 0) slug else "$slug-$seen"
            }
            listOfNotNull(heading) + HTML_ANCHOR.findAll(line).map { it.groupValues[1] }
        }.toSet()
    }

    private fun resolve(source: String, target: String): Target? {
        val repositoryUrl = REPOSITORY_URL.matchEntire(target)
        if (repositoryUrl == null && URL_SCHEME.containsMatchIn(target)) return null
        val rawPath = repositoryUrl?.groupValues?.get(1) ?: target.substringBefore('#').substringBefore('?')
        val fragment = decoded(repositoryUrl?.groupValues?.get(2) ?: target.substringAfter('#', ""))
        val path = decoded(rawPath)
        val repositoryRelative = when {
            repositoryUrl != null -> path
            path.isEmpty() -> source
            path.startsWith("/") -> path
            else -> "${source.substringBeforeLast('/', "")}/$path"
        }
        return Target(normalized(repositoryRelative), fragment)
    }

    private fun normalized(path: String): String? {
        val parts = ArrayDeque<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull() ?: return null
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun decoded(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8) }.getOrDefault(value)

    private data class Link(val line: Int, val target: String)

    private data class Target(val path: String?, val fragment: String)

    private const val PROBLEMS_HEADER = "Markdown links point to missing files or headings:"
    private val FENCE = Regex("""^(`{3,}|~{3,})""")
    private val INLINE_CODE = Regex("""(`+).+?\1""", RegexOption.DOT_MATCHES_ALL)
    private val NOT_NEWLINE = Regex("""[^\n]""")
    private val LINK = Regex("""!?\[[^\]]*]\(\s*(<[^>]*>|[^)\s]+)(?:\s+"[^"]*")?\s*\)""")
    private val HEADING = Regex("""^ {0,3}#{1,6}\s+(.*?)(?:\s+#+)?\s*$""")
    private val HEADING_LINK = Regex("""!?\[([^\]]*)]\([^)]*\)""")
    private val HTML_TAG = Regex("""<[^>]+>""")
    private val HTML_ANCHOR = Regex("""<a\s+(?:id|name)="([^"]+)"""")
    private val UNDERSCORE_EMPHASIS = Regex("""(?<![\p{L}\p{N}_\\])(_{1,2})(?=\S)(.+?)(?<=[^\s\\])\1(?![\p{L}\p{N}_])""")
    private val SLUG_DROPPED = Regex("""[^\p{L}\p{M}\p{N}\p{Pc} -]""")
    private val URL_SCHEME = Regex("""^[A-Za-z][A-Za-z0-9+.-]*:""")
    private val REPOSITORY_URL =
        Regex("""https://github\.com/putdotio/putio-android/(?:blob|tree)/main/([^#?]*)(?:\?[^#]*)?(?:#(.*))?""")
}
