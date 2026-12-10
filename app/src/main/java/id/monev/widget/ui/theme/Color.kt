package id.monev.widget.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Warm cream surfaces with one green call-to-action, an orange accent taken from the mascot and a navy ink.
 * Every text/background pair used for body text is checked to be at least 4.5:1 in `ColorContrastTest`.
 */
internal val MonevLightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF137A47),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F1E2),
    onPrimaryContainer = Color(0xFF0B3B22),
    secondary = Color(0xFFB45309),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE6C7),
    onSecondaryContainer = Color(0xFF4A2400),
    tertiary = Color(0xFF253858),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDDE5F5),
    onTertiaryContainer = Color(0xFF101D33),
    error = Color(0xFFD72638),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF5F0712),
    background = Color(0xFFFFF9F0),
    onBackground = Color(0xFF2B2118),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF2B2118),
    surfaceVariant = Color(0xFFF5EBDA),
    onSurfaceVariant = Color(0xFF675A4B),
    outline = Color(0xFFDCCDB6),
    outlineVariant = Color(0xFFEADFCB),
)

internal val MonevDarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF6FD39B),
    onPrimary = Color(0xFF003820),
    primaryContainer = Color(0xFF0E5A35),
    onPrimaryContainer = Color(0xFFD8F1E2),
    secondary = Color(0xFFFFB874),
    onSecondary = Color(0xFF4A2400),
    secondaryContainer = Color(0xFF6B3A0B),
    onSecondaryContainer = Color(0xFFFFE6C7),
    tertiary = Color(0xFFA9C0EE),
    onTertiary = Color(0xFF0E1D34),
    tertiaryContainer = Color(0xFF253858),
    onTertiaryContainer = Color(0xFFDDE5F5),
    error = Color(0xFFFF6B78),
    onError = Color(0xFF5A0610),
    errorContainer = Color(0xFF8C1422),
    onErrorContainer = Color(0xFFFFDAD9),
    background = Color(0xFF17120D),
    onBackground = Color(0xFFF1E8DC),
    surface = Color(0xFF1F1912),
    onSurface = Color(0xFFF1E8DC),
    surfaceVariant = Color(0xFF2E261D),
    onSurfaceVariant = Color(0xFFC9BBA8),
    outline = Color(0xFF5A4C3B),
    outlineVariant = Color(0xFF3B3226),
)

/** A status shown as a soft container with readable content, instead of white text on a saturated fill. */
internal data class MonevToneColors(val container: Color, val content: Color, val accent: Color)

internal object MonevTones {
    val SuccessLight = MonevToneColors(Color(0xFFD8F1E2), Color(0xFF0B5A32), Color(0xFF18A05E))
    val SuccessDark = MonevToneColors(Color(0xFF123F29), Color(0xFF8FE0B3), Color(0xFF4ED18E))
    val AlertLight = MonevToneColors(Color(0xFFFFDAD9), Color(0xFF8C1422), Color(0xFFD72638))
    val AlertDark = MonevToneColors(Color(0xFF4A1219), Color(0xFFFFB3B8), Color(0xFFFF6B78))
    val WarningLight = MonevToneColors(Color(0xFFFFE6C7), Color(0xFF7A3B00), Color(0xFFB85C00))
    val WarningDark = MonevToneColors(Color(0xFF4A2A08), Color(0xFFFFC98F), Color(0xFFFFB26B))
    val InfoLight = MonevToneColors(Color(0xFFDDE5F5), Color(0xFF253858), Color(0xFF253858))
    val InfoDark = MonevToneColors(Color(0xFF1E2B45), Color(0xFFB9CCF0), Color(0xFF9CB8EA))
}
