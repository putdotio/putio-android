import java.io.IOException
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

internal const val READ_ATTEMPTS = 3

internal fun HttpClient.read(request: HttpRequest, pause: Duration = Duration.ofSeconds(2)): HttpResponse<String> {
    repeat(READ_ATTEMPTS - 1) {
        try {
            val response = send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() < 500) return response
        } catch (error: IOException) {
            System.err.println("Retrying ${request.uri()}: ${error.message}")
        }
        Thread.sleep(pause.toMillis())
    }
    return send(request, HttpResponse.BodyHandlers.ofString())
}

internal class PlayCI(
    private val token: String,
    private val endpoint: String = "https://api.github.com/repos/putdotio/putio-android",
) {
    private val client = HttpClient.newHttpClient()

    fun green(sha: String): Boolean {
        require(sha.matches(Regex("[a-f0-9]{40}")))
        val runs = get("actions/workflows/ci.yml/runs?event=push&branch=main&head_sha=$sha&per_page=1")
        val latest = runs.getValue("workflow_runs").jsonArray.singleOrNull()?.jsonObject ?: return false
        fun field(name: String) = latest.getValue(name).jsonPrimitive.content
        return field("head_sha") == sha && field("head_branch") == "main" && field("event") == "push" &&
            field("status") == "completed" && field("conclusion") == "success"
    }

    fun isHead(sha: String) =
        get("branches/main").getValue("commit").jsonObject.getValue("sha").jsonPrimitive.content == sha

    private fun get(path: String): JsonObject {
        val request = HttpRequest.newBuilder(URI.create("$endpoint/$path"))
            .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer $token").GET().build()
        val response = client.read(request)
        check(response.statusCode() == 200) { "CI verification returned ${response.statusCode()}" }
        return Json.parseToJsonElement(response.body()).jsonObject
    }
}
