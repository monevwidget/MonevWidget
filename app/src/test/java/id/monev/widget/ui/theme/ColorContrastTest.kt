package id.monev.widget.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.1 contrast of the text pairs that carry body copy and buttons must be at least 4.5:1 in both themes. */
class ColorContrastTest {
    private fun ratio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun check(name: String, foreground: Color, background: Color) {
        val value = ratio(foreground, background)
        assertTrue("$name contrast is ${"%.2f".format(value)}, expected at least 4.5", value >= 4.5)
    }

    @Test
    fun colorSchemesKeepTextReadable() {
        listOf("light" to MonevLightColors, "dark" to MonevDarkColors).forEach { (theme, c) ->
            check("$theme onBackground/background", c.onBackground, c.background)
            check("$theme onSurface/surface", c.onSurface, c.surface)
            check("$theme onSurfaceVariant/surface", c.onSurfaceVariant, c.surface)
            check("$theme onSurfaceVariant/background", c.onSurfaceVariant, c.background)
            check("$theme onSurfaceVariant/surfaceVariant", c.onSurfaceVariant, c.surfaceVariant)
            check("$theme onPrimary/primary", c.onPrimary, c.primary)
            check("$theme onPrimaryContainer/primaryContainer", c.onPrimaryContainer, c.primaryContainer)
            check("$theme onSecondary/secondary", c.onSecondary, c.secondary)
            check("$theme onSecondaryContainer/secondaryContainer", c.onSecondaryContainer, c.secondaryContainer)
            check("$theme onTertiary/tertiary", c.onTertiary, c.tertiary)
            check("$theme onTertiaryContainer/tertiaryContainer", c.onTertiaryContainer, c.tertiaryContainer)
            check("$theme onError/error", c.onError, c.error)
            check("$theme onErrorContainer/errorContainer", c.onErrorContainer, c.errorContainer)
            check("$theme primary on background (links)", c.primary, c.background)
        }
    }

    @Test
    fun statusTonesKeepContentReadable() {
        mapOf(
            "success light" to MonevTones.SuccessLight,
            "success dark" to MonevTones.SuccessDark,
            "alert light" to MonevTones.AlertLight,
            "alert dark" to MonevTones.AlertDark,
            "warning light" to MonevTones.WarningLight,
            "warning dark" to MonevTones.WarningDark,
            "info light" to MonevTones.InfoLight,
            "info dark" to MonevTones.InfoDark,
        ).forEach { (name, tone) -> check("$name content/container", tone.content, tone.container) }
    }
}
