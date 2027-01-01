import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayCITest {
    @Test fun onlyAPassedFullCheckOnTheCommitMakesItEligible() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val sha = "a".repeat(40)
        val success = """{"name":"deliver / Validate ref / checks / Full checks","head_sha":"$sha","conclusion":"success","app":{"slug":"github-actions"}}"""
        val result = AtomicReference(success)
        server.createContext("/") { request ->
            val body = when (request.requestURI.path) {
                "/branches/main" -> """{"commit":{"sha":"$sha"}}"""
                "/commits/$sha/check-runs" -> {
                    val query = request.requestURI.query
                    check(query.startsWith("filter=all&per_page=100&page="))
                    val skipped = success.replace("\"success\"", "\"skipped\"")
                    """{"check_runs":[${when (query.substringAfterLast("=")) { "1" -> skipped; "2" -> result.get(); else -> "" }}]}"""
                }
                else -> error("Unexpected path")
            }
            request.sendResponseHeaders(if (result.get() == "error") 503 else 200, body.length.toLong())
            request.responseBody.use { it.write(body.encodeToByteArray()) }
        }
        server.start()
        try {
            val ci = PlayCI("fixture", "http://127.0.0.1:${server.address.port}")
            assertTrue(ci.green(sha))
            assertTrue(ci.isHead(sha))
            assertFalse(ci.isHead("b".repeat(40)))
            result.set(success.replace("deliver / Validate ref / checks / ", ""))
            assertTrue(ci.green(sha))
            for ((from, to) in listOf(
                "\"success\"" to "\"failure\"", "\"success\"" to "null", "/ Full checks" to "/ Mobile",
                "/ Full checks" to "/ Not Full checks", "github-actions" to "other-app", sha to "old",
            )) {
                result.set(success.replace(from, to))
                assertFalse(ci.green(sha))
            }
            result.set("")
            assertFalse(ci.green(sha))
            result.set("error")
            assertThrows(IllegalStateException::class.java) { ci.green(sha) }
        } finally {
            server.stop(0)
        }
    }
}
