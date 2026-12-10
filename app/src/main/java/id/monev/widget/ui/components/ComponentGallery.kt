package id.monev.widget.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.theme.MonevTheme
import id.monev.widget.widget.WidgetMascotState

/**
 * Every shared component on one screen, used by the previews and by the screenshot tests so a change to any component
 * shows up as a diff in one image per theme.
 */
@Composable
internal fun ComponentGallery(animate: Boolean = false) {
    Column(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.background)
            .padding(MonevSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
    ) {
        SectionHeader(title = "Tombol")
        ChunkyButton(text = "Buka Portal Monev", onClick = {}, modifier = Modifier.fillMaxWidth(), icon = Icons.Filled.Check)
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md)) {
            ChunkyButton(text = "Tema", onClick = {}, style = ChunkyButtonStyle.Tonal)
            ChunkyButton(text = "Nanti", onClick = {}, style = ChunkyButtonStyle.Outline)
            ChunkyButton(text = "Kirim", onClick = {}, enabled = false)
        }
        ChunkyButton(text = "Keluar", onClick = {}, style = ChunkyButtonStyle.Danger, modifier = Modifier.fillMaxWidth())

        SectionHeader(title = "Status")
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
            StatusChip(text = "Hadir", tone = MonevTone.Success)
            StatusChip(text = "Belum absen", tone = MonevTone.Alert)
            StatusChip(text = "Revisi", tone = MonevTone.Warning, icon = Icons.Filled.Warning)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
            StatusChip(text = "Libur", tone = MonevTone.Info)
            StatusChip(text = "Cache offline", tone = MonevTone.Neutral)
        }

        SectionHeader(title = "Kucing")
        Row(horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm)) {
            WidgetMascotState.entries.forEach { state ->
                MascotView(
                    themeId = ThemeCatalog.DEFAULT_THEME_ID,
                    state = state,
                    size = 56.dp,
                    animate = animate,
                )
            }
        }

        SectionHeader(title = "Kartu")
        MonevCard(modifier = Modifier.fillMaxWidth()) {
            Text("Progres Magang", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "18 dari 116 hari selesai",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MonevSpacing.Xs),
            )
        }
    }
}

@Preview(name = "Gallery light", showBackground = true, widthDp = 360)
@Composable
private fun ComponentGalleryLightPreview() {
    MonevTheme(darkTheme = false) { ComponentGallery() }
}

@Preview(name = "Gallery dark", showBackground = true, widthDp = 360)
@Composable
private fun ComponentGalleryDarkPreview() {
    MonevTheme(darkTheme = true) { ComponentGallery() }
}
