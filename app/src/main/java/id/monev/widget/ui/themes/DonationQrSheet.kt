package id.monev.widget.ui.themes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.monev.widget.BuildConfig
import id.monev.widget.R
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.SUPPORTER_FRIEND_LIMIT
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.ui.components.ChunkyButton
import id.monev.widget.ui.components.ChunkyButtonStyle
import id.monev.widget.ui.components.MascotView
import id.monev.widget.ui.components.MonevTone
import id.monev.widget.ui.components.colors
import id.monev.widget.ui.theme.MonevSpacing
import id.monev.widget.widget.WidgetMascotState
import kotlinx.coroutines.delay
import java.time.Instant

/** How often the sheet re-reads the clock for the countdown. Minutes are shown, so a few seconds of lag is fine. */
private const val COUNTDOWN_TICK_MILLIS = 10_000L

/** Bottom sheet for the single Rp10.000 supporter donation: Mayar QRIS bitmap (or browser checkout) and live status polling. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonationQrSheet(
    sheetState: DonationSheetState,
    isPublicKeyConfigured: Boolean,
    onRetryCreateOrder: () -> Unit,
    onCheckStatusNow: () -> Unit,
    onDismiss: () -> Unit,
    buddyEnabled: Boolean = BuildConfig.BUDDY_ENABLED,
) {
    val modalSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    val order = sheetState.order
    val qrisPayload = order?.qrisPayload
    val qrBitmap = remember(qrisPayload) {
        if (qrisPayload.isNullOrBlank()) {
            null
        } else {
            runCatching { QrBitmapGenerator.generateQrBitmap(qrisPayload, 512) }.getOrNull()
        }
    }

    // The countdown only follows the clock while a code is waiting to be paid. Whether the code really expired is
    // still decided by the status polling in the view model, never by this timer.
    val countdownTarget = order?.expiresAt?.takeIf {
        sheetState.status == DonationPaymentStatus.PENDING && sheetState.unlockedSuccessMessage == null
    }
    val secondsLeft by produceState<Long?>(initialValue = null, countdownTarget) {
        if (countdownTarget == null) {
            value = null
            return@produceState
        }
        while (true) {
            val left = donationSecondsLeft(countdownTarget, System.currentTimeMillis())
            value = left
            if (left == null || left <= 0L) break
            delay(COUNTDOWN_TICK_MILLIS)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        DonationQrContent(
            sheetState = sheetState,
            isPublicKeyConfigured = isPublicKeyConfigured,
            qrBitmap = qrBitmap,
            secondsLeft = secondsLeft,
            onRetryCreateOrder = onRetryCreateOrder,
            onCheckStatusNow = onCheckStatusNow,
            onOpenCheckout = { url -> openExternalUrl(context, url) },
            onDismiss = onDismiss,
            buddyEnabled = buddyEnabled,
        )
    }
}

/**
 * Everything inside the sheet, without the sheet window, the QR generator or the clock, so screenshot tests can show
 * each state with a fake [qrBitmap] and a fixed [secondsLeft].
 */
@Composable
internal fun DonationQrContent(
    sheetState: DonationSheetState,
    isPublicKeyConfigured: Boolean,
    qrBitmap: ImageBitmap?,
    secondsLeft: Long?,
    onRetryCreateOrder: () -> Unit,
    onCheckStatusNow: () -> Unit,
    onOpenCheckout: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    // A parameter, so screenshot tests can show the release build, which ships Tracking Teman.
    buddyEnabled: Boolean = BuildConfig.BUDDY_ENABLED,
) {
    val order = sheetState.order
    val amount = order?.amount ?: ThemeCatalog.SUPPORTER_TIER.priceIdr

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MonevSpacing.Xl)
            .padding(top = MonevSpacing.Sm, bottom = MonevSpacing.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            !isPublicKeyConfigured -> {
                AmountHeader(amount, buddyEnabled)
                NoticeBanner(
                    tone = MonevTone.Info,
                    icon = Icons.Filled.Info,
                    message = stringResource(R.string.store_qr_nokey),
                    modifier = Modifier.padding(top = MonevSpacing.Lg),
                )
                ChunkyButton(
                    text = stringResource(R.string.store_qr_close),
                    onClick = onDismiss,
                    style = ChunkyButtonStyle.Outline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MonevSpacing.Lg),
                )
            }

            sheetState.unlockedSuccessMessage != null -> {
                SuccessBlock(
                    buddyEnabled = buddyEnabled,
                    isLicenseBound = sheetState.unlockedLicenseIsBound,
                    recoveryCode = sheetState.unlockedRecoveryCode,
                    animate = animate,
                    onDismiss = onDismiss,
                )
            }

            sheetState.isCreatingOrder -> {
                AmountHeader(amount, buddyEnabled)
                Row(
                    modifier = Modifier.padding(top = MonevSpacing.Xl),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
                ) {
                    Spinner(animate = animate, size = 24)
                    Text(
                        text = stringResource(R.string.store_qr_creating),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            else -> {
                AmountHeader(amount, buddyEnabled)
                if (sheetState.errorMessage != null) {
                    // PAID covers both "money received, licence still on its way" and "licence check failed", and the state
                    // cannot tell them apart, so both get the attention tone (never a calm note that could hide a failed check).
                    // Either way the order is already paid: checking again comes first, creating a new order would pay twice.
                    val alreadyPaid = sheetState.status == DonationPaymentStatus.PAID
                    NoticeBanner(
                        tone = if (alreadyPaid) MonevTone.Warning else MonevTone.Alert,
                        icon = Icons.Filled.Warning,
                        message = sheetState.errorMessage,
                        modifier = Modifier.padding(top = MonevSpacing.Lg),
                    )
                    ChunkyButton(
                        text = stringResource(R.string.store_qr_retry),
                        onClick = onRetryCreateOrder,
                        style = if (alreadyPaid && order != null) ChunkyButtonStyle.Outline else ChunkyButtonStyle.Primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = MonevSpacing.Md),
                    )
                }

                if (order != null) {
                    PaymentBlock(
                        sheetState = sheetState,
                        transactionId = order.transactionId,
                        qrBitmap = qrBitmap,
                        checkoutUrl = order.paymentUrl ?: order.qrisImageUrl,
                        secondsLeft = secondsLeft,
                        animate = animate,
                        onCheckStatusNow = onCheckStatusNow,
                        onOpenCheckout = onOpenCheckout,
                    )
                }
            }
        }
    }
}

/** The title, the amount in large type and what it buys: the themes, and in builds that ship it, the larger friend list. */
@Composable
private fun AmountHeader(amount: Int, buddyEnabled: Boolean) {
    val caption = if (buddyEnabled) {
        stringResource(R.string.store_qr_caption_friends, SUPPORTER_FRIEND_LIMIT)
    } else {
        stringResource(R.string.store_qr_caption)
    }
    Text(
        text = stringResource(R.string.store_qr_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        text = formatRupiah(amount),
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = MonevSpacing.Xs),
    )
    Text(
        text = caption,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = MonevSpacing.Xs),
    )
}

/** A soft tinted message with an icon, so an error or a note never relies on colour alone. */
@Composable
private fun NoticeBanner(
    tone: MonevTone,
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = tone.colors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = colors.container,
    ) {
        Row(
            modifier = Modifier.padding(MonevSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Md),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.content,
            )
        }
    }
}

/** The QR (or the checkout fallback), how to pay, the waiting status with its countdown, and the actions. */
@Composable
private fun PaymentBlock(
    sheetState: DonationSheetState,
    transactionId: String,
    qrBitmap: ImageBitmap?,
    checkoutUrl: String?,
    secondsLeft: Long?,
    animate: Boolean,
    onCheckStatusNow: () -> Unit,
    onOpenCheckout: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Only a code that is still waiting can be paid. Once it expired, failed or was paid, it stays on screen but
        // faded and without the "scan this" line, so nobody scans a dead code or pays twice.
        val payable = sheetState.status == DonationPaymentStatus.PENDING
        if (qrBitmap != null) {
            QrCodeCard(
                bitmap = qrBitmap,
                modifier = Modifier
                    .padding(top = MonevSpacing.Lg)
                    .alpha(if (payable) 1f else 0.2f),
            )
            if (payable) {
                Text(
                    text = stringResource(R.string.store_qr_howto),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = MonevSpacing.Md),
                )
            }
        } else {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .padding(top = MonevSpacing.Lg)
                    .fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.store_qr_checkout_only),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(MonevSpacing.Lg),
                )
            }
        }

        if (sheetState.status == DonationPaymentStatus.PENDING) {
            Row(
                modifier = Modifier.padding(top = MonevSpacing.Lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MonevSpacing.Sm),
            ) {
                Spinner(animate = animate, size = 16)
                Text(
                    text = stringResource(R.string.store_qr_waiting),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (secondsLeft != null) {
                Text(
                    text = countdownText(secondsLeft),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = MonevSpacing.Xs),
                )
            }
        }

        if (!checkoutUrl.isNullOrBlank()) {
            ChunkyButton(
                text = stringResource(R.string.store_qr_open_checkout),
                onClick = { onOpenCheckout(checkoutUrl) },
                // The QR is the main way to pay; the browser page is the way out when scanning does not work.
                style = if (qrBitmap != null) ChunkyButtonStyle.Outline else ChunkyButtonStyle.Primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MonevSpacing.Lg),
            )
        }
        ChunkyButton(
            text = stringResource(if (sheetState.isCheckingStatus) R.string.store_qr_checking else R.string.store_qr_check_now),
            onClick = onCheckStatusNow,
            style = if (sheetState.status == DonationPaymentStatus.PAID) ChunkyButtonStyle.Primary else ChunkyButtonStyle.Tonal,
            enabled = !sheetState.isCheckingStatus,
            icon = Icons.Filled.Refresh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Md),
        )
        Text(
            text = stringResource(R.string.store_qr_txid, transactionId),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MonevSpacing.Md),
        )
    }
}

/**
 * The QR on pure white with a wide quiet zone. White stays white in dark mode on purpose: scanners need black on
 * white, so this is the one colour on the screen that does not come from the theme.
 */
@Composable
private fun QrCodeCard(bitmap: ImageBitmap, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .widthIn(max = 280.dp)
            .fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.store_qr_image_desc),
            filterQuality = FilterQuality.None,
            modifier = Modifier
                .padding(MonevSpacing.Xl - MonevSpacing.Xs)
                .fillMaxWidth()
                .aspectRatio(1f),
        )
    }
}

/**
 * The reward moment: the default cat is happy, and the one action goes back to the list of themes. A license
 * bound to this phone also shows the code that moves it to another phone, once, while it is still in front of
 * the donor.
 */
@Composable
private fun SuccessBlock(
    buddyEnabled: Boolean,
    isLicenseBound: Boolean,
    recoveryCode: String?,
    animate: Boolean,
    onDismiss: () -> Unit,
) {
    val message = when {
        isLicenseBound && buddyEnabled -> {
            stringResource(R.string.store_qr_success_message_bound_friends, SUPPORTER_FRIEND_LIMIT)
        }

        isLicenseBound -> stringResource(R.string.store_qr_success_message_bound)
        buddyEnabled -> stringResource(R.string.store_qr_success_message_friends, SUPPORTER_FRIEND_LIMIT)
        else -> stringResource(R.string.store_qr_success_message)
    }
    MascotView(
        themeId = ThemeCatalog.DEFAULT_THEME_ID,
        state = WidgetMascotState.HAPPY_GREEN,
        size = 120.dp,
        animate = animate,
    )
    Text(
        text = stringResource(R.string.store_qr_success_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(top = MonevSpacing.Md)
            .semantics { heading() },
    )
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = MonevSpacing.Sm),
    )
    if (isLicenseBound && recoveryCode != null) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MonevSpacing.Lg),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(
                modifier = Modifier.padding(MonevSpacing.Md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.store_recovery_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                // The label sits on its own line, so a long code wraps as a code instead of under a sentence.
                Text(
                    text = stringResource(R.string.store_recovery_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = MonevSpacing.Md),
                )
                Text(
                    text = recoveryCode,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = MonevSpacing.Xs),
                )
            }
        }
    }
    ChunkyButton(
        text = stringResource(R.string.store_qr_done),
        onClick = onDismiss,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MonevSpacing.Xl),
    )
}

/** A progress ring that spins in the app and sits still in screenshots, so the picture is the same every run. */
@Composable
private fun Spinner(animate: Boolean, size: Int) {
    if (animate) {
        CircularProgressIndicator(modifier = Modifier.size(size.dp), strokeWidth = 2.dp)
    } else {
        CircularProgressIndicator(
            progress = { 0.25f },
            modifier = Modifier.size(size.dp),
            strokeWidth = 2.dp,
            trackColor = Color.Transparent,
        )
    }
}

@Composable
private fun countdownText(secondsLeft: Long): String = when {
    secondsLeft <= 0L -> stringResource(R.string.store_qr_expired_clock)
    secondsLeft < 60L -> stringResource(R.string.store_qr_expires_soon)
    else -> stringResource(R.string.store_qr_expires_minutes, countdownMinutes(secondsLeft))
}

/** Whole minutes left, rounded up so "1 menit lagi" never shows while there are still 59 seconds to go. */
internal fun countdownMinutes(secondsLeft: Long): Int = ((secondsLeft + 59L) / 60L).toInt()

/** Seconds from [nowMillis] until the ISO-8601 [expiresAt] instant, or null when the server sent something unreadable. */
internal fun donationSecondsLeft(expiresAt: String, nowMillis: Long): Long? {
    val expiresMillis = runCatching { Instant.parse(expiresAt.trim()).toEpochMilli() }.getOrNull() ?: return null
    return (expiresMillis - nowMillis) / 1_000L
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
