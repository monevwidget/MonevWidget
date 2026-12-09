package id.monev.widget.ui.themes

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.ui.theme.LocalMonevStatusPalette

/** Screen displaying all built-in and donation-unlocked widget/app themes with Lottie previews. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeStoreScreen(
    viewModel: ThemeStoreViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var previewTheme by remember { mutableStateOf<ThemePack?>(null) }

    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearUserMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Tema & Dukungan",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Kembali",
                        )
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
            if (!uiState.isPublicKeyConfigured) {
                item(key = "key_warning") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = "Build ini belum dikonfigurasi dengan public key Ed25519; pembayaran QRIS dinonaktifkan sementara.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
            }

            if (uiState.isSupporter) {
                item(key = "donation_cta") {
                    SupportBannerCard(
                        isSupporter = true,
                        onOpenDonation = viewModel::openDonationSheet,
                    )
                }
            } else {
                item(key = "bundle") {
                    BundleCard(
                        themes = uiState.bundleThemes,
                        onPreview = { previewTheme = it },
                        onOpenDonation = viewModel::openDonationSheet,
                    )
                }
            }

            items(uiState.visibleThemes, key = { it.id }) { pack ->
                ThemePackCard(
                    pack = pack,
                    isActive = pack.id == uiState.activeThemeId,
                    isSelecting = uiState.isSelectingTheme,
                    onSelectTheme = { viewModel.selectTheme(pack.id) },
                    onUnlockTheme = viewModel::openDonationSheet,
                )
            }
        }
    }

    previewTheme?.let { pack ->
        ThemePreviewDialog(
            pack = pack,
            onDismiss = { previewTheme = null },
            onOpenDonation = {
                previewTheme = null
                viewModel.openDonationSheet()
            },
        )
    }

    uiState.donationSheet?.let { sheetState ->
        DonationQrSheet(
            sheetState = sheetState,
            isPublicKeyConfigured = uiState.isPublicKeyConfigured,
            onRetryCreateOrder = viewModel::startDonation,
            onCheckStatusNow = viewModel::checkDonationStatusNow,
            onDismiss = viewModel::dismissDonationSheet,
        )
    }
}

/** One card for the whole paid set: previews of every theme, one price, one button. */
@Composable
private fun BundleCard(
    themes: List<ThemePack>,
    onPreview: (ThemePack) -> Unit,
    onOpenDonation: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Paket Semua Tema",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = "Rp10.000, sekali bayar untuk ${themes.size} tema animasi. Ketuk tema untuk melihat pratinjaunya.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                themes.forEach { pack ->
                    BundlePreviewTile(
                        pack = pack,
                        onClick = { onPreview(pack) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Button(onClick = onOpenDonation, modifier = Modifier.fillMaxWidth()) {
                Text("Traktir Kopi Rp10.000, buka semua tema")
            }
            Text(
                text = "Setelah dibuka, kamu bebas memilih tema mana pun. Lisensi diverifikasi secara kriptografis (Ed25519) dan tersimpan permanen.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BundlePreviewTile(
    pack: ThemePack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset(pack.lottieAssetName ?: "themes/default_cat.json"),
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LottieAnimation(
                composition = composition,
                iterations = LottieConstants.IterateForever,
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = pack.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/** Try-before-you-buy: a large animated preview. It never opens the payment sheet by itself. */
@Composable
private fun ThemePreviewDialog(
    pack: ThemePack,
    onDismiss: () -> Unit,
    onOpenDonation: () -> Unit,
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset(pack.lottieAssetName ?: "themes/default_cat.json"),
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pack.name) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LottieAnimation(
                    composition = composition,
                    iterations = LottieConstants.IterateForever,
                    modifier = Modifier.size(180.dp),
                )
                Text(pack.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Termasuk dalam Paket Semua Tema (Rp10.000).",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onOpenDonation) { Text("Buka semua tema") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Tutup") }
        },
    )
}

@Composable
private fun SupportBannerCard(
    isSupporter: Boolean,
    onOpenDonation: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (isSupporter) "Terima kasih, kamu supporter!" else "Traktir Kopi Rp10.000",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isSupporter) {
                    "Semua tema sudah terbuka permanen. Lisensi diverifikasi secara kriptografis (Ed25519) di perangkat ini."
                } else {
                    "Sekali bayar via QRIS Mayar.id untuk membuka semua karakter Lottie & sprite widget. Lisensi diverifikasi secara kriptografis (Ed25519) dan tersimpan permanen."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (!isSupporter) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onOpenDonation) {
                    Text("Traktir Kopi Rp10.000")
                }
            }
        }
    }
}

@Composable
private fun ThemePackCard(
    pack: ThemePack,
    isActive: Boolean,
    isSelecting: Boolean,
    onSelectTheme: () -> Unit,
    onUnlockTheme: () -> Unit,
) {
    val palette = LocalMonevStatusPalette.current
    val accentColor = remember(pack.accentColorHex) {
        try {
            Color(android.graphics.Color.parseColor(pack.accentColorHex))
        } catch (_: Exception) {
            palette.approved
        }
    }
    val assetName = pack.lottieAssetName ?: "themes/default_cat.json"
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(assetName))

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isActive) {
            BorderStroke(2.dp, palette.approved)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.12f),
                modifier = Modifier.size(84.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    LottieAnimation(
                        composition = composition,
                        iterations = LottieConstants.IterateForever,
                        modifier = Modifier.size(72.dp),
                    )
                    if (!pack.isUnlocked) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(24.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Terkunci",
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                    Text(
                        text = pack.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (isActive) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Tema aktif",
                            tint = palette.approved,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = pack.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        // No price on a theme card: the one price lives on the bundle card.
                        Text(
                            text = if (pack.tier == ThemeTier.FREE) "Gratis" else "Supporter",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    when {
                        isActive -> {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Text("Dipakai")
                            }
                        }

                        pack.isUnlocked -> {
                            FilledTonalButton(
                                onClick = onSelectTheme,
                                enabled = !isSelecting,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            ) {
                                Text("Pakai Tema")
                            }
                        }

                        else -> {
                            Button(
                                onClick = onUnlockTheme,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buka Tema")
                            }
                        }
                    }
                }
            }
        }
    }
}
