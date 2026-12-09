package id.monev.widget.ui.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.domain.usecase.ReadinessId
import id.monev.widget.domain.usecase.ReadinessItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Checklist shown once after the first login and reachable later from the dashboard. It is not a gate: every
 * step has a reason, a verified status where Android allows one, and "Nanti" is always available.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    viewModel: ReadinessViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // After the system has refused the notification dialog once, only the settings page can still grant it.
    var notificationDeniedOnce by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) notificationDeniedOnce = true
        viewModel.refresh()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text("Siapkan Pengingat", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Biar pengingat benar-benar berbunyi",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            "Tujuan utama MonevWidget adalah mengingatkanmu absen. Beberapa pengaturan HP menentukan apakah pengingat itu jalan atau dimatikan sistem.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            "${report.doneCount} dari ${report.totalCount} siap",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        LinearProgressIndicator(
                            progress = { if (report.totalCount == 0) 1f else report.doneCount.toFloat() / report.totalCount },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            report.alarmMissedForMillis?.let { missedAt ->
                item(key = "alarm_missed") { AlarmMissedCard(missedAt = missedAt, onOpen = null) }
            }

            items(report.items, key = { it.id.name }) { item ->
                StepCard(
                    item = item,
                    onAction = {
                        when (item.id) {
                            ReadinessId.NOTIFICATIONS ->
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationDeniedOnce) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    SetupActions.openNotificationSettings(context)
                                }
                            ReadinessId.EXACT_ALARMS -> SetupActions.openExactAlarmSettings(context)
                            ReadinessId.BATTERY -> SetupActions.requestIgnoreBatteryOptimizations(context)
                            ReadinessId.AUTOSTART -> SetupActions.openAutostartSettings(context, report.manufacturer)
                        }
                    },
                    onConfirm = if (item.id == ReadinessId.AUTOSTART) viewModel::acknowledgeAutostart else null,
                )
            }

            item(key = "finish") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (report.isComplete) {
                        Button(
                            onClick = {
                                viewModel.markSetupSeen()
                                onDone()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Selesai") }
                    } else {
                        OutlinedButton(
                            onClick = {
                                viewModel.markSetupSeen()
                                onDone()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Nanti") }
                        Text(
                            "Kamu tetap bisa memakai aplikasi. Selama ada langkah yang belum siap, dashboard akan menampilkan kartu kesiapan.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    item: ReadinessItem,
    onAction: () -> Unit,
    onConfirm: (() -> Unit)?,
) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    text = when {
                        item.done -> "Siap"
                        item.verifiable -> "Perlu diatur"
                        else -> "Perlu kamu atur"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (item.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(item.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!item.done) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onAction) { Text(if (item.verifiable) "Atur sekarang" else "Buka pengaturan") }
                    if (onConfirm != null) {
                        OutlinedButton(onClick = onConfirm) { Text("Sudah saya atur") }
                    }
                }
            }
        }
    }
}

/** The real test: permissions can all be granted and the system can still drop the alarm. */
@Composable
internal fun AlarmMissedCard(missedAt: Long, onOpen: (() -> Unit)?) {
    val whenText = remember(missedAt) {
        DateTimeFormatter.ofPattern("d MMM HH:mm", Locale("id", "ID"))
            .format(Instant.ofEpochMilli(missedAt).atZone(ZoneId.systemDefault()))
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Pengingat $whenText tidak menyala",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                "Kalau HP tidak sedang mati, sistem kemungkinan mematikan alarm di latar belakang. Periksa langkah baterai dan latar belakang. Peringatan ini hilang sendiri begitu alarm berikutnya menyala.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (onOpen != null) {
                OutlinedButton(onClick = onOpen) { Text("Periksa pengaturan") }
            }
        }
    }
}
