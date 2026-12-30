import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun tagCandidate(pair: Candidate) = CandidateTags(env("TAG_TOKEN")).ensure(pair)

internal class CandidateTags(
    private val token: String,
    private val endpoint: String = "https://api.github.com/repos/putdotio/putio-android/git",
    private val pause: Duration = Duration.ofSeconds(2),
) {
    private val api = HttpClient.newHttpClient()

    private fun request(path: String, data: JsonObject? = null): JsonObject? {
        val builder = HttpRequest.newBuilder(URI.create("$endpoint/$path"))
            .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer $token")
        if (data != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(data.toString()))
        val message = builder.build()
        val response = if (data == null) api.read(message, pause) else api.send(message, HttpResponse.BodyHandlers.ofString())
        if (data == null && response.statusCode() == 404) return null
        check(response.statusCode() == if (data == null) 200 else 201) { "Candidate tag returned ${response.statusCode()}" }
        return Json.parseToJsonElement(response.body()).jsonObject
    }

    private fun JsonObject.field(key: String) = getValue(key).jsonPrimitive.content

    fun ensure(pair: Candidate) {
        require(pair.channel == Channel.CHARCOAL)
        val ref = request("ref/tags/${pair.tag}")
        if (ref == null) {
            val obj = requireNotNull(request("tags", buildJsonObject {
                put("tag", pair.tag)
                put("message", pair.receipt)
                put("object", pair.sha)
                put("type", "commit")
            }))
            request("refs", buildJsonObject {
                put("ref", "refs/tags/${pair.tag}")
                put("sha", obj.field("sha"))
            })
        } else {
            val target = ref.getValue("object").jsonObject
            check(target.field("type") == "tag")
            val tag = requireNotNull(request("tags/${target.field("sha")}"))
            check(tag.field("tag") == pair.tag && tag.field("message").trimEnd('\n') == pair.receipt)
            val commit = tag.getValue("object").jsonObject
            check(commit.field("type") == "commit" && commit.field("sha") == pair.sha)
        }
    }
}
