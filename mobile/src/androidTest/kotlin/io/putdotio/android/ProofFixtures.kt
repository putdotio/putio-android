package io.putdotio.android

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

internal const val MAX_PROOF_FIXTURE_LENGTH = 32_768

private const val PROOF_API_TIMEOUT_MILLIS = 30_000L

private val POSITIVE_PROOF_FIXTURE_ID = Regex("[1-9][0-9]*")

@Suppress("SwallowedException") // SDK exceptions can carry response details; report only the failed stage and type.
internal fun <T> proofApiCheck(stage: String, block: suspend () -> T): T = try {
    runBlocking { withTimeout(PROOF_API_TIMEOUT_MILLIS) { block() } }
} catch (error: Exception) {
    throw AssertionError("$stage failed (${error.javaClass.simpleName})")
}

@Suppress("SwallowedException") // Parser exceptions can carry the supplied fixture; report only their type.
internal fun <T> parseProofFixture(
    lane: String,
    encoded: String?,
    readField: JsonReader.(key: String) -> Unit,
    build: (keys: Set<String>) -> T,
): T = try {
    require(encoded != null && encoded.length <= MAX_PROOF_FIXTURE_LENGTH)
    val decoded = Base64.getDecoder().decode(encoded).decodeToString(throwOnInvalidSequence = true)
    val keys = mutableSetOf<String>()
    JsonReader(StringReader(decoded)).use { reader ->
        reader.isLenient = false
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(keys.add(key))
            reader.readField(key)
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
    build(keys)
} catch (error: Exception) {
    throw AssertionError("Invalid putio.$lane.fixture (${error.javaClass.simpleName})")
}

internal fun JsonReader.nextProofFixtureLong(pattern: Regex = POSITIVE_PROOF_FIXTURE_ID): Long {
    require(peek() == JsonToken.NUMBER)
    val raw = nextString()
    require(raw.matches(pattern))
    return requireNotNull(raw.toLongOrNull())
}

internal fun JsonReader.nextProofFixtureString(): String {
    require(peek() == JsonToken.STRING)
    return nextString()
}

internal fun JsonReader.nextProofFixtureBoolean(): Boolean {
    require(peek() == JsonToken.BOOLEAN)
    return nextBoolean()
}
