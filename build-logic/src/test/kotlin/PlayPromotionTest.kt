import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.HttpExecuteInterceptor
import com.google.api.client.util.ExponentialBackOff
import com.sun.net.httpserver.HttpServer
import java.io.File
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
    private val uploadTimeouts = mutableListOf<Int>()
    private val api = publisherBuilder({ ExponentialBackOff.Builder().setInitialIntervalMillis(1).setMaxElapsedTimeMillis(50).build() }) { request ->
        request.interceptor = HttpExecuteInterceptor {
            if (it.url.rawPath.startsWith("/upload/")) uploadTimeouts.add(it.readTimeout)
        }
    }.setRootUrl("http://127.0.0.1:${server.address.port}/").build()
    private val promotion = PlayPromotion(api)
    private val calls = CopyOnWriteArrayList<String>()
    private val updates = CopyOnWriteArrayList<String>()
    @Volatile private var production = """{"track":"production","releases":[]}"""
    @Volatile private var codes = """"4000002","4000001""""
    @Volatile private var hashes = """{"versionCode":4000001,"sha256":"${candidate.mobileHash}"},
        {"versionCode":4000002,"sha256":"${candidate.tvHash}"}"""
    @Volatile private var invalidated = false
    @Volatile private var committed = false
    @Volatile private var uploadCount = 0
    @Volatile private var failUpload = 0
    @Volatile private var loseCommit = false
    @Volatile private var failReads = 0
    @Volatile private var failUpdates = 0
    private val owner = PlayAttempt("1-1", candidate.sha, candidate.version)
    private var state = Distribution(4000000, "e".repeat(40))
    private val store = DistributionStore(object : PlayLedger {
        override fun read() = PlayLedger.Entry(state.encode(), state.encode())
        override fun replace(previous: PlayLedger.Entry, value: String) {
            check(previous == read())
            state = Distribution.decode(value)
        }
    })
    private val tags = mutableListOf<Candidate>()
    private var loseTag = false
    private var failDelete = false
    private val delivery = PlayDelivery(api, store) {
        if (it !in tags) tags.add(it)
        check(!loseTag) { "Missing tag acknowledgement" }
    }

    init {
        server.createContext("/upload/androidpublisher/v3/applications/io.put.putio/edits/edit1/bundles") { exchange ->
            exchange.requestBody.readBytes()
            val number = ++uploadCount
            val hash = if (number == 1) candidate.mobileHash else candidate.tvHash
            val failed = number == failUpload
            val body = if (failed) """{"error":{"code":400}}""" else """{"versionCode":${4000000 + number},"sha256":"$hash"}"""
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (failed) 400 else 200, body.length.toLong())
            exchange.responseBody.use { it.write(body.encodeToByteArray()) }
        }
        server.createContext("/androidpublisher/v3/applications/io.put.putio/edits") { exchange ->
            val path = exchange.requestURI.path.substringAfter("/edits")
            val call = "${exchange.requestMethod} $path"
            calls.add(call)
            var status = 200
            val body = when (call) {
                "POST " -> """{"id":"edit1"}"""
                "DELETE /edit1" -> if (failDelete) {
                    status = 503
                    """{"error":{"code":503}}"""
                } else "{}"
                "PUT /edit1/tracks/internal" -> if (failUpdates-- > 0) {
                    status = 503
                    """{"error":{"code":503}}"""
                } else """{"track":"internal"}"""
                "GET /edit1/tracks/production" -> production
                "GET /edit1/tracks/internal" -> """{"track":"internal","releases":[{"status":"completed","versionCodes":[$codes]}]}"""
                "GET /edit1/bundles" -> if (committed && failReads-- > 0) {
                    status = 503
                    """{"error":{"code":503}}"""
                } else """{"bundles":[$hashes]}"""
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
                    if (uploadCount == 2 && updates.isNotEmpty()) production = updates.single()
                    if (loseCommit) {
                        status = 503
                        """{"error":{"code":503,"message":"lost response"}}"""
                    } else """{"id":"edit1"}"""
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

    private fun distribute(pair: Candidate = candidate) {
        store.change {
            if (pair.channel == Channel.STARFIELD) Nightly.reserve(it, owner, it.baseline)
            else it.reserve(pair.channel, owner)
        }
        val file = File.createTempFile("offline", ".aab")
        try {
            file.writeText("offline")
            delivery.upload(owner, pair, file, file, "Notes")
        } finally {
            file.delete()
        }
    }

    @Test fun acknowledgedDeliveryAdvancesOnlyAfterFreshTrackRead() {
        distribute()
        assertEquals(listOf(120_000, 120_000), uploadTimeouts)
        assertEquals(candidate, state.candidate)
        assertEquals(candidate.sha, state.baseline)
        assertEquals(listOf(candidate), tags)
        assertTrue(calls.indexOf("GET /edit1/tracks/internal") > calls.indexOf("POST /edit1:commit"))
        assertFalse(state.nightlyAllowed)
    }

    @Test fun aFailedReadbackCleanupStillRecordsTheVerifiedDelivery() {
        failDelete = true
        distribute(candidate.copy(channel = Channel.STARFIELD))
        assertEquals("DELETE /edit1", calls.last())
        assertTrue(state.nightlyAllowed)
        assertEquals(candidate.sha, state.baseline)
    }

    @Test fun anUnverifiedTrackStaysUnresolved() {
        codes = """"4000001""""
        assertThrows(IllegalStateException::class.java) { distribute(candidate.copy(channel = Channel.STARFIELD)) }
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
        assertFalse(state.idle)
    }

    @Test fun brieflyFailingReadsStillConfirmTheDelivery() {
        failReads = 2
        distribute()
        assertEquals(candidate, state.candidate)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
    }

    @Test fun persistentReadFailuresStopWithoutRepeatingTheCommit() {
        failReads = Int.MAX_VALUE
        assertThrows(GoogleJsonResponseException::class.java) { distribute() }
        assertFalse(state.idle)
        assertThrows(IllegalStateException::class.java) { distribute() }
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
        failReads = 0
        delivery.confirm(candidate)
        assertEquals(candidate, state.candidate)
        assertEquals(2, uploadCount)
    }

    @Test fun aCommitThatPlayRejectsIsNotRecordedAndDoesNotBlock() {
        invalidated = true
        assertThrows(GoogleJsonResponseException::class.java) { distribute(candidate.copy(channel = Channel.PRODUCTION)) }
        assertEquals(null, state.production)
        assertTrue(state.nightlyAllowed)
        assertEquals(candidate.codes.tv, state.highest)
    }

    @Test fun aPromotionRecordsProductionAndFreesTheNextDelivery() {
        distribute()
        val promoted = state.acquire("9-1").promoted("9-1")
        assertEquals(candidate.copy(channel = Channel.PRODUCTION), promoted.production)
        assertTrue(promoted.nightlyAllowed)
        assertThrows(IllegalStateException::class.java) { state.promoted("9-1") }
    }

    @Test fun nightliesNeverWriteTags() {
        distribute(candidate.copy(channel = Channel.STARFIELD))
        assertTrue(tags.isEmpty())
        assertTrue(state.nightlyAllowed)
        assertEquals(candidate.sha, state.baseline)
    }

    @Test fun productionDoesNotReadOrReplaceInternalEvenAfterLostCommitResponse() {
        val pair = candidate.copy(channel = Channel.PRODUCTION)
        val previous = state.baseline
        loseCommit = true
        distribute(pair)
        assertEquals(pair, state.production)
        assertEquals(previous, state.baseline)
        assertTrue(state.nightlyAllowed)
        assertTrue(tags.isEmpty())
        assertTrue(calls.none { "internal" in it })
        assertEquals(1, updates.size)
        val release = Json.parseToJsonElement(production).jsonObject.getValue("releases").jsonArray.single().jsonObject
        assertEquals("completed", release.getValue("status").jsonPrimitive.content)
        assertFalse(release.containsKey("userFraction"))
        assertEquals(2, uploadCount)
    }

    @Test fun productionRefusesAnExistingRolloutBeforeSendingBundles() {
        production = """{"track":"production","releases":[{"status":"halted"}]}"""
        assertThrows(IllegalStateException::class.java) { distribute(candidate.copy(channel = Channel.PRODUCTION)) }
        assertEquals(0, uploadCount)
        assertTrue(updates.isEmpty())
        assertTrue(state.nightlyAllowed)
        assertEquals(candidate.codes.tv, state.highest)
    }

    @Test fun internalReceiptCannotConfirmProduction() {
        val pair = candidate.copy(channel = Channel.PRODUCTION)
        failReads = Int.MAX_VALUE
        assertThrows(GoogleJsonResponseException::class.java) { distribute(pair) }
        failReads = 0
        production = """{"track":"internal","releases":[{"status":"completed","versionCodes":[$codes]}]}"""
        assertThrows(IllegalStateException::class.java) { delivery.confirm(pair) }
        assertEquals(null, state.production)
        assertFalse(state.idle)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
    }

    @Test fun testerNotificationsLinkTheConfirmedPairAndExcludeSigningDetails() {
        val notes = "Playback\nreceipt=not-an-output"
        for (channel in listOf(Channel.STARFIELD, Channel.CHARCOAL)) {
            val pair = candidate.copy(channel = channel)
            val payload = pair.notification(notes = notes)
            assertEquals(setOf("event", "version", "sha", "build", "notes"), payload.keys)
            assertEquals(if (channel == Channel.STARFIELD) "nightly-ready" else "candidate-ready",
                payload.getValue("event").jsonPrimitive.content)
            assertEquals("4000001 / 4000002", payload.getValue("build").jsonPrimitive.content)
            assertEquals(candidate.sha, payload.getValue("sha").jsonPrimitive.content)
            assertFalse(payload.toString().contains('\n'))
        }
        val live = candidate.notification(live = true, notes = notes)
        assertEquals("release-live", live.getValue("event").jsonPrimitive.content)
        assertFalse(live.containsKey("notes"))
        assertThrows(IllegalArgumentException::class.java) {
            candidate.copy(channel = Channel.STARFIELD).notification(live = true)
        }
    }

    @Test fun interruptionsAfterTagCreationOnlyRepeatTrackVerification() {
        loseTag = true
        val before = state.baseline
        assertThrows(IllegalStateException::class.java) { distribute() }
        assertEquals(before, state.baseline)
        assertFalse(state.nightlyAllowed)
        assertThrows(IllegalStateException::class.java) { distribute() }
        loseTag = false
        delivery.confirm(candidate)
        assertEquals(candidate, state.candidate)
        assertEquals(2, calls.count { it == "GET /edit1/tracks/internal" })
        assertEquals(2, uploadCount)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
    }

    @Test fun replayingAFailedRunBeforeAndAfterRecoveryNeverResendsTheNightly() {
        val starfield = candidate.copy(channel = Channel.STARFIELD)
        val baseline = state.baseline
        fun tick() {
            if (!Nightly.eligible(store.current(), starfield.sha) { base ->
                assertEquals(baseline, base)
                listOf("core/design/src/main/res/drawable/putio_wordmark.xml")
            }) return
            distribute(starfield)
        }
        failReads = Int.MAX_VALUE
        val failure = assertThrows(GoogleJsonResponseException::class.java) { tick() }
        assertEquals(503, failure.statusCode)
        assertEquals(baseline, store.current().baseline)
        tick()
        assertEquals(2, uploadCount)
        failReads = 0
        delivery.confirm(starfield)
        assertEquals(starfield.sha, store.current().baseline)
        tick()
        assertEquals(2, uploadCount)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
        assertTrue(tags.isEmpty())
    }

    @Test fun aBriefPlayOutageBeforeTheCommitDoesNotLoseTheDelivery() {
        failUpdates = 2
        distribute()
        assertEquals(candidate, state.candidate)
        assertEquals(2, uploadCount)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
    }

    @Test fun aFailedUploadLetsTheNextDeliveryStartWithNewCodes() {
        failUpload = 2
        val before = state.baseline
        assertThrows(GoogleJsonResponseException::class.java) { distribute() }
        assertFalse(committed)
        assertTrue(tags.isEmpty())
        assertEquals(before, state.baseline)
        assertTrue(state.nightlyAllowed)
        assertEquals(PlayCodes(candidate.codes.tv + 1), state.reserve(Channel.PRODUCTION, owner.copy(run = "2-1")).pending?.codes)
    }

    @Test fun aLostCommitResponseConfirmsFromTheTrackWithoutUploadingAgain() {
        loseCommit = true
        distribute()
        assertEquals(listOf(candidate), tags)
        assertEquals(candidate, state.candidate)
        assertEquals(2, uploadCount)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
    }

    @Test fun aLostCommitWithTheWrongBundlesStaysUnresolved() {
        loseCommit = true
        hashes = hashes.replace(candidate.tvHash, candidate.mobileHash)
        assertThrows(IllegalStateException::class.java) { distribute() }
        assertFalse(state.idle)
        assertTrue(tags.isEmpty())
    }

    private fun updated() = Json.parseToJsonElement(updates.last()).jsonObject.getValue("releases").jsonArray.single().jsonObject

    @Test fun exactPairUsesOneEdit() {
        promotion.apply(candidate) {}
        assertTrue(committed)
        assertEquals(listOf("4000002", "4000001"), updated().getValue("versionCodes").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("completed", updated().getValue("status").jsonPrimitive.content)
        assertFalse("userFraction" in updated())
        assertEquals(1, calls.count { it == "POST " })
    }

    @Test fun rejectDifferentMissingExtraOrDuplicateCodes() {
        for (wrong in listOf(emptyList(), listOf(4000001), listOf(1, 4000002), listOf(4000001, 4000001), listOf(4000001, 4000002, 4000003))) {
            codes = wrong.joinToString(",") { "\"$it\"" }
            assertThrows(IllegalStateException::class.java) { promotion.apply(candidate) {} }
        }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }

    @Test fun rejectMissingMixedAndUnknownHashes() {
        val valid = hashes
        for (wrong in listOf("", valid.replace(candidate.tvHash, candidate.mobileHash), valid.replace(candidate.mobileHash, "unknown"))) {
            hashes = wrong
            assertThrows(RuntimeException::class.java) { promotion.apply(candidate) {} }
        }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }

    @Test fun rejectStarfieldAndStaleTags() {
        val receipt = candidate.receipt
        assertEquals(candidate, Candidate.parse(receipt))
        assertThrows(IllegalArgumentException::class.java) { Candidate.parse(receipt.replace("charcoal", "starfield")) }
        assertThrows(IllegalArgumentException::class.java) { Candidate.parse(receipt.replace("4000002", "4000003")) }
        val expected = listOf(candidate.tag, candidate.sha, candidate.version, candidate.certificate)
        assertThrows(IllegalStateException::class.java) {
            candidate.verifyTag(candidate.tag, candidate.sha, candidate.version, candidate.certificate, null)
        }
        expected.indices.forEach { i ->
            val values = expected.toMutableList().apply { set(i, "stale") }
            assertThrows(IllegalStateException::class.java) {
                candidate.verifyTag(values[0], values[1], values[2], values[3], candidate)
            }
        }
    }

    @Test fun trackReplacementInvalidatesTheEditWithoutRetry() {
        assertThrows(GoogleJsonResponseException::class.java) {
            promotion.apply(candidate) { if (updates.isNotEmpty()) invalidated = true }
        }
        assertEquals(1, updates.size)
        assertEquals(1, calls.count { it == "POST /edit1:commit" })
        assertFalse(committed)
    }

    @Test fun changedReservationPreventsCommit() {
        assertThrows(IllegalStateException::class.java) {
            promotion.apply(candidate) { check(updates.isEmpty()) }
        }
        assertEquals(1, updates.size)
        assertFalse(committed)
    }

    @Test fun aRejectedPromotionStopsBeforeTakingTheLock() {
        for (blocked in listOf(
            """{"versionCodes":["12","13"],"status":"halted","userFraction":0.1}""",
            """{"versionCodes":["12","13"],"status":"inProgress","userFraction":0.1}""",
            """{"versionCodes":["4000003","4000004"],"status":"completed"}""",
            """{"status":"completed"}""",
        )) {
            production = """{"track":"production","releases":[$blocked]}"""
            assertThrows(IllegalStateException::class.java) { promotion.apply(candidate) { error("Lock taken") } }
                .also { assertTrue(it.message.orEmpty().startsWith("Inspect")) }
        }
        assertTrue(updates.isEmpty())
        assertFalse(committed)
    }
}
