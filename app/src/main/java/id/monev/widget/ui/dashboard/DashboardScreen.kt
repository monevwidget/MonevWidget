package id.monev.widget.ui.dashboard

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import id.monev.widget.domain.model.AttendanceDay
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.ui.theme.LocalMonevStatusPalette
import id.monev.widget.widget.MonevWidgetReceiver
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

/** Main internship dashboard displaying status hero, stats, 7-day history, and platform helpers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToThemes: () -> Unit,
    onNavigateToFriends: () -> Unit,
    onNavigateToAutoSubmit: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onReloginRequired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var hasNotificationPermission by remember {
        mutableStateOf(checkNotificationPermission(context))
    }
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(checkIgnoringBatteryOptimizations(context))
    }
    var batteryBannerDismissed by rememberSaveable { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Izin notifikasi ditolak. Aktifkan di Setelan agar pengingat absen muncul.")
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.recheckPlatformPermissions()
        hasNotificationPermission = checkNotificationPermission(context)
        isIgnoringBatteryOpt = checkIgnoringBatteryOptimizations(context)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "MonevWidget",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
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
                    IconButton(
                        onClick = { viewModel.refresh(forceRefresh = true) },
                        enabled = !uiState.isRefreshing,
                    ) {
                        if (uiState.isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Sinkronkan data",
                            )
                        }
                    }
                    IconButton(onClick = onNavigateToThemes) {
                        Icon(
                            imageVector = Icons.Filled.Face,
                            contentDescription = "Tema dan Donasi",
                        )
                    }
                    IconButton(onClick = onNavigateToAbout) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = "Tentang Aplikasi",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (uiState.isLoading && uiState.snapshot == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Memuat data magang...",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!uiState.errorMessage.isNullOrBlank() && !uiState.sessionExpired) {
                item(key = "error_banner") {
                    ErrorStatusBanner(
                        message = uiState.errorMessage.orEmpty(),
                        onRetry = { viewModel.refresh(forceRefresh = true) },
                        onDismiss = { viewModel.dismissError() },
                    )
                }
            }

            item(key = "hero_card") {
                HeroStatusCard(
                    snapshot = uiState.snapshot,
                    activeTheme = uiState.activeTheme,
                    bannerKind = uiState.bannerKind,
                    onReloginRequired = onReloginRequired,
                    onOpenPortal = { openMonevPortal(context) },
                    onOpenThemes = onNavigateToThemes,
                )
            }

            item(key = "sync_badge") {
                SyncAndCacheRow(snapshot = uiState.snapshot)
            }

            uiState.snapshot?.let { snapshot ->
                item(key = "progress_card") {
                    InternshipProgressCard(snapshot = snapshot)
                }

                item(key = "history_card") {
                    RecentSevenDaysCard(recentDays = snapshot.recentDays)
                }
            }

            if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item(key = "notif_prompt") {
                    NotificationPermissionCard(
                        onRequestPermission = {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                }
            }

            if (!uiState.canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item(key = "exact_alarm_prompt") {
                    ExactAlarmHelperCard(
                        onOpenAlarmSettings = { openExactAlarmSettings(context) },
                    )
                }
            }

            if (!isIgnoringBatteryOpt && !batteryBannerDismissed) {
                item(key = "battery_helper") {
                    BatteryOptimizationHelperCard(
                        manufacturer = Build.MANUFACTURER.orEmpty(),
                        onOpenBatterySettings = { openBatteryOptimizationSettings(context) },
                        onDismiss = { batteryBannerDismissed = true },
                    )
                }
            }

            item(key = "friends_entry") {
                FriendsEntryCard(onOpen = onNavigateToFriends)
            }

            item(key = "auto_submit_entry") {
                AutoSubmitEntryCard(onOpen = onNavigateToAutoSubmit)
            }

            item(key = "widget_and_nav") {
                QuickActionsCard(
                    onPinWidget = {
                        requestPinMonevWidget(context) { fallbackMessage ->
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(fallbackMessage)
                            }
                        }
                    },
                    onOpenThemes = onNavigateToThemes,
                    onOpenAbout = onNavigateToAbout,
                )
            }
        }
    }
}

@Composable
private fun AutoSubmitEntryCard(onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Auto-Input 23:50",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Jaring pengaman kalau lupa absen: tulis laporan hari ini, kamu diingatkan pukul 23:30, dan draft dikirim pukul 23:50 hanya jika kamu mengaktifkannya.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onOpen) {
                Text("Atur Auto-Input")
            }
        }
    }
}

@Composable
private fun FriendsEntryCard(onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Tracking Teman",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Lihat siapa yang sudah absen hari ini dan colek temanmu yang lupa. Opsional dan butuh persetujuan kedua pihak.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onOpen) {
                Text("Buka Tracking Teman")
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    snapshot: DashboardSnapshot?,
    activeTheme: ThemePack,
    bannerKind: DashboardBannerKind,
    onReloginRequired: () -> Unit,
    onOpenPortal: () -> Unit,
    onOpenThemes: () -> Unit,
) {
    val palette = LocalMonevStatusPalette.current
    val (bannerColor, bannerTitle, bannerSubtitle) = when (bannerKind) {
        DashboardBannerKind.SESSION_EXPIRED -> Triple(
            palette.notFilled,
            "Sesi Habis — Login Ulang",
            "Token SIAPkerja atau cookie WAF sudah kedaluwarsa. Login ulang agar widget & pengingat tetap sinkron.",
        )

        DashboardBannerKind.HOLIDAY -> {
            val holidayName = snapshot?.today?.holidayName
            Triple(
                palette.holiday,
                if (holidayName.isNullOrBlank()) "Hari Ini Libur" else "Libur: $holidayName",
                "Tidak ada kewajiban absen harian hari ini. Selamat beristirahat!",
            )
        }

        DashboardBannerKind.NEEDS_REVISION -> Triple(
            palette.needsRevision,
            "Logbook Perlu Perbaikan",
            "Ada catatan revisi pada logbook hari ini. Segera perbaiki di portal Monev.",
        )

        DashboardBannerKind.CHECKED_IN -> Triple(
            palette.approved,
            "Sudah Absen Hari Ini",
            "Laporan kehadiran hari ini telah tercatat. Widget otomatis hijau & pengingat malam dihentikan.",
        )

        DashboardBannerKind.ABSENT_OR_NOT_FILLED -> Triple(
            palette.absentOrRejected,
            "Belum Absen Hari Ini",
            "Jangan lupa isi absen & logbook harian sebelum pukul 23:59 WIB.",
        )
    }

    val assetName = activeTheme.lottieAssetName ?: "themes/default_cat.json"
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(assetName))

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, bannerColor.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = bannerColor.copy(alpha = 0.12f),
                    modifier = Modifier.size(96.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        LottieAnimation(
                            composition = composition,
                            iterations = LottieConstants.IterateForever,
                            modifier = Modifier.size(84.dp),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val company = snapshot?.profile?.companyName
                    val role = snapshot?.profile?.positionName
                    Text(
                        text = company ?: "Peserta MagangHub",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!role.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = role,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        onClick = onOpenThemes,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Tema: ${activeTheme.name}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            Surface(
                color = bannerColor,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = bannerTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = bannerSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.92f),
                    )
                    if (bannerKind == DashboardBannerKind.SESSION_EXPIRED) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onReloginRequired,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = bannerColor,
                            ),
                        ) {
                            Text(
                                text = "Login Ulang SIAPkerja",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else if (bannerKind == DashboardBannerKind.ABSENT_OR_NOT_FILLED ||
                        bannerKind == DashboardBannerKind.NEEDS_REVISION
                    ) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onOpenPortal,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = bannerColor,
                            ),
                        ) {
                            Text(
                                text = "Buka Portal Monev",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncAndCacheRow(snapshot: DashboardSnapshot?) {
    val palette = LocalMonevStatusPalette.current
    val lastSyncedLabel = DashboardFormatters.formatLastSynced(snapshot?.lastSyncedEpochMillis ?: 0L)
    val isFromCache = snapshot?.isFromCache == true

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Terakhir diperbarui: $lastSyncedLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (isFromCache) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.needsRevision.copy(alpha = 0.14f),
            ) {
                Text(
                    text = "Cache Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.needsRevision,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun InternshipProgressCard(snapshot: DashboardSnapshot) {
    val palette = LocalMonevStatusPalette.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Progres Magang",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = DashboardFormatters.formatPercent(snapshot.progressPercent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.approved,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (snapshot.progressPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = palette.approved,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${snapshot.completedDays} dari ${snapshot.totalInternshipDays} hari selesai (${snapshot.profile.startDate} s/d ${snapshot.profile.endDate})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricBox(
                    label = "Sisa Hari",
                    value = "${snapshot.remainingDays} hari",
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "Streak Absen",
                    value = "${snapshot.currentStreak} hari",
                    modifier = Modifier.weight(1f),
                )
                MetricBox(
                    label = "Status",
                    value = snapshot.profile.participantStatus.ifBlank { "-" },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RecentSevenDaysCard(recentDays: List<AttendanceDay>) {
    val palette = LocalMonevStatusPalette.current
    val visibleDays = recentDays.takeLast(7)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(
                text = "Riwayat 7 Hari Terakhir",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (visibleDays.isEmpty()) {
                Text(
                    text = "Belum ada riwayat absen 7 hari terakhir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    visibleDays.forEach { day ->
                        val (weekday, dayNum) = DashboardFormatters.formatShortDayLabel(day.date)
                        val dayColor = palette.colorFor(day.status)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = weekday,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(dayColor),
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
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Text(
                                        text = "-",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = dayNum,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusLegendDot("Hadir", palette.approved)
                    StatusLegendDot("Revisi", palette.needsRevision)
                    StatusLegendDot("Absen", palette.absentOrRejected)
                    StatusLegendDot("Libur", palette.holiday)
                    StatusLegendDot("Kosong", palette.notFilled)
                }
            }
        }
    }
}

@Composable
private fun StatusLegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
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
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) {
                Text("Muat Ulang")
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Tutup",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun NotificationPermissionCard(onRequestPermission: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Aktifkan Izin Notifikasi",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "Diperlukan untuk pengingat absen jam 17:00 WIB dan pantauan per jam 18:00–23:00.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Button(onClick = onRequestPermission) {
                Text("Izinkan")
            }
        }
    }
}

@Composable
private fun ExactAlarmHelperCard(onOpenAlarmSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Izin Alarm Tepat Waktu Belum Aktif",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Aktifkan 'Alarms & reminders' agar pengingat absen berbunyi tepat jam 17:00 WIB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Button(onClick = onOpenAlarmSettings) {
                Text("Setelan")
            }
        }
    }
}

@Composable
private fun BatteryOptimizationHelperCard(
    manufacturer: String,
    onOpenBatterySettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val oemLower = manufacturer.lowercase(Locale.ROOT)
    val oemHint = when {
        "xiaomi" in oemLower || "redmi" in oemLower || "poco" in oemLower ->
            "Khusus Xiaomi/MIUI/HyperOS: aktifkan 'Autostart' & pilih 'No restrictions (Tidak dibatasi)' di Battery Saver."

        "oppo" in oemLower || "realme" in oemLower || "oneplus" in oemLower ->
            "Khusus Oppo/ColorOS/Realme: aktifkan 'Allow background activity' & 'Auto-launch' di Pengaturan Aplikasi."

        "vivo" in oemLower || "iqoo" in oemLower ->
            "Khusus Vivo/FuntouchOS: atur baterai ke 'High background power consumption' & aktifkan Autostart."

        else ->
            "Pada HP Xiaomi/Oppo/Vivo, nonaktifkan pembatasan baterai (Unrestricted) dan aktifkan Autostart agar alarm 17:00–23:00 tidak tertunda Doze."
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Optimasi Baterai & Alarm Latar Belakang",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Sembunyikan tips baterai",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = oemHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = onOpenBatterySettings) {
                Text("Buka Setelan Baterai")
            }
        }
    }
}

@Composable
private fun QuickActionsCard(
    onPinWidget: () -> Unit,
    onOpenThemes: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Widget & Personalisasi",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Button(
                onClick = onPinWidget,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Filled.AddCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Pasang Widget ke Homescreen")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpenThemes,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Tema & Donasi")
                }
                OutlinedButton(
                    onClick = onOpenAbout,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Tentang & SHA-256")
                }
            }
        }
    }
}

private fun checkNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun checkIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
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
            onFallbackMessage("Tekan lama layar beranda -> Widget -> pilih Monev MagangHub.")
        }
    } else {
        onFallbackMessage("Launcher tidak mendukung pin otomatis. Tambahkan lewat menu Widget homescreen.")
    }
}

private fun openExactAlarmSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }
    launchSettingsSafe(context, intent)
}

private fun openBatteryOptimizationSettings(context: Context) {
    val primary = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    launchSettingsSafe(context, primary)
}

private fun launchSettingsSafe(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
            // No settings handler available on this device.
        }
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
