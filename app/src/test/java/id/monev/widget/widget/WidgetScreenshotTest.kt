@file:OptIn(androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi::class)

package id.monev.widget.widget

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.ui.dashboard.DashboardFixtures
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.theme.MonevTheme
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real Glance [MonevWidgetContent] RemoteViews in Robolectric for 2x2 and 4x2 homescreen sizes,
 * using the anonymized [DashboardFixtures] data.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w380dp-h360dp-xxhdpi")
class WidgetScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(sdk = [35], qualifiers = "w240dp-h240dp-xxhdpi")
    fun compactWidget2x2CheckedIn() = captureWidget(
        size = DpSize(170.dp, 170.dp),
        containerWidth = 220,
        containerHeight = 220,
        label = "Widget 2x2 · Sudah absen",
        checkedIn = true,
        themeId = "moci",
    )

    @Test
    @Config(sdk = [35], qualifiers = "w400dp-h240dp-xxhdpi")
    fun detailWidget4x2NotFilled() = captureWidget(
        size = DpSize(348.dp, 168.dp),
        containerWidth = 388,
        containerHeight = 228,
        label = "Widget 4x2 · Belum absen",
        checkedIn = false,
        themeId = ThemeCatalog.DEFAULT_THEME_ID,
    )

    private fun captureWidget(
        size: DpSize,
        containerWidth: Int,
        containerHeight: Int,
        label: String,
        checkedIn: Boolean,
        themeId: String,
    ) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val snapshot = if (checkedIn) {
            DashboardFixtures.snapshot()
        } else {
            DashboardFixtures.snapshot(today = id.monev.widget.domain.model.DayStatus.NOT_FILLED, checkedIn = false)
        }
        val prefs = ThemePreferences(
            unlockedThemeIds = setOf(ThemeCatalog.DEFAULT_THEME_ID, "moci"),
            activeThemeId = themeId,
        )
        val todayStr = snapshot.today?.date ?: LocalDate.of(2026, 12, 10).toString()
        val appearance = WidgetThemeAssets.resolveAppearance(
            snapshot = snapshot,
            themePreferences = prefs,
            sessionValid = true,
            currentDateStr = todayStr,
        )
        val syncText = "10 Des 12:56"
        val remoteViews = runBlocking {
            GlanceRemoteViews().compose(context, size) {
                CompositionLocalProvider(LocalSize provides size) {
                    MonevWidgetContent(
                        appearance = appearance,
                        snapshot = snapshot,
                        syncText = syncText,
                    )
                }
            }.remoteViews
        }

        composeRule.setContent {
            MonevTheme(darkTheme = false) {
                WidgetWallpaperShowcase(
                    widthDp = containerWidth,
                    heightDp = containerHeight,
                    widgetWidthDp = size.width.value.toInt(),
                    widgetHeightDp = size.height.value.toInt(),
                    label = label,
                    renderView = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            val applied = remoteViews.apply(ctx, this)
                            addView(
                                applied,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage()
    }

    @Composable
    private fun WidgetWallpaperShowcase(
        widthDp: Int,
        heightDp: Int,
        widgetWidthDp: Int,
        widgetHeightDp: Int,
        label: String,
        renderView: (Context) -> FrameLayout,
    ) {
        val wallpaper = Brush.linearGradient(
            colors = listOf(Color(0xFF1F2B3E), Color(0xFF2B4162), Color(0xFF385F71)),
        )
        Column(
            modifier = Modifier
                .size(width = widthDp.dp, height = heightDp.dp)
                .background(wallpaper)
                .padding(MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.size(width = widgetWidthDp.dp, height = widgetHeightDp.dp),
            ) {
                AndroidView(
                    factory = renderView,
                    modifier = Modifier.size(width = widgetWidthDp.dp, height = widgetHeightDp.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}
