import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayCITest {
    @Test fun latestPushOnTheCurrentMainCommitIsTheOnlyEligibleVerdict() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val sha = "a".repeat(40)
        val success = """{"head_sha":"$sha","event":"push","head_branch":"main","status":"completed","conclusion":"success"}"""
        val result = AtomicReference(success)
        val head = AtomicReference(sha)
        server.createContext("/") { request ->
            val body = when (request.requestURI.path) {
                "/branches/main" -> """{"commit":{"sha":"${head.get()}"}}"""
                "/actions/workflows/ci.yml/runs" -> {
                    check(request.requestURI.query == "event=push&branch=main&head_sha=$sha&per_page=1")
                    """{"workflow_runs":[${result.get()}]}"""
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
            for ((from, to) in listOf("success" to "failure", "completed" to "queued", "main" to "branch", "push" to "pull_request", sha to "old")) {
                result.set(success.replace(from, to))
                assertFalse(ci.green(sha))
            }
            result.set("")
            assertFalse(ci.green(sha))
            result.set(success)
            head.set("b".repeat(40))
            assertFalse(ci.green(sha))
            result.set("error")
            assertThrows(IllegalStateException::class.java) { ci.green(sha) }
        } finally {
            server.stop(0)
        }
    }
}
