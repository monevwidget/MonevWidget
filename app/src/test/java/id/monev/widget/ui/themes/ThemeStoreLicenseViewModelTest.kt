package id.monev.widget.ui.themes

import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.model.LicensePayload
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.LicenseRenewalOutcome
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.ui.FakeDonationRepository
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.FakeThemePreferenceRepository
import id.monev.widget.ui.FakeWidgetUpdater
import id.monev.widget.ui.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * What the theme store says and does around a version 2 license: the phone's key goes with the order, the
 * recovery code is kept for the donor, a lapsed license is renewed or moved, and the code dialog behaves.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThemeStoreLicenseViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val deviceKey = "A".repeat(86)
    private val transactionId = "3f6e0c1a-7b2d-4e5f-9a8b-c0d1e2f3a4b5"
    private val userHash = "b".repeat(64)
    private val everyTheme = setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds

    /** One view model over scripted repositories. */
    private class Rig(
        themeRepo: FakeThemePreferenceRepository = FakeThemePreferenceRepository(),
        monevRepo: FakeMonevRepository = FakeMonevRepository(userHash = "b".repeat(64)),
    ) {
        val monevRepository = monevRepo
        val themeRepository = themeRepo
        val donationRepository = FakeDonationRepository()
        val widgets = FakeWidgetUpdater()
        val viewModel = ThemeStoreViewModel(
            monevRepository = monevRepo,
            themeRepository = themeRepo,
            donationRepository = donationRepository,
            widgetUpdater = widgets,
            ed25519PublicKeyConfigured = true,
            pollIntervalMillis = 1_000L,
        )
    }

    /** A version 2 license stored on this phone, with the paid themes only when it is [lapse]d. */
    private fun boundPreferences(lapse: LicenseLapse?) = ThemePreferences(
        activeThemeId = ThemeCatalog.DEFAULT_THEME_ID,
        unlockedThemeIds = if (lapse == null) everyTheme else setOf(ThemeCatalog.DEFAULT_THEME_ID),
        licenseToken = "bound-token",
        licensedUserHash = userHash,
        licenseTransactionId = transactionId,
        licenseDeviceKey = deviceKey,
        licenseExpiresAtEpochMillis = 1_801_267_200_000L,
        licenseLapse = lapse,
    )

    /** What the server sends back for a license bound to this phone. */
    private fun boundPayload() = LicensePayload(
        userHash = userHash,
        tier = "kopi_10k",
        unlockedThemes = ThemeCatalog.paidThemeIds.toList(),
        issuedAt = "2026-12-12T00:00:00Z",
        version = LicensePayload.DEVICE_BOUND_VERSION,
        transactionId = transactionId,
        deviceKey = deviceKey,
        expiresAt = "2027-01-11T00:00:00Z",
    )

    private fun paidOrder() = DonationOrder(
        transactionId = "tx-100",
        tier = "kopi_10k",
        amount = 10_000,
        qrisPayload = "00020101021226",
        expiresAt = "2026-12-08T15:00:00Z",
    )

    private fun paidStatus(token: String?) = Result.success(
        DonationStatusResult(
            transactionId = "tx-100",
            tier = "kopi_10k",
            amount = 10_000,
            status = DonationPaymentStatus.PAID,
            licenseToken = token,
        ),
    )

    @Test
    fun `the order carries the phone's public key so the license is bound to this phone`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.deviceKey = deviceKey
        rig.donationRepository.createResult = Result.success(paidOrder())
        runCurrent()

        rig.viewModel.openDonationSheet()
        runCurrent()

        assertEquals(listOf<String?>(deviceKey), rig.donationRepository.createDeviceKeys)
    }

    @Test
    fun `a phone without a key places the order without one`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.donationRepository.createResult = Result.success(paidOrder())
        runCurrent()

        rig.viewModel.openDonationSheet()
        runCurrent()

        assertEquals(listOf<String?>(null), rig.donationRepository.createDeviceKeys)
    }

    @Test
    fun `a paid order bound to this phone keeps its recovery code for the donor`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.donationRepository.createResult = Result.success(paidOrder())
        rig.themeRepository.verifyHandler = { _, _ ->
            rig.themeRepository.emitPreferences(boundPreferences(lapse = null))
            Result.success(boundPayload())
        }
        runCurrent()
        rig.viewModel.openDonationSheet()
        runCurrent()

        rig.donationRepository.statusQueue.addLast(paidStatus(token = "bound-token"))
        rig.viewModel.checkDonationStatusNow()
        runCurrent()

        val sheet = rig.viewModel.uiState.value.donationSheet
        assertEquals(DonationPaymentStatus.PAID, sheet?.status)
        assertNull(sheet?.errorMessage)
        assertTrue(sheet?.unlockedLicenseIsBound == true)
        assertEquals(transactionId, sheet?.unlockedRecoveryCode)
        val state = rig.viewModel.uiState.value
        assertTrue(state.isSupporter)
        assertTrue(state.isLicenseBound)
        assertEquals(transactionId, state.recoveryCode)
    }

    @Test
    fun `a paid order for the old kind of license has no recovery code`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.donationRepository.createResult = Result.success(paidOrder())
        runCurrent()
        rig.viewModel.openDonationSheet()
        runCurrent()

        // The default handler answers with a version 1 payload.
        rig.donationRepository.statusQueue.addLast(paidStatus(token = "legacy-token"))
        rig.viewModel.checkDonationStatusNow()
        runCurrent()

        val sheet = rig.viewModel.uiState.value.donationSheet
        assertEquals(DonationPaymentStatus.PAID, sheet?.status)
        assertFalse(sheet?.unlockedLicenseIsBound == true)
        assertNull(sheet?.unlockedRecoveryCode)
        val state = rig.viewModel.uiState.value
        assertTrue(state.isSupporter)
        assertFalse(state.isLicenseBound)
        assertNull(state.recoveryCode)
    }

    @Test
    fun `a lapsed license locks the themes, shows why and says nothing on its own`() = runTest(testDispatcher) {
        val rig = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        runCurrent()

        val state = rig.viewModel.uiState.value
        assertFalse(state.isSupporter)
        assertEquals(LicenseLapse.EXPIRED, state.licenseLapse)
        assertEquals(transactionId, state.recoveryCode)
        assertNull(state.userMessage)
        // It was tried silently once, at start.
        assertEquals(1, rig.themeRepository.renewCalls)
        assertEquals(0, rig.widgets.updateCount)
    }

    @Test
    fun `renewing a lapsed license unlocks the themes and says so`() = runTest(testDispatcher) {
        val rig = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        // At start the phone is offline, so nothing happens; the donor then presses the button.
        runCurrent()
        assertEquals(0, rig.widgets.updateCount)
        rig.themeRepository.renewOutcome = LicenseRenewalOutcome.Renewed

        rig.viewModel.renewLicense()
        // The repository now hands out a license in date.
        rig.themeRepository.emitPreferences(boundPreferences(lapse = null))
        runCurrent()

        val state = rig.viewModel.uiState.value
        assertEquals("Lisensi diperpanjang, semua tema aktif lagi.", state.userMessage)
        assertTrue(state.isSupporter)
        assertNull(state.licenseLapse)
        assertFalse(state.isLicenseBusy)
        assertEquals(2, rig.themeRepository.renewCalls)
        assertEquals(1, rig.widgets.updateCount)
    }

    @Test
    fun `a renewal that has nothing to do is silent`() = runTest(testDispatcher) {
        val rig = Rig()
        runCurrent()

        rig.viewModel.renewLicense()
        runCurrent()

        assertNull(rig.viewModel.uiState.value.userMessage)
        // Once in the background when the screen opened, once for the action itself.
        assertEquals(2, rig.themeRepository.renewCalls)
        assertEquals(0, rig.widgets.updateCount)
    }

    @Test
    fun `a server that cannot be reached is only mentioned once the themes are locked`() = runTest(testDispatcher) {
        val locked = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        locked.themeRepository.renewOutcome = LicenseRenewalOutcome.Unchecked(LicenseLapse.EXPIRED)
        val inDate = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(lapse = null)))
        inDate.themeRepository.renewOutcome = LicenseRenewalOutcome.Unchecked(null)
        runCurrent()

        locked.viewModel.renewLicense()
        inDate.viewModel.renewLicense()
        runCurrent()

        assertEquals("Belum bisa terhubung ke server. Periksa internet, lalu coba lagi.", locked.viewModel.uiState.value.userMessage)
        assertNull(inDate.viewModel.uiState.value.userMessage)
        assertTrue(inDate.viewModel.uiState.value.isSupporter)
    }

    @Test
    fun `a wrong clock is named as the reason`() = runTest(testDispatcher) {
        val rig = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        rig.themeRepository.renewOutcome = LicenseRenewalOutcome.Unchecked(null, clockIsWrong = true)
        runCurrent()

        rig.viewModel.renewLicense()
        runCurrent()

        assertEquals(
            "Jam HP tidak akurat, lisensi belum bisa diperpanjang. Atur tanggal dan waktu ke otomatis.",
            rig.viewModel.uiState.value.userMessage,
        )
    }

    @Test
    fun `a renewal refused because the license moved only changes the card`() = runTest(testDispatcher) {
        val rig = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        rig.themeRepository.renewOutcome = LicenseRenewalOutcome.Refused(LicenseLapse.MOVED)
        runCurrent()

        rig.viewModel.renewLicense()
        rig.themeRepository.emitPreferences(boundPreferences(LicenseLapse.MOVED))
        runCurrent()

        val state = rig.viewModel.uiState.value
        assertNull(state.userMessage)
        assertEquals(LicenseLapse.MOVED, state.licenseLapse)
        assertFalse(state.isSupporter)
    }

    @Test
    fun `the dialog trims a pasted code and moves the license with it`() = runTest(testDispatcher) {
        val rig = Rig()
        var asked: Pair<String, String>? = null
        rig.themeRepository.restoreHandler = { reference, hash ->
            asked = reference to hash
            rig.themeRepository.emitPreferences(boundPreferences(lapse = null))
            Result.success(boundPayload())
        }
        runCurrent()

        rig.viewModel.openRestoreDialog()
        runCurrent()
        assertEquals(RestoreLicenseDialogState(code = ""), rig.viewModel.uiState.value.restoreDialog)

        rig.viewModel.updateRestoreCode("  $transactionId  ")
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals(transactionId to userHash, asked)
        assertNull(rig.viewModel.uiState.value.restoreDialog)
        assertEquals("Lisensi dipindah ke HP ini. Semua tema aktif lagi.", rig.viewModel.uiState.value.userMessage)
        assertNull(rig.viewModel.uiState.value.licenseActionError)
        assertFalse(rig.viewModel.uiState.value.isLicenseBusy)
        assertEquals(1, rig.widgets.updateCount)
    }

    @Test
    fun `an empty code is refused before anything is sent`() = runTest(testDispatcher) {
        val rig = Rig()
        var sent = 0
        rig.themeRepository.restoreHandler = { _, _ ->
            sent++
            Result.success(boundPayload())
        }
        runCurrent()

        rig.viewModel.openRestoreDialog()
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals(0, sent)
        assertEquals("Masukkan kode pemulihan.", rig.viewModel.uiState.value.licenseActionError)
        assertNotNull(rig.viewModel.uiState.value.restoreDialog)
    }

    @Test
    fun `a code the server does not know keeps the dialog open and says so inside it`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.restoreHandler = { _, _ ->
            Result.failure(MonevException.ApiException(404, "License not found", errorCode = "license_not_found"))
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode("no-such-code")
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        val refused = rig.viewModel.uiState.value
        assertNotNull(refused.restoreDialog)
        assertEquals("no-such-code", refused.restoreDialog?.code)
        assertEquals("Kode tidak ditemukan. Periksa kodenya lagi.", refused.licenseActionError)
        // Nothing behind the dialog: the reason has to be readable where the donor is looking.
        assertNull(refused.userMessage)
        assertFalse(refused.isLicenseBusy)

        // Typing again clears the reason, and cancelling closes the dialog without a request.
        rig.viewModel.updateRestoreCode("another-code")
        assertNull(rig.viewModel.uiState.value.licenseActionError)
        rig.viewModel.dismissRestoreDialog()
        assertNull(rig.viewModel.uiState.value.restoreDialog)
    }

    @Test
    fun `a license paid under another account is named as such`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.restoreHandler = { _, _ ->
            Result.failure(MonevException.ApiException(403, "Not owned", errorCode = "license_not_owned"))
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals("Donasi ini tercatat untuk akun MagangHub lain.", rig.viewModel.uiState.value.licenseActionError)
        assertNotNull(rig.viewModel.uiState.value.restoreDialog)
    }

    @Test
    fun `a license moved too often is refused in so many words`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.restoreHandler = { _, _ ->
            Result.failure(MonevException.ApiException(409, "Rebind limit reached", errorCode = "rebind_limit_reached"))
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals(
            "Lisensi ini sudah sering dipindahkan, jadi tidak bisa dipindah lagi.",
            rig.viewModel.uiState.value.licenseActionError,
        )
    }

    @Test
    fun `a failure without a code of its own shows its message`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.restoreHandler = { _, _ -> Result.failure(IllegalStateException("Server tidak mengirim lisensi baru.")) }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals("Server tidak mengirim lisensi baru.", rig.viewModel.uiState.value.licenseActionError)
    }

    @Test
    fun `without a participant hash nothing is sent`() = runTest(testDispatcher) {
        val rig = Rig(monevRepo = FakeMonevRepository(userHash = null))
        var sent = 0
        rig.themeRepository.restoreHandler = { _, _ ->
            sent++
            Result.success(boundPayload())
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals(0, sent)
        assertEquals(
            "ID peserta belum tersedia. Sinkronkan Dashboard terlebih dahulu.",
            rig.viewModel.uiState.value.licenseActionError,
        )
    }

    @Test
    fun `a license that moved away comes back with its stored code and no dialog`() = runTest(testDispatcher) {
        val rig = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.MOVED)))
        var asked: Pair<String, String>? = null
        rig.themeRepository.restoreHandler = { reference, hash ->
            asked = reference to hash
            rig.themeRepository.emitPreferences(boundPreferences(lapse = null))
            Result.success(boundPayload())
        }
        runCurrent()

        rig.viewModel.moveLicenseHere()
        runCurrent()

        assertEquals(transactionId to userHash, asked)
        val state = rig.viewModel.uiState.value
        assertNull(state.restoreDialog)
        assertNull(state.licenseActionError)
        assertEquals("Lisensi dipindah ke HP ini. Semua tema aktif lagi.", state.userMessage)
        assertTrue(state.isSupporter)
    }

    @Test
    fun `nothing is asked for when there is no stored license`() = runTest(testDispatcher) {
        val rig = Rig()
        var sent = 0
        rig.themeRepository.restoreHandler = { _, _ ->
            sent++
            Result.success(boundPayload())
        }
        runCurrent()

        rig.viewModel.moveLicenseHere()
        runCurrent()

        assertEquals(0, sent)
        assertFalse(rig.viewModel.uiState.value.isLicenseBusy)
    }

    @Test
    fun `the dialog cannot be closed while the move is in flight`() = runTest(testDispatcher) {
        val rig = Rig()
        val gate = CompletableDeferred<Unit>()
        rig.themeRepository.restoreHandler = { _, _ ->
            gate.await()
            Result.success(boundPayload())
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()
        assertTrue(rig.viewModel.uiState.value.isLicenseBusy)

        rig.viewModel.dismissRestoreDialog()
        // A second press must not send a second request either.
        rig.viewModel.submitRestoreLicense()
        runCurrent()
        assertNotNull(rig.viewModel.uiState.value.restoreDialog)

        gate.complete(Unit)
        runCurrent()
        assertNull(rig.viewModel.uiState.value.restoreDialog)
        assertFalse(rig.viewModel.uiState.value.isLicenseBusy)
    }

    @Test
    fun `the old kind of license restored from a code is said to be restored, not moved`() = runTest(testDispatcher) {
        val rig = Rig()
        rig.themeRepository.restoreHandler = { _, _ ->
            Result.success(
                LicensePayload(userHash = userHash, tier = "kopi_10k", unlockedThemes = listOf("moci"), issuedAt = "2026-12-01T00:00:00Z"),
            )
        }
        runCurrent()
        rig.viewModel.openRestoreDialog()
        rig.viewModel.updateRestoreCode(transactionId)
        rig.viewModel.submitRestoreLicense()
        runCurrent()

        assertEquals("Lisensi dipulihkan. Semua tema aktif lagi.", rig.viewModel.uiState.value.userMessage)
        assertNull(rig.viewModel.uiState.value.restoreDialog)
    }

    @Test
    fun `the renewal at start is silent and only touches the widgets when it renewed`() = runTest(testDispatcher) {
        val renewed = Rig(themeRepo = FakeThemePreferenceRepository(boundPreferences(LicenseLapse.EXPIRED)))
        renewed.themeRepository.renewOutcome = LicenseRenewalOutcome.Renewed
        val idle = Rig()
        runCurrent()

        assertEquals(1, renewed.widgets.updateCount)
        assertEquals(0, idle.widgets.updateCount)
        assertNull(renewed.viewModel.uiState.value.userMessage)
        assertNull(idle.viewModel.uiState.value.userMessage)
        assertEquals(1, renewed.themeRepository.renewCalls)
        assertEquals(1, idle.themeRepository.renewCalls)
    }

    @Test
    fun `copying the recovery code is confirmed once`() = runTest(testDispatcher) {
        val rig = Rig()
        runCurrent()

        rig.viewModel.onRecoveryCodeCopied("Kode pemulihan disalin")
        runCurrent()

        assertEquals("Kode pemulihan disalin", rig.viewModel.uiState.value.userMessage)
        rig.viewModel.clearUserMessage()
        assertNull(rig.viewModel.uiState.value.userMessage)
    }
}
