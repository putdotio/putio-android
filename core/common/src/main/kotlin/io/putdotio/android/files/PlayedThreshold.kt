package io.putdotio.android.files

@JvmInline
public value class PlayedThreshold(public val percent: Int) {
    init {
        require(percent in 0..MAX_PERCENT) { "A played threshold is 0 to 100" }
    }

    public fun reached(positionSeconds: Double, durationSeconds: Double?): Boolean =
        percent > 0 && durationSeconds != null && durationSeconds.isFinite() && durationSeconds > 0.0 &&
            positionSeconds.isFinite() && positionSeconds >= durationSeconds * percent / MAX_PERCENT

    public companion object {
        public val DEFAULT: PlayedThreshold = PlayedThreshold(90)

        public fun fromServer(percent: Int): PlayedThreshold = PlayedThreshold(percent.coerceIn(0, MAX_PERCENT))

        public fun choices(selected: PlayedThreshold): List<PlayedThreshold> =
            (CHOICES + selected).distinct().sortedBy { it.percent }

        private val CHOICES = listOf(0, 80, 90, 95).map(::PlayedThreshold)
    }
}

public const val PLAYED_START_FROM_SECONDS: Double = 1.0

public const val MIN_SAVED_POSITION_SECONDS: Double = 5.0

public fun isPlayedMark(startFromSeconds: Double): Boolean = startFromSeconds == PLAYED_START_FROM_SECONDS

public fun savedPosition(startFromSeconds: Double): Double? =
    startFromSeconds.takeIf { it.isFinite() && it >= MIN_SAVED_POSITION_SECONDS }

private const val MAX_PERCENT = 100
