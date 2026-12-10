package id.monev.widget.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.monev.widget.ui.theme.MonevSpacing

enum class ChunkyButtonStyle { Primary, Tonal, Outline, Danger }

private val LipHeight = 4.dp

/**
 * A button with a darker lip underneath that presses flat when tapped. It is always at least 48dp tall, announces
 * itself as a button, and uses a text colour that keeps 4.5:1 contrast on its face.
 */
@Composable
fun ChunkyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ChunkyButtonStyle = ChunkyButtonStyle.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentDescription: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val lip by animateDpAsState(
        targetValue = if (pressed && enabled) 0.dp else LipHeight,
        animationSpec = tween(durationMillis = 80),
        label = "chunky-lip",
    )

    val face: Color
    val lipColor: Color
    val content: Color
    when {
        !enabled -> {
            face = scheme.onSurface.copy(alpha = 0.12f).compositeOver(scheme.background)
            lipColor = Color.Transparent
            content = scheme.onSurface.copy(alpha = 0.38f)
        }
        style == ChunkyButtonStyle.Primary -> {
            face = scheme.primary
            lipColor = lerp(scheme.primary, Color.Black, 0.28f)
            content = scheme.onPrimary
        }
        style == ChunkyButtonStyle.Danger -> {
            face = scheme.surface
            lipColor = scheme.error.copy(alpha = 0.35f).compositeOver(scheme.background)
            content = scheme.error
        }
        style == ChunkyButtonStyle.Tonal -> {
            face = scheme.primaryContainer
            lipColor = scheme.primary.copy(alpha = 0.35f).compositeOver(scheme.background)
            content = scheme.onPrimaryContainer
        }
        else -> {
            face = scheme.surface
            lipColor = scheme.outline
            content = scheme.primary
        }
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = MonevSpacing.TouchTarget + LipHeight)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        propagateMinConstraints = true,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = LipHeight)
                .clip(shape)
                .background(lipColor),
        )
        Row(
            modifier = Modifier
                .padding(bottom = LipHeight)
                .offset(y = LipHeight - lip)
                .heightIn(min = MonevSpacing.TouchTarget)
                .clip(shape)
                .background(face)
                .then(
                    if ((style == ChunkyButtonStyle.Outline || style == ChunkyButtonStyle.Danger) && enabled) {
                        Modifier.border(BorderStroke(1.5.dp, if (style == ChunkyButtonStyle.Danger) scheme.error else scheme.outline), shape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = MonevSpacing.Lg, vertical = MonevSpacing.Sm),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(MonevSpacing.Sm))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
