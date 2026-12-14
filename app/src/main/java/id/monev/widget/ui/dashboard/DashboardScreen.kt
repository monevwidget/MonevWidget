@file:OptIn(ExperimentalLayoutApi::class)

package id.monev.widget.ui.dashboard

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.BuildConfig
import id.monev.widget.R
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.usecase.ReadinessReport
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevCard
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.SectionHeader
import id.monev.widget.ui.components.StateScreen
import id.monev.widget.ui.components.StatusChip
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.setup.AlarmMissedCard
import id.monev.widget.ui.setup.ReadinessViewModel
import id.monev.widget.ui.theme.LocalMonevStatusPalette
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.ui.update.UpdateBanner
import id.monev.widget.ui.update.UpdateBannerUi
import id.monev.widget.widget.MonevWidgetReceiver
import id.monev.widget.widget.WidgetMascotState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MONEV_PORTAL_URL = "https://monev.maganghub.kemnaker.go.id"

internal object DashboardFormatters {
    private val indonesianLocale = Locale.forLanguageTag("id-ID")
    private val syncFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", indonesianLocale)
    private val shortWeekdayMap = mapOf(
        1 to "Sen",
        2 to "Sel",
        3 to "Rab",
        4 to "Kam",
        5 to "Jum",
        6 to "Sab",
        7 to "Min",
    )

    fun formatLastSynced(epochMillis: Long): String {
        if (epochMillis <= 0L) return "Belum pernah sinkron"
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return syncFormatter.format(zdt)
    }

    fun formatShortDayLabel(dateIso: String): Pair<String, String> {
        return try {
            val date = LocalDate.parse(dateIso.take(10))
            val weekday = shortWeekdayMap[date.dayOfWeek.value] ?: "-"
            val dayOfMonth = "%02d".format(date.dayOfMonth)
            weekday to dayOfMonth
        } catch (_: Exception) {
            "-" to dateIso.takeLast(2)
        }
    }

    fun formatPercent(progressPercent: Float): String {
        val clamped = progressPercent.coerceIn(0f, 100f)
        return String.format(indonesianLocale, "%.1f%%", clamped)
    }
}

/** Main internship dashboard: the state of today first, then what needs attention, progress and the extras. */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToThemes: () -> Unit,
    onNavigateToFriends: () -> Unit,
    onNavigateToAutoSubmit: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToSetup: () -> Unit,
    readinessViewModel: ReadinessViewModel,
    onReloginRequired: () -> Unit,
    modifier: Modifier = Modifier,
    updateBanner: UpdateBannerUi? = null,
    onDismissUpdate: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val readiness by readinessViewModel.report.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.recheckPlatformPermissions()
        readinessViewModel.refresh()
        viewModel.refreshIfStale()
    }

    DashboardContent(
        uiState = uiState,
        readiness = readiness,
        snackbarHostState = snackbarHostState,
        onRefresh = { viewModel.refresh(forceRefresh = true) },
        onDismissError = { viewModel.dismissError() },
        onOpenPortal = {
            viewModel.markPortalOpened()
            openMonevPortal(context)
        },
        onReloginRequired = onReloginRequired,
        onPinWidget = {
            requestPinMonevWidget(context) { fallbackMessage ->
                coroutineScope.launch { snackbarHostState.showSnackbar(fallbackMessage) }
            }
        },
        onNavigateToThemes = onNavigateToThemes,
        onNavigateToFriends = onNavigateToFriends,
        onNavigateToAutoSubmit = onNavigateToAutoSubmit,
        onNavigateToAbout = onNavigateToAbout,
        onNavigateToSetup = onNavigateToSetup,
        modifier = modifier,
        updateBanner = updateBanner,
        onOpenUpdate = onNavigateToAbout,
        onDismissUpdate = onDismissUpdate,
    )
}

/** The dashboard without a view model, so previews and screenshot tests can render any state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardContent(
    uiState: DashboardUiState,
    readiness: ReadinessReport,
    snackbarHostState: SnackbarHostState,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onOpenPortal: () -> Unit,
    onReloginRequired: () -> Unit,
    onPinWidget: () -> Unit,
    onNavigateToThemes: () -> Unit,
    onNavigateToFriends: () -> Unit,
    onNavigateToAutoSubmit: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToSetup: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    updateBanner: UpdateBannerUi? = null,
    onOpenUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val participant = uiState.snapshot?.profile?.fullName
                        if (!participant.isNullOrBlank()) {
                            Text(
                                text = participant,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !uiState.isRefreshing) {
                        if (uiState.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.dash_refresh),
                            )
                        }
                    }
                    IconButton(onClick = onNavigateToAbout) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = stringResource(R.string.dash_about),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (uiState.isLoading && uiState.snapshot == null) {
            StateScreen(
                title = stringResource(R.string.dash_loading_title),
                message = stringResource(R.string.dash_loading_message),
                themeId = uiState.activeTheme.id,
                mascotState = WidgetMascotState.CHILL_HOLIDAY,
                animate = animate,
                modifier = Modifier.padding(innerPadding),
            )
            return@Scaffold
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = MonevSpacing.Lg, vertical = MonevSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
            ) {
            if (!uiState.errorMessage.isNullOrBlank() && !uiState.sessionExpired) {
                item(key = "error_banner") {
                    ErrorStatusBanner(
                        message = uiState.errorMessage.orEmpty(),
                        onRetry = onRefresh,
                        onDismiss = onDismissError,
                    )
                }
            }

            item(key = "hero") {
                HeroScene(
                    snapshot = uiState.snapshot,
                    activeTheme = uiState.activeTheme,
                    bannerKind = uiState.bannerKind,
                    onReloginRequired = onReloginRequired,
                    onOpenPortal = onOpenPortal,
                    animate = animate,
                )
            }

            item(key = "sync") {
                SyncRow(snapshot = uiState.snapshot)
            }

            if (updateBanner != null) {
                item(key = "update_banner") {
                    UpdateBanner(banner = updateBanner, onOpen = onOpenUpdate, onDismiss = onDismissUpdate)
                }
            }

            val needsAttention = readiness.alarmMissedForMillis != null || !readiness.isComplete
            if (needsAttention) {
                item(key = "attention_header") {
                    SectionHeader(title = stringResource(R.string.dash_section_attention))
                }
                readiness.alarmMissedForMillis?.let { missedAt ->
                    item(key = "alarm_missed") {
                        AlarmMissedCard(missedAt = missedAt, onOpen = onNavigateToSetup)
                    }
                }
                if (!readiness.isComplete) {
                    item(key = "readiness") {
                        ReadinessCard(report = readiness, onOpen = onNavigateToSetup)
                    }
                }
            }

            uiState.snapshot?.let { snapshot ->
                item(key = "progress_header") {
                    SectionHeader(title = stringResource(R.string.dash_section_progress))
                }
                item(key = "progress_card") {
                    InternshipProgressCard(snapshot = snapshot, animate = animate)
                }
                item(key = "history_card") {
                    RecentSevenDaysCard(recentDays = snapshot.recentDays)
                }
            }

            item(key = "more_header") {
                SectionHeader(title = stringResource(R.string.dash_section_more))
            }
            if (BuildConfig.BUDDY_ENABLED) {
                item(key = "friends_entry") {
                    FeatureEntryCard(
                        icon = Icons.Filled.Person,
                        title = stringResource(R.string.dash_friends_title),
                        message = stringResource(R.string.dash_friends_message),
                        onClick = onNavigateToFriends,
                    )
                }
            }
            item(key = "auto_submit_entry") {
                FeatureEntryCard(
                    icon = Icons.AutoMirrored.Filled.Send,
                    title = stringResource(R.string.dash_autosubmit_title),
                    message = stringResource(R.string.dash_autosubmit_message),
                    onClick = onNavigateToAutoSubmit,
                )
            }

            item(key = "personal_header") {
                SectionHeader(title = stringResource(R.string.dash_section_personal))
            }
            item(key = "personalization") {
                PersonalizationCard(
                    themeId = uiState.activeTheme.id,
                    themeName = uiState.activeTheme.name,
                    animate = animate,
                    onPinWidget = onPinWidget,
                    onOpenThemes = onNavigateToThemes,
                )
            }
        }
        }
    }
}

/** One quiet line: when the data was last refreshed, and whether it is the offline copy. */
@Composable
private fun SyncRow(snapshot: DashboardSnapshot?) {
    val formatted = DashboardFormatters.formatLastSynced(snapshot?.lastSyncedEpochMillis ?: 0L)
    val label = if ((snapshot?.lastSyncedEpochMillis ?: 0L) > 0L) {
        stringResource(R.string.dash_last_synced, formatted)
    } else {
        formatted
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (snapshot?.isFromCache == true) {
            StatusChip(text = stringResource(R.string.dash_offline_cache), tone = MonevTone.Warning)
        }
    }
}

@Composable
private fun InternshipProgressCard(snapshot: DashboardSnapshot, animate: Boolean) {
    val target = (snapshot.progressPercent / 100f).coerceIn(0f, 1f)
    var started by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) { started = true }
    val progress by animateFloatAsState(
        targetValue = if (started) target else 0f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "progress-fill",
    )

    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.dash_progress_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = DashboardFormatters.formatPercent(snapshot.progressPercent),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .padding(top = MonevSpacing.Sm)
                .fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            text = stringResource(
                R.string.dash_progress_detail,
                snapshot.completedDays,
                snapshot.totalInternshipDays,
                snapshot.profile.startDate,
                snapshot.profile.endDate,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MonevSpacing.Sm),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            MetricTile(
                label = stringResource(R.string.dash_metric_remaining),
                value = stringResource(R.string.dash_days_value, snapshot.remainingDays),
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = stringResource(R.string.dash_metric_streak),
                value = stringResource(R.string.dash_days_value, snapshot.currentStreak),
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = stringResource(R.string.dash_metric_status),
                value = participantStatusLabel(snapshot.profile.participantStatus),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** The portal reports the status in English capitals; the dashboard shows it in the app's own language. */
@Composable
private fun participantStatusLabel(raw: String): String = when (raw.trim().uppercase()) {
    "ACTIVE" -> stringResource(R.string.dash_status_active)
    "INACTIVE" -> stringResource(R.string.dash_status_inactive)
    "UPCOMING" -> stringResource(R.string.dash_status_upcoming)
    "" -> "-"
    else -> raw
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = MonevSpacing.Sm, vertical = MonevSpacing.Md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun RecentSevenDaysCard(recentDays: List<AttendanceDay>) {
    val palette = LocalMonevStatusPalette.current
    val visibleDays = recentDays.takeLast(7)

    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.dash_history_title),
            style = MaterialTheme.typography.titleSmall,
        )
        if (visibleDays.isEmpty()) {
            Text(
                text = stringResource(R.string.dash_history_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MonevSpacing.Md),
            )
            return@MonevCard
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            visibleDays.forEach { day ->
                val (weekday, dayNum) = DashboardFormatters.formatShortDayLabel(day.date)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = weekday,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        modifier = Modifier
                            .padding(vertical = MonevSpacing.Xs + 2.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.colorFor(day.status)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val icon = when (day.status) {
                            DayStatus.APPROVED -> Icons.Filled.Check
                            DayStatus.ABSENT_OR_REJECTED -> Icons.Filled.Close
                            DayStatus.NEEDS_REVISION -> Icons.Filled.Edit
                            DayStatus.HOLIDAY -> Icons.Filled.DateRange
                            DayStatus.NOT_FILLED -> null
                        }
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = day.status.displayLabel,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Text(
                                text = "-",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    Text(
                        text = dayNum,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
        ) {
            LegendDot(stringResource(R.string.dash_legend_present), palette.approved)
            LegendDot(stringResource(R.string.dash_legend_revision), palette.needsRevision)
            LegendDot(stringResource(R.string.dash_legend_absent), palette.absentOrRejected)
            LegendDot(stringResource(R.string.dash_legend_holiday), palette.holiday)
            LegendDot(stringResource(R.string.dash_legend_empty), palette.notFilled)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Xs),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorStatusBanner(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MonevSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(MonevSpacing.Sm))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.dash_error_retry))
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.dash_error_close),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** How many setup steps are still open, as one calm card with one action. */
@Composable
private fun ReadinessCard(report: ReadinessReport, onOpen: () -> Unit) {
    val colors = MonevTone.Warning.colors()
    MonevCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.container,
        border = null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = colors.content,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dash_readiness_title, report.doneCount, report.totalCount),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.content,
                )
            }
            ChunkyButton(
                text = stringResource(R.string.dash_readiness_action),
                onClick = onOpen,
            )
        }
    }
}

/** An optional feature as one tappable row: an icon, a title, one plain sentence, and a chevron. */
@Composable
private fun FeatureEntryCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    onClick: () -> Unit,
) {
    MonevCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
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
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The one place for the mascot theme and the widget: the current cat, and the two actions that change things. */
@Composable
private fun PersonalizationCard(
    themeId: String,
    themeName: String,
    animate: Boolean,
    onPinWidget: () -> Unit,
    onOpenThemes: () -> Unit,
) {
    MonevCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            MascotView(
                themeId = themeId,
                state = WidgetMascotState.HAPPY_GREEN,
                size = 64.dp,
                animate = animate,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dash_theme_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = themeName, style = MaterialTheme.typography.titleMedium)
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
        ) {
            ChunkyButton(
                text = stringResource(R.string.dash_theme_action),
                onClick = onOpenThemes,
                style = ChunkyButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
            )
            ChunkyButton(
                text = stringResource(R.string.dash_widget_action),
                onClick = onPinWidget,
                style = ChunkyButtonStyle.Outline,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun requestPinMonevWidget(
    context: Context,
    onFallbackMessage: (String) -> Unit,
) {
    val appWidgetManager = AppWidgetManager.getInstance(context)
    val provider = ComponentName(context, MonevWidgetReceiver::class.java)
    if (appWidgetManager.isRequestPinAppWidgetSupported) {
        val requested = appWidgetManager.requestPinAppWidget(provider, null, null)
        if (!requested) {
            onFallbackMessage(context.getString(R.string.dash_widget_fallback_long_press))
        }
    } else {
        onFallbackMessage(context.getString(R.string.dash_widget_fallback_unsupported))
    }
}

private fun openMonevPortal(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(MONEV_PORTAL_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        // Ignore if no browser installed.
    }
}
