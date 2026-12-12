package id.monev.widget.ui.themes

import id.monev.widget.domain.model.LicenseLapse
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
        activeThemeId = "moci",
        isPublicKeyConfigured = true,
        isSupporter = true,
    )

    /** A defensive case that should not occur: a supporter whose list still holds a locked theme. */
    val lockedRowInList = unlocked.copy(
        themes = ThemeCatalog.resolveWithUnlocked(emptySet()),
        activeThemeId = ThemeCatalog.DEFAULT_THEME_ID,
    )

    val previewPack: ThemePack = ThemeCatalog.findById("moci")!!

    /** A made-up transaction id in the shape the payment provider issues: it only has to be long enough to wrap. */
    const val RECOVERY_CODE = "6759a1c2d3e4f5a6b7c8d9e0"

    /** A supporter whose license is bound to this phone, with the code that moves it to another one. */
    val unlockedBound = unlocked.copy(isLicenseBound = true, recoveryCode = RECOVERY_CODE)

    /** A bound license that ran out because this phone stayed offline too long: renew, never pay again. */
    val lapsedExpired = locked.copy(licenseLapse = LicenseLapse.EXPIRED)

    /** The license now counts on another phone; this one asks for it back. */
    val lapsedOtherDevice = locked.copy(licenseLapse = LicenseLapse.OTHER_DEVICE)

    /** The server refused to move the license: its reason sits under the button. */
    val lapsedOtherDeviceRefused = locked.copy(
        licenseLapse = LicenseLapse.OTHER_DEVICE,
        licenseActionError = "Kode tidak ditemukan. Periksa kodenya lagi.",
    )

    /** The donation was taken back: the one lapse after which the bundle is offered again. */
    val lapsedRevoked = locked.copy(licenseLapse = LicenseLapse.REVOKED)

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

    /** Paid on this phone, so the sheet shows the code that moves the license. */
    val successBound = success.copy(unlockedLicenseIsBound = true, unlockedRecoveryCode = RECOVERY_CODE)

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
