package id.monev.widget.ui.themes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.ui.theme.LocalMonevStatusPalette
import java.text.NumberFormat
import java.util.Locale

private val PAID_TIERS = listOf(
    ThemeTier.ESTEH_5K,
    ThemeTier.KOPI_10K,
    ThemeTier.PAKET_25K,
)

/** Bottom sheet displaying donation tiers, Mayar QRIS bitmap (or browser checkout), and live status polling. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonationQrSheet(
    sheetState: DonationSheetState,
    isPublicKeyConfigured: Boolean,
    onSelectTier: (ThemeTier) -> Unit,
    onRetryCreateOrder: () -> Unit,
    onCheckStatusNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val modalSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val palette = LocalMonevStatusPalette.current
    val idrFormatter = remember {
        NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalSheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Dukung MonevWidget",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Pilih nominal donasi untuk membuka tema secara permanen",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PAID_TIERS.forEach { tier ->
                    val label = when (tier) {
                        ThemeTier.ESTEH_5K -> "Es Teh 5K"
                        ThemeTier.KOPI_10K -> "Kopi 10K"
                        ThemeTier.PAKET_25K -> "Paket 25K"
                        ThemeTier.FREE -> "Gratis"
                    }
                    FilterChip(
                        selected = sheetState.selectedTier == tier,
                        onClick = { onSelectTier(tier) },
                        enabled = !sheetState.isCreatingOrder && sheetState.unlockedSuccessMessage == null,
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tierRewardDescription(sheetState.selectedTier),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(16.dp))

            when {
                !isPublicKeyConfigured -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = "Verifikasi kunci publik Ed25519 belum dikonfigurasi pada build ini. Pembuatan QRIS dinonaktifkan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(onClick = onDismiss) {
                        Text("Tutup")
                    }
                }

                sheetState.unlockedSuccessMessage != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.approved.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = palette.approved,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = sheetState.unlockedSuccessMessage,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.approved,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Selesai & Pakai Tema")
                    }
                }

                sheetState.isCreatingOrder -> {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Membuat transaksi QRIS Mayar.id...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    if (sheetState.errorMessage != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = sheetState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onRetryCreateOrder) {
                                        Text("Buat Ulang")
                                    }
                                    if (sheetState.order != null) {
                                        OutlinedButton(onClick = onCheckStatusNow) {
                                            Text("Cek Status")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val order = sheetState.order
                    if (order != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Total: Rp${idrFormatter.format(order.amount)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "ID Transaksi: ${order.transactionId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        val qrisPayload = order.qrisPayload
                        if (!qrisPayload.isNullOrBlank()) {
                            val qrBitmap = remember(qrisPayload) {
                                runCatching { QrBitmapGenerator.generateQrBitmap(qrisPayload, 512) }.getOrNull()
                            }
                            if (qrBitmap != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    shadowElevation = 2.dp,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .background(Color.White)
                                            .padding(14.dp),
                                    ) {
                                        Image(
                                            bitmap = qrBitmap,
                                            contentDescription = "Kode QRIS Mayar",
                                            filterQuality = FilterQuality.None,
                                            modifier = Modifier.size(220.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Scan QRIS menggunakan GoPay, OVO, DANA, ShopeePay, atau Mobile Banking.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Pembayaran diproses melalui halaman checkout resmi Mayar.id (QRIS & E-Wallet).",
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }

                        val checkoutUrl = order.paymentUrl ?: order.qrisImageUrl
                        if (!checkoutUrl.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { openExternalUrl(context, checkoutUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Buka Halaman Pembayaran Mayar")
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        if (sheetState.status == DonationPaymentStatus.PENDING) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "Menunggu konfirmasi pembayaran otomatis...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            TextButton(
                                onClick = onCheckStatusNow,
                                enabled = !sheetState.isCheckingStatus,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (sheetState.isCheckingStatus) "Memeriksa..." else "Cek Status Sekarang")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun tierRewardDescription(tier: ThemeTier): String = when (tier) {
    ThemeTier.FREE -> "Tema gratis bawaan"
    ThemeTier.ESTEH_5K -> "Membuka tema Pixel Cat"
    ThemeTier.KOPI_10K -> "Membuka tema Pixel Cat + Retro Bot"
    ThemeTier.PAKET_25K -> "Membuka semua tema: Pixel Cat, Retro Bot, Cyber Shiba & Kawaii Blob"
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        // Ignore if no browser available.
    }
}
