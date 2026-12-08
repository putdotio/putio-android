package io.putdotio.android

import io.putdotio.android.telemetry.PutioDiagnostics
import io.putdotio.android.telemetry.TelemetryFailure
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@Implements(PutioDiagnostics::class)
public class RecordingDiagnostics {
    @Implementation
    public fun capture(failure: TelemetryFailure): String? {
        captured += failure
        return if (nextIds.isNotEmpty()) nextIds.removeFirst() else nextId
    }

    public companion object {
        public val captured: MutableList<TelemetryFailure> = mutableListOf()
        public val nextIds: ArrayDeque<String?> = ArrayDeque()
        public var nextId: String? = null

        public fun reset() {
            captured.clear()
            nextIds.clear()
            nextId = null
        }
    }
}
