import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class PlayCodes(val mobile: Int) {
    init {
        require(mobile in 3_000_002 until 2_100_000_000) { "Invalid or exhausted Play code pair: $mobile" }
    }

    val tv = mobile + 1
}

internal data class PlayAttempt(val run: String, val sha: String, val version: String) {
    init {
        require(run.matches(Regex("[1-9][0-9]*-[1-9][0-9]*")))
        require(sha.matches(Regex("[0-9a-f]{40}")))
        require(version.matches(Regex("""[1-9]\d{0,3}\.(0|[1-9]\d?)\.(0|[1-9]\d{0,2})""")))
    }
}

internal interface PlayLedger {
    data class Entry(val revision: String, val value: String)
    fun read(): Entry
    fun replace(previous: Entry, value: String)
}

internal class GitHubPlayLedger(
    private val token: String,
    private val endpoint: String = "https://api.github.com/repos/putdotio/putio-android/actions/variables/DELIVERY_STATE",
    private val pause: Duration = Duration.ofSeconds(2),
) : PlayLedger {
    private val client = HttpClient.newHttpClient()

    override fun read(): PlayLedger.Entry {
        val variable = Json.parseToJsonElement(send(request().GET(), 200)).jsonObject
        check(variable.getValue("name").jsonPrimitive.content == "DELIVERY_STATE")
        val value = variable.getValue("value").jsonPrimitive.content
        return PlayLedger.Entry(DesignAssets.sha256(value.encodeToByteArray()), value)
    }

    override fun replace(previous: PlayLedger.Entry, value: String) {
        check(read() == previous) { "Delivery checkpoint changed" }
        val body = buildJsonObject { put("value", value) }
        val patch = request().header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString(body.toString()))
        repeat(READ_ATTEMPTS) { attempt ->
            val failure = try {
                send(patch, 204)
                null
            } catch (error: IOException) {
                error
            } catch (error: IllegalStateException) {
                error
            }
            val current = read()
            if (current.value == value) return
            if (current != previous || attempt == READ_ATTEMPTS - 1) {
                throw failure ?: IllegalStateException("Unconfirmed checkpoint write")
            }
            Thread.sleep(pause.toMillis())
        }
    }

    private fun request() = HttpRequest.newBuilder(URI.create(endpoint))
        .timeout(Duration.ofSeconds(30))
        .header("Authorization", "Bearer $token")

    private fun send(request: HttpRequest.Builder, expected: Int): String {
        val message = request.build()
        val response = if (message.method() == "GET") client.read(message, pause) else {
            client.send(message, HttpResponse.BodyHandlers.ofString())
        }
        check(response.statusCode() == expected) {
            "GitHub returned ${response.statusCode()}. Inspect DELIVERY_STATE before retrying."
        }
        return response.body()
    }
}
