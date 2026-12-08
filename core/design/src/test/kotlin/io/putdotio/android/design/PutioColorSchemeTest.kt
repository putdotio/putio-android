package io.putdotio.android.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.tv.material3.contentColorFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PutioColorSchemeTest {
    @Test
    fun everyOnRoleReadsAsTextOnItsContainer() {
        val failures = (mobilePairs() + tvPairs()).mapNotNull { pair ->
            val ratio = pair.contrast()
            "${pair.name} %.2f:1".format(ratio).takeIf { ratio < MIN_TEXT_CONTRAST }
        }
        assertTrue("Below $MIN_TEXT_CONTRAST:1: $failures", failures.isEmpty())
    }

    @Test
    fun tvFocusFillTakesTheFocusContentColor() {
        val scheme = putioTvDarkColorScheme()
        assertEquals(scheme.inverseOnSurface, scheme.contentColorFor(scheme.inverseSurface))
    }

    private data class RolePair(val name: String, val content: Color, val container: Color, val surface: Color) {
        fun contrast(): Float {
            val back = container.compositeOver(surface)
            val front = content.compositeOver(back)
            val (light, dark) = listOf(front.luminance(), back.luminance()).sortedDescending()
            return (light + 0.05f) / (dark + 0.05f)
        }
    }

    private fun mobilePairs(): List<RolePair> = with(putioDarkColorScheme()) {
        fun pair(name: String, content: Color, container: Color) = RolePair("mobile $name", content, container, surface)
        val paintedSurfaces = mapOf(
            "surface" to surface,
            "surfaceContainerLow" to surfaceContainerLow,
            "surfaceContainer" to surfaceContainer,
            "surfaceContainerHigh" to surfaceContainerHigh,
            "surfaceContainerHighest" to surfaceContainerHighest,
        )
        listOf(
            pair("onPrimary", onPrimary, primary),
            pair("onPrimaryContainer", onPrimaryContainer, primaryContainer),
            pair("onSecondary", onSecondary, secondary),
            pair("onSecondaryContainer", onSecondaryContainer, secondaryContainer),
            pair("onTertiary", onTertiary, tertiary),
            pair("onTertiaryContainer", onTertiaryContainer, tertiaryContainer),
            pair("onBackground", onBackground, background),
            pair("inverseOnSurface", inverseOnSurface, inverseSurface),
            pair("onError", onError, error),
            pair("onErrorContainer", onErrorContainer, errorContainer),
            pair("onPrimaryFixed", onPrimaryFixed, primaryFixed),
            pair("onPrimaryFixedVariant", onPrimaryFixedVariant, primaryFixed),
            pair("onSecondaryFixed", onSecondaryFixed, secondaryFixed),
            pair("onSecondaryFixedVariant", onSecondaryFixedVariant, secondaryFixed),
            pair("onTertiaryFixed", onTertiaryFixed, tertiaryFixed),
            pair("onTertiaryFixedVariant", onTertiaryFixedVariant, tertiaryFixed),
        ) + paintedSurfaces.flatMap { (name, container) ->
            listOf(
                pair("onSurface on $name", onSurface, container),
                pair("onSurfaceVariant on $name", onSurfaceVariant, container),
            )
        }
    }

    private fun tvPairs(): List<RolePair> = with(putioTvDarkColorScheme()) {
        fun pair(name: String, content: Color, container: Color) = RolePair("tv $name", content, container, surface)
        val paintedSurfaces = mapOf("surface" to surface, "surfaceVariant" to surfaceVariant)
        listOf(
            pair("onPrimary", onPrimary, primary),
            pair("onPrimaryContainer", onPrimaryContainer, primaryContainer),
            pair("onSecondary", onSecondary, secondary),
            pair("onSecondaryContainer", onSecondaryContainer, secondaryContainer),
            pair("onTertiary", onTertiary, tertiary),
            pair("onTertiaryContainer", onTertiaryContainer, tertiaryContainer),
            pair("onBackground", onBackground, background),
            pair("inverseOnSurface", inverseOnSurface, inverseSurface),
            pair("onError", onError, error),
            pair("onErrorContainer", onErrorContainer, errorContainer),
        ) + paintedSurfaces.flatMap { (name, container) ->
            listOf(
                pair("onSurface on $name", onSurface, container),
                pair("onSurfaceVariant on $name", onSurfaceVariant, container),
            )
        }
    }

    private companion object {
        const val MIN_TEXT_CONTRAST = 4.5f
    }
}
