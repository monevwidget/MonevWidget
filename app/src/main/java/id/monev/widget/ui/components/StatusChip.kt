package id.monev.widget.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import id.monev.widget.ui.theme.LocalMonevDarkTheme
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.theme.MonevToneColors
import id.monev.widget.ui.theme.MonevTones

/** The meaning a chip or banner carries. Colour is never the only signal: chips also carry a dot or an icon. */
enum class MonevTone { Success, Alert, Warning, Info, Neutral }

@Composable
internal fun MonevTone.colors(): MonevToneColors {
    val dark = LocalMonevDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        MonevTone.Success -> if (dark) MonevTones.SuccessDark else MonevTones.SuccessLight
        MonevTone.Alert -> if (dark) MonevTones.AlertDark else MonevTones.AlertLight
        MonevTone.Warning -> if (dark) MonevTones.WarningDark else MonevTones.WarningLight
        MonevTone.Info -> if (dark) MonevTones.InfoDark else MonevTones.InfoLight
        MonevTone.Neutral -> MonevToneColors(scheme.surfaceVariant, scheme.onSurfaceVariant, scheme.outline)
    }
}

/** A small pill with a status dot (or icon) and a short label. */
@Composable
fun StatusChip(
    text: String,
    tone: MonevTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = tone.colors()
    Surface(modifier = modifier, shape = CircleShape, color = colors.container) {
        Row(
            modifier = Modifier.padding(horizontal = MonevSpacing.Md, vertical = MonevSpacing.Xs + 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm - 2.dp),
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, tint = colors.content, modifier = Modifier.size(14.dp))
            } else {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.size(8.dp).clip(CircleShape).background(colors.accent),
                )
            }
            Text(text = text, style = MaterialTheme.typography.labelMedium, color = colors.content, maxLines = 1)
        }
    }
}
