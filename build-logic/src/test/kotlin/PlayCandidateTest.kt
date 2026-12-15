import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlayCandidateTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun recoveryReusesOnlyTheExactAnnotatedTagAfterALostResponse() {
        val pair = Candidate("a".repeat(40), "3.1.0", PlayCodes(4000001), "b".repeat(64), "c".repeat(64), "d".repeat(64))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val writes = CopyOnWriteArrayList<String>()
        val recorded = AtomicReference(pair)
        server.createContext("/") { req ->
            var status = 200
            val result = when ("${req.requestMethod} ${req.requestURI.path}") {
                "GET /ref/tags/${pair.tag}" -> {
                    if (writes.isEmpty()) status = 404
                    """{"object":{"type":"tag","sha":"object"}}"""
                }
                "POST /tags" -> {
                    writes.add(req.requestBody.reader().readText())
                    status = 201
                    """{"sha":"object"}"""
                }
                "POST /refs" -> {
                    writes.add(req.requestBody.reader().readText())
                    status = 503
                    "{}"
                }
                "GET /tags/object" -> {
                    val receipt = recorded.get().receipt
                    """{"tag":"${pair.tag}","message":"$receipt","object":{"type":"commit","sha":"${pair.sha}"}}"""
                }
                else -> error("Unexpected request")
            }
            req.sendResponseHeaders(status, result.length.toLong())
            req.responseBody.use { it.write(result.encodeToByteArray()) }
        }
        server.start()
        try {
            val tags = CandidateTags("fixture", "http://127.0.0.1:${server.address.port}")
            assertThrows(IllegalArgumentException::class.java) { tags.ensure(pair.copy(channel = Channel.STARFIELD)) }
            assertThrows(IllegalStateException::class.java) { tags.ensure(pair) }
            tags.ensure(pair)
            recorded.set(pair.copy(version = "3.2.0"))
            assertThrows(IllegalStateException::class.java) { tags.ensure(pair) }
            assertEquals(2, writes.size)
            val tag = Json.parseToJsonElement(writes.first()).jsonObject
            assertEquals(pair.receipt, tag.getValue("message").jsonPrimitive.content)
            assertEquals(pair.sha, tag.getValue("object").jsonPrimitive.content)
            assertEquals("refs/tags/${pair.tag}", Json.parseToJsonElement(writes.last()).jsonObject.getValue("ref").jsonPrimitive.content)
        } finally {
            server.stop(0)
        }
    }

    @Test fun rejectsUnsignedBundleEvenWithAPlausibleFingerprint() {
        val file = folder.newFile("mobile.aab")
        JarOutputStream(file.outputStream()).use {
            it.putNextEntry(JarEntry("base/manifest/AndroidManifest.xml"))
            it.write("unsigned".encodeToByteArray())
            it.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) { signedBundleHash(file, "0".repeat(64)) }
    }
}
