package id.monev.widget.ui.friends

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendRequest
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.usecase.BuddyInvite
import id.monev.widget.domain.usecase.BuddyStatusLogic
import id.monev.widget.ui.theme.LocalMonevStatusPalette
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

private const val WHATSAPP_PACKAGE = "com.whatsapp"

/** Opt-in friend tracking: who has filled today's report, with a one-tap WhatsApp nudge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(
    viewModel: FriendsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmDisable by rememberSaveable { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf<Friend?>(null) }

    LaunchedEffect(uiState.message) {
        val message = uiState.message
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
                title = {
                    Text(
                        text = "Tracking Teman",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (uiState.buddy.isEnabled) {
                        IconButton(onClick = viewModel::refresh, enabled = !uiState.isWorking) {
                            if (uiState.isWorking) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = "Perbarui")
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val profile = uiState.buddy.profile
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profile == null) {
                item(key = "enable") {
                    EnableCard(isWorking = uiState.isWorking, onEnable = viewModel::enable)
                }
            } else {
                item(key = "my_code") {
                    MyCodeCard(
                        profile = profile,
                        friendCount = uiState.buddy.friends.size,
                        onShare = { shareInvite(context, profile) },
                    )
                }
                item(key = "add") {
                    AddFriendCard(isWorking = uiState.isWorking, onAdd = viewModel::addFriend)
                }
                if (uiState.buddy.pending.isNotEmpty()) {
                    item(key = "pending_title") {
                        Text("Permintaan masuk", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    items(uiState.buddy.pending, key = { "pending_${it.fromHandle}" }) { request ->
                        PendingRow(
                            request = request,
                            enabled = !uiState.isWorking,
                            onAccept = { viewModel.respond(request.fromHandle, true) },
                            onDecline = { viewModel.respond(request.fromHandle, false) },
                        )
                    }
                }
                item(key = "friends_title") {
                    Text("Teman", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (uiState.buddy.friends.isEmpty()) {
                    item(key = "friends_empty") {
                        Text(
                            text = "Belum ada teman. Bagikan kode undanganmu atau masukkan kode temanmu di atas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(uiState.buddy.friends, key = { "friend_${it.handle}" }) { friend ->
                    val now = ZonedDateTime.now(uiState.zoneId)
                    FriendRow(
                        friend = friend,
                        now = now,
                        canNudge = BuddyStatusLogic.shouldNudge(friend, now, uiState.isWorkDay),
                        onNudge = { nudgeViaWhatsApp(context, friend) },
                        onRemove = { confirmUnlink = friend },
                    )
                }
                item(key = "leave") {
                    TextButton(onClick = { confirmDisable = true }, enabled = !uiState.isWorking) {
                        Text("Nonaktifkan & hapus data saya")
                    }
                }
            }
        }
    }

    confirmUnlink?.let { friend ->
        AlertDialog(
            onDismissRequest = { confirmUnlink = null },
            title = { Text("Hapus ${friend.nickname}?") },
            text = { Text("Kalian tidak akan saling melihat status lagi. Tautan dihapus di kedua sisi.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.unlink(friend.handle)
                    confirmUnlink = null
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { confirmUnlink = null }) { Text("Batal") } },
        )
    }

    if (confirmDisable) {
        AlertDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text("Nonaktifkan Tracking Teman?") },
            text = { Text("Akun dan semua tautan temanmu dihapus dari server. Kamu bisa mengaktifkannya lagi nanti dengan kode baru.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.disable()
                    confirmDisable = false
                }) { Text("Nonaktifkan") }
            },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun EnableCard(isWorking: Boolean, onEnable: (String) -> Unit) {
    var nickname by rememberSaveable { mutableStateOf("") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Lihat siapa yang sudah absen",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "Saling tambah teman magang, lalu lihat status absen hari ini dan colek temanmu yang lupa. Gratis sampai 5 teman.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "Yang dikirim ke server hanya: nama panggilan, status hari ini (sudah/belum absen, libur, revisi), streak, dan tanggal. " +
                    "Token dan data SIAPkerja tidak pernah dikirim. Pertemanan harus disetujui kedua pihak.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it.take(24) },
                label = { Text("Nama panggilan") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onEnable(nickname) },
                enabled = !isWorking && nickname.isNotBlank(),
            ) {
                Text("Aktifkan Tracking Teman")
            }
        }
    }
}

@Composable
private fun MyCodeCard(profile: BuddyProfile, friendCount: Int, onShare: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Kode undanganmu (${profile.nickname})", style = MaterialTheme.typography.labelMedium)
            Text(
                text = BuddyInvite.format(profile.handle),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "$friendCount/${profile.friendLimit} teman" + if (profile.supporter) " (supporter)" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onShare) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Bagikan kode")
            }
        }
    }
}

@Composable
private fun AddFriendCard(isWorking: Boolean, onAdd: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tambah teman", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.take(16) },
                label = { Text("Kode undangan teman (MN-XXXX-XXXX)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onAdd(code)
                    code = ""
                },
                enabled = !isWorking && code.isNotBlank(),
            ) {
                Text("Kirim permintaan")
            }
        }
    }
}

@Composable
private fun PendingRow(request: FriendRequest, enabled: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(request.nickname, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "ingin berteman denganmu",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onAccept, enabled = enabled) { Text("Terima") }
            OutlinedButton(onClick = onDecline, enabled = enabled) { Text("Tolak") }
        }
    }
}

@Composable
private fun FriendRow(
    friend: Friend,
    now: ZonedDateTime,
    canNudge: Boolean,
    onNudge: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalMonevStatusPalette.current
    val status = BuddyStatusLogic.effectiveStatus(friend, now.toLocalDate())
    val (color, label) = when (status) {
        FriendStatus.FILLED -> palette.approved to "Sudah absen"
        FriendStatus.NOT_FILLED -> palette.absentOrRejected to "Belum absen"
        FriendStatus.HOLIDAY -> palette.holiday to "Libur"
        FriendStatus.REVISION -> palette.needsRevision to "Perlu revisi"
        FriendStatus.UNKNOWN -> palette.notFilled to "Belum ada kabar hari ini"
    }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(color)
                Column(modifier = Modifier.weight(1f)) {
                    Text(friend.nickname, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = label + if (friend.streak > 0 && status == FriendStatus.FILLED) " · streak ${friend.streak}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    friend.updatedAtIso?.let { iso ->
                        Text(
                            text = "Diperbarui ${relativeTime(iso, now)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(onClick = onRemove) { Text("Hapus") }
            }
            if (canNudge) {
                FilledTonalButton(onClick = onNudge) { Text("Colek via WhatsApp") }
            }
        }
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(14.dp)
            .background(color, CircleShape),
    )
}

private fun relativeTime(iso: String, now: ZonedDateTime): String {
    val then = runCatching { Instant.parse(iso) }.getOrNull() ?: return "-"
    val minutes = Duration.between(then, now.toInstant()).toMinutes()
    return when {
        minutes < 1 -> "baru saja"
        minutes < 60 -> "$minutes menit lalu"
        minutes < 24 * 60 -> "${minutes / 60} jam lalu"
        else -> "${minutes / (24 * 60)} hari lalu"
    }
}

private fun shareInvite(context: Context, profile: BuddyProfile) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.inviteText(profile))
    }
    context.startActivity(Intent.createChooser(send, "Bagikan kode undangan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** One tap: opens WhatsApp with the message ready (the user picks the chat), or any share target if WhatsApp is absent. */
private fun nudgeViaWhatsApp(context: Context, friend: Friend) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, BuddyStatusLogic.nudgeText(friend))
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(Intent(send).setPackage(WHATSAPP_PACKAGE))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent.createChooser(send, "Colek teman").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
