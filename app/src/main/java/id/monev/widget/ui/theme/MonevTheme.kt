package id.monev.widget.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import id.monev.widget.domain.model.DayStatus

/** Official Monev MagangHub status palette and semantic container tokens. */
@Immutable
data class MonevStatusPalette(
    val approved: Color = Color(0xFF18A05E),
    val absentOrRejected: Color = Color(0xFFD72638),
    val needsRevision: Color = Color(0xFFB85C00),
    val holiday: Color = Color(0xFF253858),
    val notFilled: Color = Color(0xFF7C889B),
) {
    fun colorFor(status: DayStatus): Color = when (status) {
        DayStatus.APPROVED -> approved
        DayStatus.ABSENT_OR_REJECTED -> absentOrRejected
        DayStatus.NEEDS_REVISION -> needsRevision
        DayStatus.HOLIDAY -> holiday
        DayStatus.NOT_FILLED -> notFilled
    }
}

val LocalMonevStatusPalette = staticCompositionLocalOf { MonevStatusPalette() }

/** True when the active [MonevTheme] is the dark one, so components can pick matching tone colours. */
val LocalMonevDarkTheme = staticCompositionLocalOf { false }

/** Top-level Material 3 theme: warm colours, rounded type and chunky shapes, plus the Monev status colours. */
@Composable
fun MonevTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) MonevDarkColors else MonevLightColors
    val palette = MonevStatusPalette()

    CompositionLocalProvider(
        LocalMonevStatusPalette provides palette,
        LocalMonevDarkTheme provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MonevTypography,
            shapes = MonevShapes,
            content = content,
        )
    }
}
