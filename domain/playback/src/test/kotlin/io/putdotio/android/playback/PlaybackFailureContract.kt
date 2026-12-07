package io.putdotio.android.playback

import androidx.media3.common.PlaybackException

internal object PlaybackFailureContract {
    private const val NONE = "none"
    private const val UNKNOWN = "unknown"
    private const val MEDIA3_CODE_PREFIX = "ERROR_CODE_"
    private val HTTP_STATUSES = 100..599
    private val NONE_ON_A_RESCUE = listOf("engine_error_category", "engine_error_code", "source_request_status")

    val media3ErrorCodes: Map<String, Int> =
        PlaybackException::class.java.fields
            .filter { it.name.startsWith(MEDIA3_CODE_PREFIX) }
            .associate { it.name.removePrefix(MEDIA3_CODE_PREFIX).lowercase() to it.getInt(null) }

    private val number = Regex("[0-9]+")
    private val resolution = Regex("[0-9]+x[0-9]+")
    private val mediaInfoValue = Regex("[a-z0-9_]+(?:[ -][a-z0-9_]+)*")

    private fun oneOf(vararg values: String): (String) -> Boolean = values.toSet()::contains

    private fun mediaFact(shape: Regex): (String) -> Boolean =
        { it == NONE || it == UNKNOWN || shape.matches(it) }

    private val rules: Map<String, (String) -> Boolean> = mapOf(
        "telemetry_event" to oneOf("playback_failure"),
        "schema_version" to oneOf("2"),
        "platform" to oneOf(
            "web", "tv_web", "tv_legacy", "tv_native_legacy", "android", "android_tv", "ios", "tvos", "roku",
        ),
        "player" to oneOf(
            "shaka", "videojs", "html_video", "media3", "avplayer", "avplay", "aether", "vlc", "roku", "chromecast",
        ),
        "playback_outcome" to oneOf("failed", "rescued"),
        "playback_terminal" to oneOf("true", "false"),
        "playback_started" to oneOf("true", "false"),
        "failure_mode" to oneOf(
            "source_gone", "entitlement", "throttled", "server_transient", "network", "load", "decode",
            "unsupported_source", "unsupported_browser", "drm", "aborted", UNKNOWN, NONE,
        ),
        "streaming_method" to oneOf("hls", "file", UNKNOWN),
        "source_kind" to oneOf("hls", "converted", "original", "local_file", UNKNOWN),
        "device_check" to oneOf("pass", "fail", "skipped", UNKNOWN),
        "rescue_reason" to oneOf(
            "audio_unsupported", "container_unsupported", "conversion_failed", "decoder_error", "not_ready",
            "playback_issue", "video_unsupported", NONE,
        ),
        "rescue_to" to oneOf("converted", "hls", NONE),
        "engine_error_domain" to oneOf(NONE),
        "engine_error_category" to oneOf(
            "misc", "io", "parsing", "decoding", "audio_track", "drm", "video_frame_processing", NONE,
        ),
        "engine_error_code" to { it == NONE || it in media3ErrorCodes },
        "source_request_status" to { it == NONE || it == UNKNOWN || it.toIntOrNull() in HTTP_STATUSES },
        "file_id" to { it == UNKNOWN || number.matches(it) },
        "container_family" to oneOf("matroska", "mp4", "avi", "mpeg-ts", "webm", "ogg", "other", UNKNOWN),
        "video_codec" to mediaFact(mediaInfoValue),
        "video_profile" to mediaFact(mediaInfoValue),
        "video_level" to mediaFact(number),
        "video_bit_depth" to mediaFact(number),
        "video_resolution" to mediaFact(resolution),
        "video_hdr" to oneOf("true", "false", UNKNOWN, NONE),
        "audio_codec" to mediaFact(mediaInfoValue),
        "audio_channels" to mediaFact(number),
    )

    fun violations(tags: Map<String, String>): Set<String> =
        (rules.keys - tags.keys).map { "$it is missing" }.toSet() +
            tags.filterNot { (tag, value) -> rules[tag]?.invoke(value) == true }.map { (tag, value) -> "$tag=$value" } +
            rescueViolations(tags)

    private fun rescueViolations(tags: Map<String, String>): List<String> {
        val outcome = tags["playback_outcome"]
        val rescued = outcome == "rescued"
        val misplaced = listOf("rescue_reason", "rescue_to").filter { (tags[it] == NONE) == rescued } +
            listOf("playback_terminal").filter { tags[it] == "$rescued" } +
            NONE_ON_A_RESCUE.filter { rescued && tags[it] != NONE }
        return misplaced.map { "$it=${tags[it]} on $outcome" }
    }
}
