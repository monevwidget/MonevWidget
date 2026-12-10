package id.monev.widget.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.glance.unit.ColorProvider
import id.monev.widget.ui.theme.MonevDarkColors
import id.monev.widget.ui.theme.MonevLightColors
import id.monev.widget.ui.theme.MonevToneColors
import id.monev.widget.ui.theme.MonevTones

/**
 * Soft tinted widget surfaces with dark content, instead of white text on a saturated fill. Light and dark values come
 * from the same tone tokens as the app, so the widget and the dashboard hero always agree, and every pair keeps 4.5:1.
 */
internal data class WidgetPalette(
    val container: Color,
    val containerNight: Color,
    val content: Color,
    val contentNight: Color,
    /** A faint overlay for the refresh button and the metrics strip. */
    val chip: Color,
    val chipNight: Color,
) {
    /** The strip colour as it really looks: the overlay composited over the container. */
    fun chipOverContainer(night: Boolean): Color =
        if (night) chipNight.compositeOver(containerNight) else chip.compositeOver(container)
}

internal fun widgetPaletteFor(state: WidgetMascotState): WidgetPalette {
    val (light, dark) = when (state) {
        WidgetMascotState.ALERT_RED -> MonevTones.AlertLight to MonevTones.AlertDark
        WidgetMascotState.HAPPY_GREEN -> MonevTones.SuccessLight to MonevTones.SuccessDark
        WidgetMascotState.CHILL_HOLIDAY -> MonevTones.InfoLight to MonevTones.InfoDark
        WidgetMascotState.FIX_REVISION -> MonevTones.WarningLight to MonevTones.WarningDark
        WidgetMascotState.EXPIRED_GRAY -> MonevToneColors(
            MonevLightColors.surfaceVariant,
            MonevLightColors.onSurfaceVariant,
            MonevLightColors.outline,
        ) to MonevToneColors(
            MonevDarkColors.surfaceVariant,
            MonevDarkColors.onSurfaceVariant,
            MonevDarkColors.outline,
        )
    }
    return WidgetPalette(
        container = light.container,
        containerNight = dark.container,
        content = light.content,
        contentNight = dark.content,
        chip = light.content.copy(alpha = 0.10f),
        chipNight = dark.content.copy(alpha = 0.16f),
    )
}

/** A colour that follows the system day and night mode, which Glance resolves on the launcher side. */
internal fun dayNight(day: Color, night: Color): ColorProvider =
    androidx.glance.color.ColorProvider(day = day, night = night)
