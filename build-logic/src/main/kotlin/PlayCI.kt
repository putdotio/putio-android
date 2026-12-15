import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class PlayCI(
    private val token: String,
    private val endpoint: String = "https://api.github.com/repos/putdotio/putio-android",
) {
    private val client = HttpClient.newHttpClient()

    fun green(sha: String): Boolean {
        require(sha.matches(Regex("[a-f0-9]{40}")))
        val head = get("branches/main").getValue("commit").jsonObject.getValue("sha").jsonPrimitive.content
        if (sha != head) return false
        val runs = get("actions/workflows/ci.yml/runs?event=push&branch=main&head_sha=$sha&per_page=1")
        val latest = runs.getValue("workflow_runs").jsonArray.singleOrNull()?.jsonObject ?: return false
        fun field(name: String) = latest.getValue(name).jsonPrimitive.content
        return field("head_sha") == sha && field("head_branch") == "main" && field("event") == "push" &&
            field("status") == "completed" && field("conclusion") == "success"
    }

    private fun get(path: String): JsonObject {
        val request = HttpRequest.newBuilder(URI.create("$endpoint/$path"))
            .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer $token").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "CI verification returned ${response.statusCode()}" }
        return Json.parseToJsonElement(response.body()).jsonObject
    }
}
