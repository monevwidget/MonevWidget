package id.monev.widget.ui.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.monev.widget.R
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState

/**
 * The first thing a new user sees, before the SIAPkerja login page: who we are, what we do for them, and one button.
 * Three short points instead of a feature tour.
 */
@Composable
fun WelcomeScreen(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MonevSpacing.Xl, vertical = MonevSpacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MascotView(
                themeId = ThemeCatalog.DEFAULT_THEME_ID,
                state = WidgetMascotState.HAPPY_GREEN,
                size = 160.dp,
                animate = animate,
            )
            Text(
                text = stringResource(R.string.welcome_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = MonevSpacing.Lg)
                    .semantics { heading() },
            )
            Text(
                text = stringResource(R.string.welcome_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Sm),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Xl),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Lg),
            ) {
                WelcomePoint(
                    icon = Icons.Filled.Notifications,
                    title = stringResource(R.string.welcome_point_reminder_title),
                    message = stringResource(R.string.welcome_point_reminder_message),
                )
                WelcomePoint(
                    icon = Icons.Filled.Home,
                    title = stringResource(R.string.welcome_point_widget_title),
                    message = stringResource(R.string.welcome_point_widget_message),
                )
                WelcomePoint(
                    icon = Icons.Filled.Lock,
                    title = stringResource(R.string.welcome_point_privacy_title),
                    message = stringResource(R.string.welcome_point_privacy_message),
                )
            }
        }
        ChunkyButton(
            text = stringResource(R.string.welcome_start),
            onClick = onStart,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg),
        )
    }
}

@Composable
private fun WelcomePoint(icon: ImageVector, title: String, message: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(MonevSpacing.TouchTarget),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
