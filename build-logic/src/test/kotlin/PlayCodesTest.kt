import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlayCodesTest {
    private val attempt = PlayAttempt("42-1", "a".repeat(40), "3.2.0")
    private val ledger = MemoryLedger()
    private val allocator = PlayAllocator(ledger, attempt)

    @Test
    fun replacementsAndHotfixesAdvancePastBothBundles() {
        val versions = listOf("3.2.0", "3.2.0", "3.2.0", "3.1.1")
        var highest = 4_000_000
        versions.forEachIndexed { index, version ->
            val next = PlayAllocator(ledger, attempt.copy(run = "${index + 1}-1", version = version))
            val codes = next.reserve()
            assertEquals(highest + 1, codes.mobile)
            assertEquals(highest + 2, codes.tv)
            next.claim(codes)
            next.confirm(codes)
            highest = codes.tv
        }
    }

    @Test
    fun partialUploadBlocksAllocationAndReplayUntilOwnerReconciles() {
        val codes = allocator.reserve()
        assertThrows(IllegalStateException::class.java) { allocator.confirm(codes) }
        assertThrows(IllegalStateException::class.java) { allocator.reserve() }
        allocator.claim(codes)
        assertThrows(IllegalStateException::class.java) { allocator.claim(codes) }
        assertThrows(IllegalStateException::class.java) { allocator.reserve() }
        ledger.value = "verified-through ${codes.tv}"
        val replacement = allocator.reserve()
        assertEquals(codes.tv + 1, replacement.mobile)
        assertThrows(IllegalStateException::class.java) { allocator.claim(codes) }
        allocator.claim(replacement)
        assertThrows(IllegalStateException::class.java) { allocator.confirm(codes) }
    }

    @Test
    fun rejectsWrongRunCommitVersionOrPair() {
        val codes = allocator.reserve()
        val stale = listOf(attempt.copy(run = "42-2"), attempt.copy(sha = "b".repeat(40)), attempt.copy(version = "3.2.1"))
        stale.forEach {
            assertThrows(IllegalStateException::class.java) { PlayAllocator(ledger, it).claim(codes) }
        }
        assertThrows(IllegalStateException::class.java) { allocator.claim(PlayCodes(codes.tv)) }
        allocator.claim(codes)
        stale.forEach {
            assertThrows(IllegalStateException::class.java) { PlayAllocator(ledger, it).confirm(codes) }
        }
    }

    @Test
    fun refusesMissingUnverifiedMalformedAndExhaustedFloors() {
        listOf("", "4000000", "verified-through 4000000\nreserved", "verified-through 99999999999").forEach {
            ledger.value = it
            assertThrows(IllegalStateException::class.java) { allocator.reserve() }
        }
        listOf(3_000_000, 2_099_999_999, 2_100_000_000).forEach {
            ledger.value = "verified-through $it"
            assertThrows(IllegalArgumentException::class.java) { allocator.reserve() }
        }
        ledger.value = "verified-through 2147483647"
        assertThrows(ArithmeticException::class.java) { allocator.reserve() }
        ledger.value = "verified-through 2099999998"
        assertEquals(2_100_000_000, allocator.reserve().tv)
    }

    @Test
    fun everyInterleavingOfTwoUploadersPreservesExclusiveOwnership() {
        fun explore(state: String, workers: List<Worker>, highest: Int) {
            workers.forEachIndexed { index, worker ->
                if (worker.step == Step.DONE) return@forEachIndexed
                val store = MemoryLedger().apply { value = state }
                val next = worker.advance(store)
                val after = if (next.step == Step.READ_CLAIM) {
                    val pair = requireNotNull(next.codes)
                    assertEquals(highest + 1, pair.mobile)
                    pair.tv
                } else {
                    highest
                }
                if (next.step == Step.READ_CONFIRM) {
                    assertEquals("uploading ${worker.owner.reservation(requireNotNull(next.codes))}", store.value)
                }
                explore(store.value, workers.toMutableList().apply { set(index, next) }, after)
            }
        }
        explore(ledger.value, listOf(Worker(attempt), Worker(attempt.copy(run = "43-1"))), 4_000_000)
    }

    private enum class Step { READ_FLOOR, RESERVE, READ_CLAIM, CLAIM, READ_CONFIRM, CONFIRM, DONE }

    private data class Worker(
        val owner: PlayAttempt,
        val step: Step = Step.READ_FLOOR,
        val snapshot: PlayLedger.Entry? = null,
        val codes: PlayCodes? = null,
    ) {
        fun advance(store: PlayLedger): Worker {
            val delayed = object : PlayLedger by store {
                override fun read() = requireNotNull(snapshot)
            }
            val writer = PlayAllocator(delayed, owner)
            return when (step) {
                Step.READ_FLOOR -> copy(step = Step.RESERVE, snapshot = store.read())
                Step.READ_CLAIM -> copy(step = Step.CLAIM, snapshot = store.read())
                Step.READ_CONFIRM -> copy(step = Step.CONFIRM, snapshot = store.read())
                Step.RESERVE -> {
                    val pair = try {
                        writer.reserve()
                    } catch (e: IllegalStateException) {
                        check(store.read() != snapshot || !requireNotNull(snapshot).value.startsWith("verified-through "))
                        return copy(step = Step.DONE)
                    }
                    copy(step = Step.READ_CLAIM, codes = pair)
                }
                Step.CLAIM -> copy(step = Step.READ_CONFIRM).also { writer.claim(requireNotNull(codes)) }
                Step.CONFIRM -> copy(step = Step.DONE).also { writer.confirm(requireNotNull(codes)) }
                Step.DONE -> error("Already stopped")
            }
        }
    }

    @Test
    fun contentsAdapterRequiresExistingStateAndMatchingBlobAndStopsOnLostAcknowledgement() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val revision = "b".repeat(40)
        val status = AtomicInteger(404)
        val writes = AtomicInteger()
        server.createContext("/play-codes") { exchange ->
            val response = if (exchange.requestMethod == "GET") {
                check(exchange.requestURI.query == "ref=play-state")
                val content = Base64.getEncoder().encodeToString("${ledger.value}\n".encodeToByteArray())
                """{"sha":"$revision","content":"$content"}"""
            } else {
                check(exchange.requestMethod == "PUT")
                val body = Json.parseToJsonElement(exchange.requestBody.reader().readText()).jsonObject
                check(body.getValue("sha").jsonPrimitive.content == revision)
                check(body.getValue("branch").jsonPrimitive.content == "play-state")
                writes.incrementAndGet()
                if (status.get() != 409) {
                    ledger.value = Base64.getDecoder().decode(body.getValue("content").jsonPrimitive.content)
                        .decodeToString().trimEnd()
                }
                "{}"
            }
            val code = if (exchange.requestMethod == "GET" && status.get() != 404) 200 else status.get()
            exchange.sendResponseHeaders(code, response.length.toLong())
            exchange.responseBody.use { it.write(response.encodeToByteArray()) }
        }
        server.start()
        try {
            val remote = GitHubPlayLedger("fixture", "http://127.0.0.1:${server.address.port}/play-codes")
            val writer = PlayAllocator(remote, attempt)
            assertThrows(IllegalStateException::class.java) { writer.reserve() }
            assertEquals(0, writes.get())
            status.set(409)
            assertThrows(IllegalStateException::class.java) { writer.reserve() }
            status.set(503)
            assertThrows(IllegalStateException::class.java) { writer.reserve() }
            assertThrows(IllegalStateException::class.java) { writer.reserve() }
            assertEquals(2, writes.get())
            status.set(200)
            ledger.value = "verified-through 4000002"
            val codes = writer.reserve()
            writer.claim(codes)
            writer.confirm(codes)
            assertEquals("verified-through 4000004", remote.read().value)
        } finally {
            server.stop(0)
        }
    }

    private class MemoryLedger : PlayLedger {
        var value = "verified-through 4000000"

        override fun read() = PlayLedger.Entry(value, value)

        override fun replace(previous: PlayLedger.Entry, value: String) {
            check(previous.revision == this.value) { "conflict" }
            this.value = value
        }
    }
}
