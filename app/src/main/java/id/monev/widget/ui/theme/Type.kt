package id.monev.widget.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import id.monev.widget.R

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: Int): Font = Font(
    resId = R.font.nunito_variable,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Nunito (SIL OFL 1.1), subset to Latin and limited to weights 400-800: one 64 KB variable font file. */
internal val NunitoFamily = FontFamily(nunito(400), nunito(600), nunito(700), nunito(800))

private fun style(size: Int, lineHeight: Int, weight: FontWeight, letterSpacing: Double = 0.0) = TextStyle(
    fontFamily = NunitoFamily,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = letterSpacing.sp,
)

/**
 * Rounded friendly type. Headlines are heavy, body text stays regular, and nothing used for reading is below 11sp.
 * Sizes are in sp, so they follow the system font scale.
 */
internal val MonevTypography = Typography(
    displayLarge = style(40, 48, FontWeight.ExtraBold),
    displayMedium = style(34, 42, FontWeight.ExtraBold),
    displaySmall = style(28, 36, FontWeight.ExtraBold),
    headlineLarge = style(30, 38, FontWeight.ExtraBold),
    headlineMedium = style(26, 34, FontWeight.ExtraBold),
    headlineSmall = style(22, 30, FontWeight.Bold),
    titleLarge = style(22, 30, FontWeight.Bold),
    titleMedium = style(18, 26, FontWeight.Bold),
    titleSmall = style(15, 22, FontWeight.Bold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 21, FontWeight.Normal),
    bodySmall = style(13, 19, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Bold, 0.1),
    labelMedium = style(12, 16, FontWeight.SemiBold, 0.2),
    labelSmall = style(11, 16, FontWeight.SemiBold, 0.2),
)
