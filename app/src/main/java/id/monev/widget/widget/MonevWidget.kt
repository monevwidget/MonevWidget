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
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/**
 * Responsive Glance homescreen widget supporting 2x2 compact and 4x2 detail layouts
 * with theme-specific dynamic state mascot sprites.
 */
class MonevWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, DETAIL_SIZE),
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
        private val DETAIL_SIZE = DpSize(210.dp, 110.dp)
    }
}

@Composable
private fun MonevWidgetContent(
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    syncText: String,
) {
    val size = LocalSize.current
    val isCompact = size.width < 190.dp

    val containerModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(20.dp)
        .background(Color(appearance.statusColorArgb))
        .clickable(actionStartActivity<MainActivity>())

    if (isCompact) {
        CompactWidgetLayout(
            modifier = containerModifier.padding(12.dp),
            appearance = appearance,
            snapshot = snapshot,
            syncText = syncText,
        )
    } else {
        DetailWidgetLayout(
            modifier = containerModifier.padding(14.dp),
            appearance = appearance,
            snapshot = snapshot,
            syncText = syncText,
        )
    }
}

@Composable
private fun CompactWidgetLayout(
    modifier: GlanceModifier,
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    syncText: String,
) {
    val progressPercent = (snapshot?.progressPercent ?: 0f).coerceIn(0f, 100f)
    val progressFraction = (progressPercent / 100f).coerceIn(0f, 1f)

    Column(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.Top,
        horizontalAlignment = Alignment.Horizontal.Start,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .cornerRadius(8.dp)
                    .background(Color(0x33000000))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = appearance.badgeLabel,
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(modifier = GlanceModifier.width(6.dp))
            RefreshIconButton()
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(44.dp)
                    .cornerRadius(12.dp)
                    .background(Color(0xF2FFFFFF))
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(appearance.mascotDrawableRes),
                    contentDescription = appearance.headline,
                    modifier = GlanceModifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }

            Spacer(modifier = GlanceModifier.width(8.dp))

            Column(
                modifier = GlanceModifier.defaultWeight(),
                horizontalAlignment = Alignment.Horizontal.Start,
            ) {
                Text(
                    text = if (snapshot != null) "${progressPercent.roundToInt()}%" else "--",
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = appearance.headline,
                    style = TextStyle(
                        color = ColorProvider(Color(0xF2FFFFFF)),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        LinearProgressIndicator(
            progress = progressFraction,
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(6.dp)
                .cornerRadius(3.dp),
            color = ColorProvider(Color.White),
            backgroundColor = ColorProvider(Color(0x4DFFFFFF)),
        )

        Spacer(modifier = GlanceModifier.height(4.dp))

        val compactFooter = if (snapshot != null) {
            "${snapshot.remainingDays}h sisa • ${snapshot.currentStreak}d streak"
        } else {
            syncText
        }
        Text(
            text = compactFooter,
            style = TextStyle(
                color = ColorProvider(Color(0xE6FFFFFF)),
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun DetailWidgetLayout(
    modifier: GlanceModifier,
    appearance: WidgetAppearance,
    snapshot: DashboardSnapshot?,
    syncText: String,
) {
    val progressPercent = (snapshot?.progressPercent ?: 0f).coerceIn(0f, 100f)
    val progressFraction = (progressPercent / 100f).coerceIn(0f, 1f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxHeight()
                .width(74.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(64.dp)
                    .cornerRadius(16.dp)
                    .background(Color(0xF5FFFFFF))
                    .padding(5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(appearance.mascotDrawableRes),
                    contentDescription = appearance.headline,
                    modifier = GlanceModifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = if (snapshot?.isFromCache == true) "Offline" else appearance.themeName,
                style = TextStyle(
                    color = ColorProvider(Color(0xE6FFFFFF)),
                    fontSize = 9.sp,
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
                            color = ColorProvider(Color.White),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = appearance.subtext,
                        style = TextStyle(
                            color = ColorProvider(Color(0xEBFFFFFF)),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(modifier = GlanceModifier.width(6.dp))
                RefreshIconButton()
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
                    color = ColorProvider(Color.White),
                    backgroundColor = ColorProvider(Color(0x4DFFFFFF)),
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Text(
                    text = if (snapshot != null) {
                        "${progressPercent.roundToInt()}% (${snapshot.completedDays}/${snapshot.totalInternshipDays})"
                    } else {
                        "--"
                    },
                    style = TextStyle(
                        color = ColorProvider(Color.White),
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
                    .cornerRadius(10.dp)
                    .background(Color(0x2E000000))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                MetricChip(
                    label = "Sisa",
                    value = if (snapshot != null) "${snapshot.remainingDays} hari" else "-",
                    modifier = GlanceModifier.defaultWeight(),
                )
                MetricChip(
                    label = "Streak",
                    value = if (snapshot != null) "${snapshot.currentStreak} hari" else "-",
                    modifier = GlanceModifier.defaultWeight(),
                )
                MetricChip(
                    label = "Sync",
                    value = syncText,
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
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Horizontal.Start,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(Color(0xCCFFFFFF)),
                fontSize = 9.sp,
                fontWeight = FontWeight.Normal,
            ),
            maxLines = 1,
        )
        Text(
            text = value,
            style = TextStyle(
                color = ColorProvider(Color.White),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun RefreshIconButton() {
    Box(
        modifier = GlanceModifier
            .size(28.dp)
            .cornerRadius(14.dp)
            .background(Color(0x33000000))
            .clickable(actionRunCallback<RefreshWidgetActionCallback>())
            .padding(5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.widget_ic_refresh),
            contentDescription = "Refresh widget",
            modifier = GlanceModifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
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
