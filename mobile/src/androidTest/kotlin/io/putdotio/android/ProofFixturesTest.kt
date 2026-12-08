package io.putdotio.android

import android.util.JsonReader
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProofFixturesTest {
    @Test
    fun handsEachFieldOfOneStrictObjectToTheLaneOnce() {
        val fields = mutableMapOf<String, String>()
        val keys = parse("""{"name":"été 東京","id":7}""") { key -> fields[key] = nextString() }
        assertEquals(setOf("name", "id"), keys)
        assertEquals(mapOf("name" to "été 東京", "id" to "7"), fields)
    }

    @Test
    fun acceptsTheLengthLimitAndRejectsAnythingLonger() {
        val atLimit = "{\"k\":\"${"a".repeat(24_568)}\"}"
        assertEquals(MAX_PROOF_FIXTURE_LENGTH, encode(atLimit).length)
        assertEquals(setOf("k"), parse(atLimit))
        val overLimit = "{\"k\":\"${"a".repeat(24_569)}\"}"
        assertTrue(encode(overLimit).length > MAX_PROOF_FIXTURE_LENGTH)
        assertThrows(AssertionError::class.java) { parse(overLimit) }
    }

    @Test
    fun rejectsMissingUndecodableAndNonStrictInput() {
        val encoded = listOf(
            null,
            "not base64",
            "A".repeat(MAX_PROOF_FIXTURE_LENGTH + 1),
            Base64.getEncoder().encodeToString(byteArrayOf(0xc3.toByte(), 0x28)),
        )
        for (input in encoded) {
            assertThrows(AssertionError::class.java) { parseProofFixture("test", input, {}) { it } }
        }
        val malformed = listOf(
            "", "[]", "\"k\"", "{\"k\":1", "{\"k\":1,}", "{k:1}", "{'k':1}",
            "{\"k\":1} trailing", "{\"k\":1}{}", "{\"k\":1,\"k\":2}",
        )
        malformed.forEachIndexed { index, raw ->
            assertThrows("Malformed fixture case $index", AssertionError::class.java) { parse(raw) }
        }
    }

    @Test
    fun reportsOnlyTheLaneAndFailureTypeForRejectedFixtures() {
        val raw = """{"cursor":"secret-payload"}"""
        val field = assertThrows(AssertionError::class.java) {
            parse(raw) { key -> error("Unknown field $key ${nextString()}") }
        }
        assertEquals("Invalid putio.test.fixture (IllegalStateException)", field.message)
        assertNull(field.cause)
        val lane = assertThrows(AssertionError::class.java) {
            parseProofFixture("test", encode(raw), { nextString() }) { keys ->
                require(keys.isEmpty()) { "secret-payload" }
            }
        }
        assertEquals("Invalid putio.test.fixture (IllegalArgumentException)", lane.message)
        assertNull(lane.cause)
    }

    @Test
    fun reportsOnlyTheStageAndFailureTypeForApiChecks() {
        assertEquals(7, proofApiCheck("readback") { 7 })
        val error = assertThrows(AssertionError::class.java) {
            proofApiCheck<Unit>("readback") { error("secret-payload") }
        }
        assertEquals("readback failed (IllegalStateException)", error.message)
        assertNull(error.cause)
    }

    private fun parse(raw: String, readField: JsonReader.(String) -> Unit = { nextString() }): Set<String> =
        parseProofFixture("test", encode(raw), readField) { it }

    private fun encode(raw: String): String = Base64.getEncoder().encodeToString(raw.toByteArray(Charsets.UTF_8))
}
