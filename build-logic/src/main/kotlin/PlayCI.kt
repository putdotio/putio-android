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
        return generateSequence(1) { it + 1 }
            .map { get("commits/$sha/check-runs?filter=all&per_page=100&page=$it").getValue("check_runs").jsonArray }
            .takeWhile { it.isNotEmpty() }
            .flatten()
            .any { run ->
                fun field(name: String) = run.jsonObject.getValue(name).jsonPrimitive.content
                field("head_sha") == sha && field("conclusion") == "success" &&
                    field("name").substringAfterLast(" / ") == "Full checks" &&
                    run.jsonObject.getValue("app").jsonObject.getValue("slug").jsonPrimitive.content == "github-actions"
            }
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
