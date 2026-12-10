package id.monev.widget.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState

/** One layout for the in-between moments (loading, nothing here, something went wrong), led by the mascot. */
@Composable
fun StateScreen(
    title: String,
    message: String?,
    themeId: String,
    mascotState: WidgetMascotState,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MonevSpacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MascotView(themeId = themeId, state = mascotState, size = 128.dp, animate = animate)
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Lg),
        )
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = MonevSpacing.Sm),
            )
        }
        if (action != null) {
            Column(modifier = Modifier.padding(top = MonevSpacing.Xl)) { action() }
        }
    }
}
