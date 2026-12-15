import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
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

    fun reservation(codes: PlayCodes) = "${codes.mobile} ${codes.tv} $run $sha $version"
}

internal interface PlayLedger {
    data class Entry(val revision: String, val value: String)
    fun read(): Entry
    fun replace(previous: Entry, value: String)
}

internal class PlayAllocator(private val ledger: PlayLedger, private val attempt: PlayAttempt) {
    fun reserve(): PlayCodes {
        val current = ledger.read()
        val highest = Regex("""verified-through ([1-9]\d*)""").matchEntire(current.value)
            ?.groupValues?.get(1)?.toIntOrNull()
            ?: error("Missing verified floor or unresolved Play upload. Reconcile before reserving.")
        val codes = PlayCodes(Math.incrementExact(highest))
        ledger.replace(current, "reserved ${attempt.reservation(codes)}")
        return codes
    }

    fun claim(codes: PlayCodes) = transition(codes, "reserved", "uploading ${attempt.reservation(codes)}")

    fun confirm(codes: PlayCodes) = transition(codes, "uploading", "verified-through ${codes.tv}")

    private fun transition(codes: PlayCodes, expected: String, next: String) {
        val current = ledger.read()
        check(current.value == "$expected ${attempt.reservation(codes)}") { "Stale Play reservation" }
        ledger.replace(current, next)
    }
}

internal class GitHubPlayLedger(
    private val token: String,
    private val endpoint: String = "https://api.github.com/repos/putdotio/putio-android/contents/play-codes",
) : PlayLedger {
    private val client = HttpClient.newHttpClient()
    private val branch = "play-state"

    override fun read(): PlayLedger.Entry {
        val file = Json.parseToJsonElement(send(request("$endpoint?ref=$branch").GET())).jsonObject
        val revision = file.getValue("sha").jsonPrimitive.content
        require(revision.matches(Regex("[0-9a-f]{40}")))
        val content = Base64.getDecoder().decode(file.getValue("content").jsonPrimitive.content.replace("\n", ""))
        return PlayLedger.Entry(revision, content.decodeToString().removeSuffix("\n"))
    }

    override fun replace(previous: PlayLedger.Entry, value: String) {
        val body = buildJsonObject {
            put("branch", branch)
            put("message", "chore(play): $value")
            put("sha", previous.revision)
            put("content", Base64.getEncoder().encodeToString("$value\n".encodeToByteArray()))
        }
        send(request(endpoint).header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body.toString())))
    }

    private fun request(url: String) = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(30))
        .header("Authorization", "Bearer $token")

    private fun send(request: HttpRequest.Builder): String {
        val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) {
            "Play ledger returned ${response.statusCode()}. Inspect play-state before retrying."
        }
        return response.body()
    }
}
