import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.androidpublisher.AndroidPublisher
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPromotionTest {
    private val candidate = Candidate("f".repeat(40), "3.0.0", PlayCodes(4000001), "a".repeat(64), "b".repeat(64), "c".repeat(64))
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val api = AndroidPublisher.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance(), null)
        .setRootUrl("http://127.0.0.1:${server.address.port}/").setApplicationName("fixture").build()
    private val promotion = PlayPromotion(api)
    private val calls = CopyOnWriteArrayList<String>()
    private val updates = CopyOnWriteArrayList<String>()
    @Volatile private var production = """{"track":"production","releases":[]}"""
    @Volatile private var codes = """"4000002","4000001""""
    @Volatile private var hashes = """{"versionCode":4000001,"sha256":"${candidate.mobileHash}"},
        {"versionCode":4000002,"sha256":"${candidate.tvHash}"}"""
    @Volatile private var invalidated = false
    @Volatile private var committed = false

    init {
        server.createContext("/androidpublisher/v3/applications/io.put.putio/edits") { exchange ->
            val path = exchange.requestURI.path.substringAfter("/edits")
            val call = "${exchange.requestMethod} $path"
            calls.add(call)
            var status = 200
            val body = when (call) {
                "POST " -> """{"id":"edit1"}"""
                "GET /edit1/tracks/production" -> production
                "GET /edit1/tracks/internal" -> """{"track":"internal","releases":[{"status":"completed","versionCodes":[$codes]}]}"""
                "GET /edit1/bundles" -> """{"bundles":[$hashes]}"""
                "PUT /edit1/tracks/production" -> {
                    val input = if (exchange.requestHeaders.getFirst("Content-Encoding") == "gzip") {
                        java.util.zip.GZIPInputStream(exchange.requestBody)
                    } else exchange.requestBody
                    input.reader().readText().also { updates.add(it) }
                }
                "POST /edit1:commit" -> if (invalidated) {
                    status = 409
                    """{"error":{"code":409,"message":"track replaced"}}"""
                } else {
                    committed = true
                    """{"id":"edit1"}"""
                }
                else -> {
                    status = 400
                    "{}"
                }
            }
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, body.length.toLong())
            exchange.responseBody.use { it.write(body.encodeToByteArray()) }
        }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun updated() = Json.parseToJsonElement(updates.last()).jsonObject.getValue("releases").jsonArray.single().jsonObject

    @Test fun exactPairUsesOneEdit() {
        promotion.apply(candidate, 10) {}
        assertTrue(committed)
        assertEquals(listOf("4000002", "4000001"), updated().getValue("versionCodes").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("0.1", updated().getValue("userFraction").toString())
        assertEquals(1, calls.count { it == "POST " })
    }

    @Test fun rejectDifferentMissingExtraOrDuplicateCodes() {
        for (wrong in listOf(emptyList(), listOf(4000001), listOf(1, 4000002), listOf(4000001, 4000001), listOf(4000001, 4000002, 4000003))) {
            codes = wrong.joinToString(",") { "\"$it\"" }
            assertThrows(IllegalStateException::class.java) { promotion.apply(candidate, 100) {} }
        }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }

    @Test fun rejectMissingMixedAndUnknownHashes() {
        val valid = hashes
        for (wrong in listOf("", valid.replace(candidate.tvHash, candidate.mobileHash), valid.replace(candidate.mobileHash, "unknown"))) {
            hashes = wrong
            assertThrows(RuntimeException::class.java) { promotion.apply(candidate, 100) {} }
        }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }

    @Test fun rejectStarfieldAndStaleTags() {
        val receipt = candidate.receipt
        assertEquals(candidate, Candidate.parse(receipt))
        assertThrows(IllegalArgumentException::class.java) { Candidate.parse(receipt.replace("charcoal", "starfield")) }
        assertThrows(IllegalArgumentException::class.java) { Candidate.parse(receipt.replace("4000002", "4000003")) }
        val expected = listOf(candidate.tag, candidate.sha, candidate.version, candidate.certificate, "verified-through 4000002")
        expected.indices.forEach { i ->
            val values = expected.toMutableList().apply { set(i, "stale") }
            assertThrows(IllegalStateException::class.java) {
                candidate.verifyTag(values[0], values[1], values[2], values[3], values[4])
            }
        }
    }

    @Test fun trackReplacementInvalidatesTheEditWithoutRetry() {
        assertThrows(GoogleJsonResponseException::class.java) {
            promotion.apply(candidate, 100) { if (updates.isNotEmpty()) invalidated = true }
        }
        assertEquals(1, updates.size)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
        assertFalse(committed)
    }

    @Test fun changedReservationPreventsCommit() {
        assertThrows(IllegalStateException::class.java) {
            promotion.apply(candidate, 100) { check(updates.isEmpty()) }
        }
        assertEquals(1, updates.size)
        assertFalse(committed)
    }

    @Test fun aCandidateCannotReplaceAStagedRollout() {
        production = """{"track":"production","releases":[{"versionCodes":["12","13"],"status":"halted","userFraction":0.1}]}"""
        assertThrows(IllegalStateException::class.java) { promotion.apply(candidate, 100) {} }
        assertThrows(IllegalArgumentException::class.java) { promotion.apply(null, 5) {} }
        assertThrows(IllegalArgumentException::class.java) { promotion.apply(candidate, null) {} }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }

    @Test fun haltResumeAndCompleteTouchProductionOnly() {
        production = """{"track":"production","releases":[{"versionCodes":["12","13"],"status":"inProgress","userFraction":0.1}]}"""
        promotion.apply(null, null) {}
        assertEquals("halted", updated().getValue("status").jsonPrimitive.content)
        production = updates.last()
        promotion.apply(null, 20) {}
        assertEquals("inProgress", updated().getValue("status").jsonPrimitive.content)
        production = updates.last()
        promotion.apply(null, 100) {}
        assertEquals("completed", updated().getValue("status").jsonPrimitive.content)
        assertFalse("userFraction" in updated())
        production = updates.last()
        assertThrows(NoSuchElementException::class.java) { promotion.apply(null, 40) {} }
        assertFalse(calls.any { "internal" in it || "bundles" in it })
    }

    @Test fun completingARolloutReplacesThePreviousCompletedRelease() {
        production = """{"track":"production","releases":[
            {"versionCodes":["10","11"],"status":"completed"},
            {"versionCodes":["12","13"],"status":"inProgress","userFraction":0.2}
        ]}"""
        promotion.apply(null, 100) {}
        assertEquals(listOf("12", "13"), updated().getValue("versionCodes").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("completed", updated().getValue("status").jsonPrimitive.content)
        assertFalse("userFraction" in updated())
    }
}
