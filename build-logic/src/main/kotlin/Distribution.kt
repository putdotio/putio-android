import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal enum class Channel { CHARCOAL, STARFIELD, PRODUCTION }
internal enum class Progress { RESERVED, READY, MOBILE, TV, COMMITTING }

internal data class Delivery(
    val channel: Channel,
    val attempt: PlayAttempt,
    val codes: PlayCodes,
    val progress: Progress = Progress.RESERVED,
    val receipt: Candidate? = null,
    val edit: String? = null,
) {
    init {
        require((receipt == null) == (progress == Progress.RESERVED))
        require((edit == null) == (progress == Progress.RESERVED))
        receipt?.let { require(it.channel == channel && it.codes == codes && it.sha == attempt.sha && it.version == attempt.version) }
    }
}

internal data class Distribution(
    val highest: Int,
    val baseline: String,
    val candidate: Candidate? = null,
    val pending: Delivery? = null,
    val writer: String? = null,
    val firstAttempt: String? = null,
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
        require(firstAttempt == null || firstAttempt.matches(Regex("[0-9a-f]{40}")))
    }

    val idle get() = pending == null && writer == null
    val nightlyAllowed get() = idle && candidate == null

    fun reserve(channel: Channel, attempt: PlayAttempt): Distribution {
        check(idle && (channel == Channel.CHARCOAL || candidate == null))
        val next = PlayCodes(highest + 1)
        return copy(highest = next.tv, pending = Delivery(channel, attempt, next))
    }

    fun claim(attempt: PlayAttempt, pair: Candidate, edit: String): Distribution {
        val intent = checkNotNull(pending)
        check(intent.attempt == attempt && intent.progress == Progress.RESERVED)
        return copy(pending = intent.copy(receipt = pair, edit = edit, progress = Progress.READY))
    }

    fun advance(attempt: PlayAttempt, expected: Progress): Distribution {
        val intent = checkNotNull(pending)
        check(intent.attempt == attempt && intent.progress == expected)
        val next = when (expected) {
            Progress.READY -> Progress.MOBILE
            Progress.MOBILE -> Progress.TV
            Progress.TV -> Progress.COMMITTING
            else -> error("Unexpected delivery step")
        }
        return copy(pending = intent.copy(progress = next))
    }

    fun distributed(pair: Candidate): Distribution {
        val intent = checkNotNull(pending)
        check(intent.receipt == pair && intent.progress == Progress.COMMITTING)
        if (intent.channel == Channel.PRODUCTION) return copy(production = pair, pending = null)
        return copy(baseline = pair.sha, pending = null, candidate = pair.takeIf { intent.channel == Channel.CHARCOAL })
    }

    fun acquire(run: String): Distribution {
        check(idle && run.isNotBlank())
        return copy(writer = run)
    }

    fun release(run: String): Distribution {
        check(writer == run)
        return copy(writer = null)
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
        firstAttempt?.let { put("firstAttempt", it) }
        production?.let { put("production", it.receipt) }
        candidate?.let { put("candidate", it.receipt) }
        writer?.let { put("writer", it) }
        pending?.let { intent ->
            put("pending", buildJsonObject {
                put("channel", intent.channel.name)
                put("run", intent.attempt.run)
                put("sha", intent.attempt.sha)
                put("version", intent.attempt.version)
                put("progress", intent.progress.name)
                intent.receipt?.let { put("receipt", it.receipt) }
                intent.edit?.let { put("edit", it) }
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
                        Progress.valueOf(it.string("progress")),
                        it["receipt"]?.let { receipt -> Candidate.parse(receipt.jsonPrimitive.content, Channel.valueOf(it.string("channel"))) },
                        it["edit"]?.jsonPrimitive?.content,
                    )
                },
                root["writer"]?.jsonPrimitive?.content,
                root["firstAttempt"]?.jsonPrimitive?.content,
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
