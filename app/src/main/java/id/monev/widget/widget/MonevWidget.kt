package id.monev.widget.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import id.monev.widget.MainActivity
import id.monev.widget.R
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.scheduler.WidgetUpdater
import id.monev.widget.worker.MonevNotificationHelper
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/**
 * Responsive Glance homescreen widget supporting 2x2 compact and 4x2 detail layouts
 * with theme-specific dynamic state mascot sprites.
 */
class MonevWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, COMPACT_TALL_SIZE, DETAIL_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val monevRepo = WidgetDependenciesBridge.getMonevRepositoryOrNull(context)
        val themeRepo = WidgetDependenciesBridge.getThemePreferenceRepositoryOrNull(context)

        val sessionValid = runCatching { monevRepo?.hasValidSession() ?: false }.getOrDefault(false)
        val initialSnapshot = runCatching { monevRepo?.getCachedSnapshot() }.getOrNull()
        val initialThemePrefs = runCatching { themeRepo?.getPreferences() }.getOrNull()

        provideContent {
            val snapshot: DashboardSnapshot? = if (monevRepo != null) {
                val collected by monevRepo.snapshotFlow.collectAsState(initial = initialSnapshot)
                collected
            } else {
                initialSnapshot
            }
            val themePrefs: ThemePreferences? = if (themeRepo != null) {
                val collected by themeRepo.preferencesFlow.collectAsState(initial = initialThemePrefs)
                collected
            } else {
                initialThemePrefs
            }
            var currentSessionValid by remember { mutableStateOf(sessionValid) }
            LaunchedEffect(snapshot, themePrefs) {
                if (monevRepo != null) {
                    currentSessionValid = try {
                        monevRepo.hasValidSession()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        false
                    }
                }
            }

            val zoneId = WidgetThemeAssets.resolveParticipantZoneId(snapshot?.profile?.provinceCode)
            val todayStr = LocalDate.now(zoneId).toString()
            val effectiveSessionValid = currentSessionValid && snapshot?.sessionExpired != true
            val appearance = WidgetThemeAssets.resolveAppearance(
                snapshot = snapshot,
                themePreferences = themePrefs,
                sessionValid = effectiveSessionValid,
                currentDateStr = todayStr,
            )

            val syncText = WidgetThemeAssets.formatSyncTimestamp(
                lastSyncedEpochMillis = snapshot?.lastSyncedEpochMillis ?: 0L,
                isFromCache = snapshot?.isFromCache == true,
            )

            MonevWidgetContent(
                appearance = appearance,
                snapshot = snapshot,
                syncText = syncText,
            )
        }
    }

    companion object {
        private val COMPACT_SIZE = DpSize(110.dp, 110.dp)
        private val COMPACT_TALL_SIZE = DpSize(110.dp, 190.dp)
        private val DETAIL_SIZE = DpSize(210.dp, 110.dp)
    }
}

@Composable
internal fun MonevWidgetContent(
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    syncText: String,
) {
    val size = LocalSize.current
    val isCompact = size.width < 190.dp
    val palette = widgetPaletteFor(appearance.state)

    val containerModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(24.dp)
        .background(dayNight(palette.container, palette.containerNight))
        .clickable(actionStartActivity<MainActivity>())

    if (isCompact) {
        CompactWidgetLayout(
            modifier = containerModifier.padding(10.dp),
            appearance = appearance,
            snapshot = snapshot,
            palette = palette,
        )
    } else {
        DetailWidgetLayout(
            modifier = containerModifier.padding(14.dp),
            appearance = appearance,
            snapshot = snapshot,
            syncText = syncText,
            palette = palette,
        )
    }
}

/** 2x2: the cat, the state in two words, and how far along the internship is. Nothing else competes for space. */
@Composable
private fun CompactWidgetLayout(
    modifier: GlanceModifier,
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    palette: WidgetPalette,
) {
    val progressPercent = (snapshot?.progressPercent ?: 0f).coerceIn(0f, 100f)
    val progressFraction = (progressPercent / 100f).coerceIn(0f, 1f)
    val content = dayNight(palette.content, palette.contentNight)

    // A 2x2 cell is tight; a taller placement (the COMPACT_TALL_SIZE bucket) gets a bigger cat and a second line
    // instead of empty space. Responsive reports the nearest declared size, so the sizes here are fixed on purpose.
    val roomy = LocalSize.current.height >= 150.dp
    val mascotSize = if (roomy) 72.dp else 48.dp

    Column(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.Top,
        horizontalAlignment = Alignment.Horizontal.Start,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(appearance.mascotDrawableRes),
                contentDescription = appearance.headline,
                modifier = GlanceModifier.size(mascotSize),
                contentScale = ContentScale.Fit,
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
            RefreshIconButton(palette)
        }

        Spacer(modifier = GlanceModifier.height(if (roomy) 6.dp else 2.dp))

        Text(
            text = appearance.headline,
            style = TextStyle(
                color = content,
                fontSize = if (roomy) 18.sp else 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (roomy && snapshot != null) {
            Text(
                text = "${snapshot.remainingDays} hari lagi · streak ${snapshot.currentStreak}",
                style = TextStyle(
                    color = content,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                ),
                maxLines = 1,
            )
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            LinearProgressIndicator(
                progress = progressFraction,
                modifier = GlanceModifier
                    .defaultWeight()
                    .height(6.dp)
                    .cornerRadius(3.dp),
                color = content,
                backgroundColor = dayNight(palette.chip, palette.chipNight),
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = if (snapshot != null) "${progressPercent.roundToInt()}%" else "--",
                style = TextStyle(
                    color = content,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
        }
    }
}

/** 4x2: the cat on the left; state, progress and three small numbers on the right. */
@Composable
private fun DetailWidgetLayout(
    modifier: GlanceModifier,
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    syncText: String,
    palette: WidgetPalette,
) {
    val progressPercent = (snapshot?.progressPercent ?: 0f).coerceIn(0f, 100f)
    val progressFraction = (progressPercent / 100f).coerceIn(0f, 1f)
    val content = dayNight(palette.content, palette.contentNight)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxHeight()
                .width(76.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        ) {
            Image(
                provider = ImageProvider(appearance.mascotDrawableRes),
                contentDescription = appearance.headline,
                modifier = GlanceModifier.size(68.dp),
                contentScale = ContentScale.Fit,
            )
            Text(
                text = if (snapshot?.isFromCache == true) "Offline" else appearance.themeName,
                style = TextStyle(
                    color = content,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }

        Spacer(modifier = GlanceModifier.width(12.dp))

        Column(
            modifier = GlanceModifier
                .fillMaxHeight()
                .defaultWeight(),
            verticalAlignment = Alignment.Vertical.Top,
            horizontalAlignment = Alignment.Horizontal.Start,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.Horizontal.Start,
                ) {
                    Text(
                        text = appearance.headline,
                        style = TextStyle(
                            color = content,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = appearance.subtext,
                        style = TextStyle(
                            color = content,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(modifier = GlanceModifier.width(6.dp))
                RefreshIconButton(palette)
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                LinearProgressIndicator(
                    progress = progressFraction,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .height(7.dp)
                        .cornerRadius(4.dp),
                    color = content,
                    backgroundColor = dayNight(palette.chip, palette.chipNight),
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Text(
                    text = if (snapshot != null) {
                        "${progressPercent.roundToInt()}% (${snapshot.completedDays}/${snapshot.totalInternshipDays})"
                    } else {
                        "--"
                    },
                    style = TextStyle(
                        color = content,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(12.dp)
                    .background(dayNight(palette.chip, palette.chipNight))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                MetricChip(
                    label = "Sisa",
                    value = if (snapshot != null) "${snapshot.remainingDays} hari" else "-",
                    palette = palette,
                    modifier = GlanceModifier.defaultWeight(),
                )
                MetricChip(
                    label = "Streak",
                    value = if (snapshot != null) "${snapshot.currentStreak} hari" else "-",
                    palette = palette,
                    modifier = GlanceModifier.defaultWeight(),
                )
                MetricChip(
                    label = "Sync",
                    value = syncText,
                    palette = palette,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
) {
    val content = dayNight(palette.content, palette.contentNight)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Horizontal.Start,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = content,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
            ),
            maxLines = 1,
        )
        Text(
            text = value,
            style = TextStyle(
                color = content,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun RefreshIconButton(palette: WidgetPalette) {
    Box(
        modifier = GlanceModifier
            .size(32.dp)
            .cornerRadius(16.dp)
            .background(dayNight(palette.chip, palette.chipNight))
            .clickable(actionRunCallback<RefreshWidgetActionCallback>())
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.widget_ic_refresh),
            contentDescription = "Refresh widget",
            modifier = GlanceModifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(dayNight(palette.content, palette.contentNight)),
        )
    }
}

/** Handles manual widget refresh tap without leaving the homescreen. */
class RefreshWidgetActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val repo = WidgetDependenciesBridge.getMonevRepositoryOrNull(context)
        if (repo != null) {
            val hasSession = try {
                repo.hasValidSession()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (hasSession) {
                val snapshot = try {
                    repo.refreshSnapshot(forceRefresh = true).getOrNull()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (snapshot != null &&
                    !snapshot.isFromCache &&
                    (snapshot.isTodayHoliday ||
                        (snapshot.hasCheckedInToday && snapshot.today?.status != DayStatus.NEEDS_REVISION))
                ) {
                    WidgetDependenciesBridge.getReminderScheduler(context).cancelTodayRetries()
                    val notifier = MonevNotificationHelper(context)
                    notifier.cancelAttendanceReminder()
                    val todayStr = snapshot.today?.date ?: LocalDate.now(
                        WidgetThemeAssets.resolveParticipantZoneId(snapshot.profile.provinceCode),
                    ).toString()
                    if (!snapshot.isTodayHoliday &&
                        snapshot.today?.status != DayStatus.HOLIDAY &&
                        snapshot.hasCheckedInToday &&
                        notifier.shouldCelebrateCheckIn(todayStr)
                    ) {
                        notifier.showAttendanceSuccessNotification(todayStr, snapshot.currentStreak)
                    }
                }
            }
        }
        try {
            WidgetDependenciesBridge.getWidgetUpdater(context).updateAllWidgets()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            MonevWidget().update(context, glanceId)
        }
    }
}

/** Platform [WidgetUpdater] implementation backed by Jetpack Glance [MonevWidget]. */
class GlanceWidgetUpdater(
    private val context: Context,
) : WidgetUpdater {
    override suspend fun updateAllWidgets() {
        MonevWidget().updateAll(context.applicationContext)
    }
}
