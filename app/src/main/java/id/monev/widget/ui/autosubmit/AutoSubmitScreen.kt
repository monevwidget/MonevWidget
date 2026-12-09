package id.monev.widget.ui.autosubmit

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.usecase.AutoSubmitGuard

private const val DECLARATION =
    "Saya menyatakan telah meninjau dan memastikan isian laporan ini sudah benar"

/** Opt-in settings and same-day draft editor for the 23:50 safety net. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoSubmitScreen(
    viewModel: AutoSubmitViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPlatform() }
    LaunchedEffect(state.message) {
        val message = state.message
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Auto-Input 23:50", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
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
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Jaring pengaman kalau lupa absen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Kamu menulis laporan hari ini di sini. Pukul 23:30 kamu diingatkan dan bisa kirim sekarang, edit, atau lewati. " +
                                "Kalau absen masih kosong pukul 23:50, draft itu dikirim atas namamu. Hanya draft yang kamu tulis untuk hari ini yang pernah dikirim: " +
                                "tidak ada template yang diulang antar hari. Lokasi tidak dikirim.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            item(key = "toggle") {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Aktifkan auto-input", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    if (state.settings.enabled) "Aktif" else "Mati (default)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.settings.enabled,
                                onCheckedChange = { on -> if (on) viewModel.requestEnable() else viewModel.disable() },
                            )
                        }
                        if (!state.canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Text(
                                "Alarm tepat waktu belum diizinkan, jadi pengiriman pukul 23:50 tidak bisa dijamin dan tidak akan diaktifkan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }) { Text("Buka pengaturan alarm") }
                        }
                        if (state.settings.enabled) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Lewati hari ini (${state.today})", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = state.settings.skipDate == state.today,
                                    onCheckedChange = viewModel::setSkipToday,
                                )
                            }
                        }
                        state.settings.lastResultSummary?.let {
                            Text("Terakhir: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item(key = "draft") {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Draft laporan untuk ${state.today}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        DraftTextField("Uraian aktivitas", state.activityLog) { viewModel.onFieldChange(DraftField.ACTIVITY, it) }
                        DraftTextField("Pembelajaran yang diperoleh", state.lessonLearned) { viewModel.onFieldChange(DraftField.LESSON, it) }
                        DraftTextField("Kendala yang dialami", state.obstacles) { viewModel.onFieldChange(DraftField.OBSTACLES, it) }
                        Text(
                            if (state.draftSaved) "Tersimpan." else "Belum disimpan.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = viewModel::saveDraft) { Text("Simpan draft") }
                            OutlinedButton(onClick = viewModel::runDryRun, enabled = !state.isRunningDryRun) {
                                Text(if (state.isRunningDryRun) "Memeriksa..." else "Uji coba (tidak mengirim)")
                            }
                        }
                        FilledTonalButton(onClick = viewModel::requestSend, enabled = !state.isSending) {
                            if (state.isSending) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Mengirim...")
                            } else {
                                Text("Kirim sekarang (nyata)")
                            }
                        }
                        Text(
                            "Mengirim absen dan laporan ke Monev saat ini juga, lewat jalur yang sama dengan pengiriman otomatis.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            state.sendResult?.let { report ->
                item(key = "send_result") { SendResultCard(report) }
            }

            state.dryRun?.let { report ->
                item(key = "dry_run") { DryRunCard(report) }
            }
        }
    }

    if (state.showSendConfirm) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSendConfirm,
            title = { Text("Kirim ke Monev sekarang?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Ini mengirim absen \"Hadir\" dan laporan untuk ${state.today} SEKARANG. Setelah terkirim, perubahan dilakukan lewat portal.")
                    Text("Uraian aktivitas:", fontWeight = FontWeight.Bold)
                    Text(state.activityLog.trim())
                    Text("Pembelajaran yang diperoleh:", fontWeight = FontWeight.Bold)
                    Text(state.lessonLearned.trim())
                    Text("Kendala yang dialami:", fontWeight = FontWeight.Bold)
                    Text(state.obstacles.trim())
                    Text("Lokasi tidak dikirim.", style = MaterialTheme.typography.labelMedium)
                    Text("\"$DECLARATION\" — dengan menekan Kirim, kamu menyatakan hal yang sama.", style = MaterialTheme.typography.labelMedium)
                }
            },
            confirmButton = { TextButton(onClick = viewModel::confirmSend) { Text("Kirim sekarang") } },
            dismissButton = { TextButton(onClick = viewModel::dismissSendConfirm) { Text("Batal") } },
        )
    }

    if (state.showDisclaimer) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDisclaimer,
            title = { Text("Baca dulu sebelum mengaktifkan") },
            text = {
                Text(
                    "Auto-input mengirim absen dan laporan harian atas namamu pukul 23:50 bila kamu lupa, memakai draft yang KAMU tulis untuk hari itu.\n\n" +
                        "Hanya dikirim jika: absen hari ini belum tercatat, bukan hari libur, draft untuk hari ini dan tiap kolom minimal ${AutoSubmitGuard.MIN_FIELD_LENGTH} karakter, " +
                        "teksnya berbeda dari laporan terakhir, dan kamu tidak memilih lewati.\n\n" +
                        "Portal Monev meminta pernyataan: \"$DECLARATION\". Dengan mengaktifkan ini kamu menyatakan hal yang sama untuk draft yang kamu simpan. " +
                        "Kamu tetap bertanggung jawab penuh atas isinya. Jangan aktifkan bila di hari itu kamu tidak bekerja atau isi draft tidak benar.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmEnable) { Text("Saya mengerti, aktifkan") } },
            dismissButton = { TextButton(onClick = viewModel::dismissDisclaimer) { Text("Batal") } },
        )
    }
}

@Composable
private fun DraftTextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = {
            val count = value.trim().length
            Text(
                "$count/${AutoSubmitGuard.MIN_FIELD_LENGTH} karakter minimal",
                color = if (count >= AutoSubmitGuard.MIN_FIELD_LENGTH) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Outcome of a real send. A failure shows everything needed to report it: HTTP status, server message, request id. */
@Composable
private fun SendResultCard(report: AutoSubmitReport) {
    val container = when (report) {
        is AutoSubmitReport.Submitted -> MaterialTheme.colorScheme.primaryContainer
        is AutoSubmitReport.Failed -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (report) {
                is AutoSubmitReport.Submitted -> {
                    Text("Berhasil dikirim", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Absen dan laporan ${report.date} tercatat di Monev" + if (report.verified) " (dipastikan dengan membaca ulang)." else ".",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                is AutoSubmitReport.Failed -> {
                    Text("GAGAL", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(report.message, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Jenis: ${report.kind.name}. Sisa waktu hari ini: ${report.secondsLeft / 60} menit.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                is AutoSubmitReport.Skipped -> {
                    Text("Tidak dikirim", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(report.reason.message, style = MaterialTheme.typography.bodySmall)
                }
                is AutoSubmitReport.DryRun -> Text("Uji coba selesai, tidak ada yang dikirim.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DryRunCard(report: AutoSubmitReport) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (report) {
                is AutoSubmitReport.DryRun -> {
                    Text("Uji coba lolos. Tidak ada yang dikirim.", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    report.checks.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Text("Yang akan dikirim:", style = MaterialTheme.typography.labelMedium)
                    Text(report.requestBody, style = MaterialTheme.typography.bodySmall)
                }
                is AutoSubmitReport.Skipped -> {
                    Text("Tidak akan dikirim", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(report.reason.message, style = MaterialTheme.typography.bodySmall)
                }
                is AutoSubmitReport.Failed -> {
                    Text("Pemeriksaan gagal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(report.message, style = MaterialTheme.typography.bodySmall)
                }
                is AutoSubmitReport.Submitted -> Text("Terkirim.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
