package id.monev.widget.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF253858),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4F5),
    onPrimaryContainer = Color(0xFF13223A),
    secondary = Color(0xFF18A05E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2F4E3),
    onSecondaryContainer = Color(0xFF063D22),
    tertiary = Color(0xFFB85C00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE5CC),
    onTertiaryContainer = Color(0xFF472100),
    error = Color(0xFFD72638),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF5F0712),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF161C24),
    surface = Color.White,
    onSurface = Color(0xFF161C24),
    surfaceVariant = Color(0xFFE9EEF5),
    onSurfaceVariant = Color(0xFF4D596A),
    outline = Color(0xFFCBD4E1),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9CB8EA),
    onPrimary = Color(0xFF0E1D34),
    primaryContainer = Color(0xFF253858),
    onPrimaryContainer = Color(0xFFDCE4F5),
    secondary = Color(0xFF4ED18E),
    onSecondary = Color(0xFF00381D),
    secondaryContainer = Color(0xFF0E5A35),
    onSecondaryContainer = Color(0xFFD2F4E3),
    tertiary = Color(0xFFFFB26B),
    onTertiary = Color(0xFF4A2200),
    tertiaryContainer = Color(0xFF7A3B00),
    onTertiaryContainer = Color(0xFFFFE5CC),
    error = Color(0xFFFF6B78),
    onError = Color(0xFF5A0610),
    errorContainer = Color(0xFF8C1422),
    onErrorContainer = Color(0xFFFFDAD9),
    background = Color(0xFF0F141B),
    onBackground = Color(0xFFE6ECF3),
    surface = Color(0xFF171E27),
    onSurface = Color(0xFFE6ECF3),
    surfaceVariant = Color(0xFF242E3B),
    onSurfaceVariant = Color(0xFFB3C0D1),
    outline = Color(0xFF3E4B5E),
)

/** Top-level Material 3 theme providing Monev status color tokens via [LocalMonevStatusPalette]. */
@Composable
fun MonevTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val palette = MonevStatusPalette()

    CompositionLocalProvider(LocalMonevStatusPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            content = content,
        )
    }
}
