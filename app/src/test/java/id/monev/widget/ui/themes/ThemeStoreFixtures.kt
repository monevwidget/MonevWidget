package id.monev.widget.ui.themes

import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.ThemeCatalog

/** Fixed data for the theme store and payment sheet screenshots, built from the real catalog and state classes. */
internal object ThemeStoreFixtures {
    /** Before the supporter unlock: only the free cat is listed, the paid ones sit in the bundle card. */
    val locked = ThemeStoreUiState(
        themes = ThemeCatalog.resolveWithUnlocked(emptySet()),
        activeThemeId = ThemeCatalog.DEFAULT_THEME_ID,
        isPublicKeyConfigured = true,
    )

    /** A build without the licence key: payment is off and the banner explains it. */
    val noKey = locked.copy(isPublicKeyConfigured = false)

    /** After the unlock: every theme is listed and one of the paid ones is in use. */
    val unlocked = ThemeStoreUiState(
        themes = ThemeCatalog.resolveWithUnlocked(emptySet(), isSupporter = true),
        activeThemeId = "pixel_cat",
        isPublicKeyConfigured = true,
        isSupporter = true,
    )

    /** A defensive case that should not occur: a supporter whose list still holds a locked theme. */
    val lockedRowInList = unlocked.copy(
        themes = ThemeCatalog.resolveWithUnlocked(emptySet()),
        activeThemeId = ThemeCatalog.DEFAULT_THEME_ID,
    )

    val previewPack: ThemePack = ThemeCatalog.findById("pixel_cat")!!

    /** A made-up payload: it only has to produce a QR of realistic density, nothing scans it. */
    const val QR_PAYLOAD =
        "00020101021226580014ID.CO.GOPAY.WWW01189360091400000000010215MONEVWIDGET0001520454995303360540410000" +
            "5802ID5911MonevWidget6007Jakarta6304ABCD"

    val order = DonationOrder(
        transactionId = "TX-20261210-0042",
        tier = "kopi_10k",
        amount = 10_000,
        qrisPayload = QR_PAYLOAD,
        paymentUrl = "https://example.test/pay/TX-20261210-0042",
        expiresAt = "2026-12-10T08:00:00Z",
    )

    val creating = DonationSheetState(isCreatingOrder = true)

    val waiting = DonationSheetState(order = order, status = DonationPaymentStatus.PENDING)

    val success = DonationSheetState(
        order = order,
        status = DonationPaymentStatus.PAID,
        unlockedSuccessMessage = "Pembayaran terverifikasi.",
    )

    /** The order could not be created: no code, only the message and the way to try again. */
    val createFailed = DonationSheetState(
        errorMessage = "Gagal membuat QRIS donasi. Periksa koneksimu lalu coba lagi.",
    )

    /** The code ran out: the message and the retry come first, the old code stays below. */
    val expired = DonationSheetState(
        order = order,
        status = DonationPaymentStatus.EXPIRED,
        errorMessage = "Kode QRIS telah kedaluwarsa. Silakan buat ulang.",
    )

    /** Money arrived but the licence has not: a note, not an error. */
    val paidWaitingForLicence = DonationSheetState(
        order = order,
        status = DonationPaymentStatus.PAID,
        errorMessage = "Pembayaran diterima, menunggu token lisensi. Ketuk Cek Status.",
    )

    /** Money arrived but the signature check failed: the real message from the view model, shown as a warning. */
    val paidVerifyFailed = DonationSheetState(
        order = order,
        status = DonationPaymentStatus.PAID,
        errorMessage = "Verifikasi lisensi Ed25519 gagal: tanda tangan tidak cocok",
    )
}
