internal object Weekly {
    private const val INITIAL_SHA = "c8a22ca8cc8b470f8b0be6483d2153b2e9eea050"

    fun armed(event: String, enabled: String, schedule: String) =
        event == "schedule" && enabled == "true" && schedule == "0 8 * * 2"

    fun configured() = armed(env("GITHUB_EVENT_NAME"), env("PLAY_WEEKLY_ENABLED"), env("PLAY_SCHEDULE"))

    fun base(state: Distribution) = state.production?.sha ?: INITIAL_SHA

    fun plan(state: Distribution, head: String, version: String, changes: (String) -> List<String>): String? {
        val base = base(state)
        if (!state.idle || state.candidate != null || base == head || changes(base).none(Nightly::relevant)) return null
        val previous = state.production?.version ?: "3.7.0"
        val (major, minor, patch) = previous.split('.').map(String::toInt)
        val (nextMajor, nextMinor, nextPatch) = version.split('.').map(String::toInt)
        if (nextMajor > major || nextMajor == major && (nextMinor > minor || nextMinor == minor && nextPatch > patch)) {
            return version
        }
        check(patch < 999) { "Bump putioVersionName before the next production release" }
        return "$major.$minor.${patch + 1}"
    }

    fun channel(artwork: String): Channel {
        if (System.getenv("PLAY_WEEKLY") == "true") {
            check(artwork == "charcoal" && configured())
            return Channel.PRODUCTION
        }
        return when (artwork) {
            "starfield" -> Channel.STARFIELD
            "charcoal" -> Channel.CHARCOAL
            else -> error("Unknown Play artwork")
        }
    }
}
