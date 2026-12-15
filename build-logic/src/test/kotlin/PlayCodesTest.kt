import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlayCodesTest {
    private val attempt = PlayAttempt("42-1", "a".repeat(40), "3.2.0")
    private val start = Distribution(4000000, "b".repeat(40))

    @Test fun replacementsAndHotfixesAdvancePastBothBundles() {
        var state = start
        listOf("3.2.0", "3.2.0", "3.2.0", "3.1.1").forEachIndexed { index, version ->
            val owner = attempt.copy(run = "${index + 1}-1", version = version)
            val reserved = state.reserve(Channel.CHARCOAL, owner)
            val codes = checkNotNull(reserved.pending).codes
            assertEquals(state.highest + 1, codes.mobile)
            assertEquals(state.highest + 2, codes.tv)
            val receipt = Candidate(owner.sha, version, codes, "c".repeat(64), "d".repeat(64), "e".repeat(64))
            state = reserved.claim(owner, receipt, "edit")
                .advance(owner, Progress.READY).advance(owner, Progress.MOBILE).advance(owner, Progress.TV).distributed(receipt)
            assertEquals(state, Distribution.decode(state.encode()))
        }
    }

    @Test fun rejectsWrongRunCommitVersionOrPair() {
        val reserved = start.reserve(Channel.CHARCOAL, attempt)
        val pair = Candidate(attempt.sha, attempt.version, PlayCodes(4000001), "c".repeat(64), "d".repeat(64), "e".repeat(64))
        val stale = listOf(attempt.copy(run = "42-2"), attempt.copy(sha = "b".repeat(40)), attempt.copy(version = "3.2.1"))
        stale.forEach { assertThrows(IllegalStateException::class.java) { reserved.claim(it, pair, "edit") } }
        assertThrows(IllegalArgumentException::class.java) { reserved.claim(attempt, pair.copy(codes = PlayCodes(4000003)), "edit") }
        val uploading = reserved.claim(attempt, pair, "edit")
        assertThrows(IllegalStateException::class.java) { uploading.claim(attempt, pair, "edit") }
    }

    @Test fun refusesCollidingAndExhaustedFloors() {
        listOf(3_000_000, 2_099_999_999, 2_100_000_000, Int.MAX_VALUE).forEach {
            assertThrows(IllegalArgumentException::class.java) { start.copy(highest = it).reserve(Channel.CHARCOAL, attempt) }
        }
        assertEquals(2_100_000_000, start.copy(highest = 2099999998).reserve(Channel.CHARCOAL, attempt).highest)
    }

    @Test fun contentsAdapterRequiresExistingStateAndMatchingBlobAndStopsOnLostAcknowledgement() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val revision = "b".repeat(40)
        val status = AtomicInteger(404)
        val writes = AtomicInteger()
        val value = AtomicReference(start.encode())
        server.createContext("/play-codes") { exchange ->
            val response = if (exchange.requestMethod == "GET") {
                check(exchange.requestURI.query == "ref=play-state")
                val content = Base64.getEncoder().encodeToString("${value.get()}\n".encodeToByteArray())
                """{"sha":"$revision","content":"$content"}"""
            } else {
                check(exchange.requestMethod == "PUT")
                val body = Json.parseToJsonElement(exchange.requestBody.reader().readText()).jsonObject
                check(body.getValue("sha").jsonPrimitive.content == revision)
                check(body.getValue("branch").jsonPrimitive.content == "play-state")
                writes.incrementAndGet()
                if (status.get() != 409) {
                    value.set(Base64.getDecoder().decode(body.getValue("content").jsonPrimitive.content).decodeToString().trimEnd())
                }
                "{}"
            }
            val code = if (exchange.requestMethod == "GET" && status.get() != 404) 200 else status.get()
            exchange.sendResponseHeaders(code, response.length.toLong())
            exchange.responseBody.use { it.write(response.encodeToByteArray()) }
        }
        server.start()
        try {
            val store = DistributionStore(GitHubPlayLedger("fixture", "http://127.0.0.1:${server.address.port}/play-codes"))
            fun reserve() = store.change { it.reserve(Channel.CHARCOAL, attempt) }
            assertThrows(IllegalStateException::class.java) { reserve() }
            assertEquals(0, writes.get())
            status.set(409)
            assertThrows(IllegalStateException::class.java) { reserve() }
            status.set(503)
            assertThrows(IllegalStateException::class.java) { reserve() }
            assertThrows(IllegalStateException::class.java) { reserve() }
            assertEquals(2, writes.get())
            status.set(200)
            value.set(start.copy(highest = 4000002).encode())
            reserve()
            assertEquals(4000004, store.current().highest)
        } finally {
            server.stop(0)
        }
    }
}
