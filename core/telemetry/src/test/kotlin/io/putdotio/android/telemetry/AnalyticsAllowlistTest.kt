package io.putdotio.android.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalyticsAllowlistTest {
    @Test
    fun appOpenedKeepsRouteNames() {
        listOf(
            "Washington, D.C.", "Zürich", "Zu\u0308rich", "St. John's", "St. John’s", "東京", "a".repeat(64),
        ).forEach { route ->
            val event = AppOpened(Entry.Resume, route)
            assertEquals(
                mapOf("entry" to "resume", "route" to route),
                AnalyticsAllowlist.allowedProperties(event.name, event.properties),
            )
        }
    }

    @Test
    fun routeStaysLimitedToShortNamesOnAppOpened() {
        listOf("", "a".repeat(65), "Zürich\n", "user@example.org", "https://example.org/").forEach { value ->
            assertEquals(
                emptyMap<String, Any>(),
                AnalyticsAllowlist.allowedProperties("app_opened", mapOf("route" to value)),
            )
        }
        assertEquals(
            emptyMap<String, Any>(),
            AnalyticsAllowlist.allowedProperties("screen_viewed", mapOf("route" to "Washington, D.C.")),
        )
    }

    @Test
    fun everyScreenValueLeaves() {
        AnalyticsEvent.Screen.entries.forEach { screen ->
            assertEquals(
                mapOf("screen" to screen.value),
                AnalyticsAllowlist.allowedProperties("screen_viewed", mapOf("screen" to screen.value)),
            )
        }
    }

    @Test
    fun everySettingValueLeaves() {
        AnalyticsEvent.Setting.entries.forEach { setting ->
            assertEquals(
                mapOf("setting" to setting.value, "value" to "on"),
                AnalyticsAllowlist.allowedProperties(
                    "settings_changed",
                    mapOf("setting" to setting.value, "value" to "on"),
                ),
            )
        }
        listOf("on", "off").forEach { value ->
            assertEquals(
                mapOf("setting" to "beta.putio_cast_receiver", "value" to value),
                AnalyticsAllowlist.allowedProperties(
                    "settings_changed",
                    mapOf("setting" to "beta.putio_cast_receiver", "value" to value),
                ),
            )
        }
    }
}
