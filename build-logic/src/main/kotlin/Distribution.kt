import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal enum class Channel {
    CHARCOAL, STARFIELD, PRODUCTION;

    companion object {
        fun parse(value: String) =
            requireNotNull(entries.find { it.name.lowercase() == value }) { "Unknown Play channel $value" }
    }
}

internal data class Delivery(
    val channel: Channel,
    val attempt: PlayAttempt,
    val codes: PlayCodes,
    val receipt: Candidate? = null,
) {
    init {
        receipt?.let { require(it.channel == channel && it.codes == codes && it.sha == attempt.sha && it.version == attempt.version) }
    }
}

internal data class Distribution(
    val highest: Int,
    val baseline: String,
    val candidate: Candidate? = null,
    val pending: Delivery? = null,
    val writer: String? = null,
    val production: Candidate? = null,
) {
    init {
        require(highest in 3_000_001..2_100_000_000)
        require(baseline.matches(Regex("[0-9a-f]{40}")) && baseline != "0".repeat(40))
        require(candidate == null || candidate.channel == Channel.CHARCOAL && candidate.codes.tv <= highest && candidate.sha == baseline)
        require(pending == null || pending.codes.tv == highest && writer == null)
        require(pending == null || candidate == null || pending.codes.mobile > candidate.codes.tv)
        require(pending == null || pending.channel == Channel.CHARCOAL || candidate == null)
        require(production == null || production.channel == Channel.PRODUCTION && production.codes.tv <= highest)
    }

    val idle get() = pending?.receipt == null && writer == null
    val nightlyAllowed get() = idle && candidate == null

    fun reserve(channel: Channel, attempt: PlayAttempt): Distribution {
        check(idle && (channel == Channel.CHARCOAL || candidate == null))
        val next = PlayCodes(highest + 1)
        return copy(highest = next.tv, pending = Delivery(channel, attempt, next))
    }

    fun committing(attempt: PlayAttempt, pair: Candidate): Distribution {
        val intent = checkNotNull(pending)
        check(intent.attempt == attempt && intent.receipt == null)
        return copy(pending = intent.copy(receipt = pair))
    }

    fun distributed(pair: Candidate): Distribution {
        val intent = checkNotNull(pending)
        check(intent.receipt == pair)
        if (intent.channel == Channel.PRODUCTION) return copy(production = pair, pending = null)
        return copy(baseline = pair.sha, pending = null, candidate = pair.takeIf { intent.channel == Channel.CHARCOAL })
    }

    fun acquire(run: String): Distribution {
        check(idle && run.isNotBlank())
        return copy(writer = run, pending = null)
    }

    fun release(run: String): Distribution {
        check(writer == run)
        return copy(writer = null)
    }

    fun promoted(run: String): Distribution {
        check(writer == run)
        return copy(writer = null, candidate = null, production = checkNotNull(candidate).copy(channel = Channel.PRODUCTION))
    }

    fun endCandidate(tv: Int): Distribution {
        check(idle && candidate?.codes?.tv == tv)
        return copy(candidate = null)
    }

    fun abandon(tv: Int): Distribution {
        check(pending?.codes?.tv == tv)
        return copy(pending = null)
    }

    fun encode(): String = buildJsonObject {
        put("highest", highest)
        put("baseline", baseline)
        production?.let { put("production", it.receipt) }
        candidate?.let { put("candidate", it.receipt) }
        writer?.let { put("writer", it) }
        pending?.let { intent ->
            put("pending", buildJsonObject {
                put("channel", intent.channel.name)
                put("run", intent.attempt.run)
                put("sha", intent.attempt.sha)
                put("version", intent.attempt.version)
                intent.receipt?.let { put("receipt", it.receipt) }
            })
        }
    }.toString()

    companion object {
        fun decode(value: String): Distribution {
            fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
            val root = Json.parseToJsonElement(value).jsonObject
            val highest = root.string("highest").toInt()
            val state = Distribution(
                highest,
                root.string("baseline"),
                root["candidate"]?.let { Candidate.parse(it.jsonPrimitive.content) },
                root["pending"]?.jsonObject?.let {
                    Delivery(
                        Channel.valueOf(it.string("channel")),
                        PlayAttempt(it.string("run"), it.string("sha"), it.string("version")),
                        PlayCodes(highest - 1),
                        it["receipt"]?.let { receipt -> Candidate.parse(receipt.jsonPrimitive.content, Channel.valueOf(it.string("channel"))) },
                    )
                },
                root["writer"]?.jsonPrimitive?.content,
                root["production"]?.let { Candidate.parse(it.jsonPrimitive.content, Channel.PRODUCTION) },
            )
            check(state.encode() == value) { "Non-canonical distribution state" }
            return state
        }
    }
}

internal class DistributionStore(private val ledger: PlayLedger) {
    fun current() = Distribution.decode(ledger.read().value)

    fun change(transition: (Distribution) -> Distribution): Distribution {
        val previous = ledger.read()
        val next = transition(Distribution.decode(previous.value))
        ledger.replace(previous, next.encode())
        return next
    }
}
