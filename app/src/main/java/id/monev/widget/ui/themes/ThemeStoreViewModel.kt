package id.monev.widget.ui.themes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.BuildConfig
import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.LicenseRenewalOutcome
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.WidgetUpdater
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** State for the Mayar.id QRIS donation bottom sheet. */
data class DonationSheetState(
    val selectedTier: ThemeTier = ThemeCatalog.SUPPORTER_TIER,
    val isCreatingOrder: Boolean = false,
    val isCheckingStatus: Boolean = false,
    val order: DonationOrder? = null,
    val status: DonationPaymentStatus = DonationPaymentStatus.PENDING,
    val errorMessage: String? = null,
    val unlockedSuccessMessage: String? = null,
    /** True once a payment unlocked a license bound to this phone: such a license can be moved with a code. */
    val unlockedLicenseIsBound: Boolean = false,
    /** The code that moves the unlocked license to another phone; null for a version 1 license. */
    val unlockedRecoveryCode: String? = null,
)

/** The code entry that moves a paid license to this phone. Non-null while the dialog is open. */
data class RestoreLicenseDialogState(
    val code: String = "",
)

/** UI state for [ThemeStoreScreen]. */
data class ThemeStoreUiState(
    val themes: List<ThemePack> = ThemeCatalog.allThemes,
    val activeThemeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val isPublicKeyConfigured: Boolean = false,
    val isSupporter: Boolean = false,
    /** True for a license bound to this phone. It stays active by going online about once a month. */
    val isLicenseBound: Boolean = false,
    /**
     * Why the license on this phone does not count right now (expired, moved, revoked), or null while it
     * counts or there is none. A lapsed owner is asked to renew, never to pay again.
     */
    val licenseLapse: LicenseLapse? = null,
    /** The transaction id of a bound license: the code that moves it to another phone. */
    val recoveryCode: String? = null,
    val isSelectingTheme: Boolean = false,
    /** True while a renewal or a move is being asked of the server, so the button cannot be pressed twice. */
    val isLicenseBusy: Boolean = false,
    /** Why the last renewal or move was refused. Shown in the dialog, or in the card of a lapsed license. */
    val licenseActionError: String? = null,
    val userMessage: String? = null,
    val donationSheet: DonationSheetState? = null,
    /** Non-null while the code entry dialog is open. */
    val restoreDialog: RestoreLicenseDialogState? = null,
) {
    /**
     * Before the supporter unlock only the free theme is listed on its own; the paid ones are shown together as one
     * bundle so the single Rp10.000 price is not read as one price per theme. After it, every theme is listed.
     */
    val visibleThemes: List<ThemePack>
        get() = if (isSupporter) themes else themes.filter { it.isUnlocked }

    /** The themes that make up the bundle, shown as previews while locked. */
    val bundleThemes: List<ThemePack>
        get() = themes.filter { it.tier != ThemeTier.FREE }
}

/** Manages theme selection, Mayar.id QRIS order creation, status polling, and Ed25519 license unlock. */
class ThemeStoreViewModel(
    private val monevRepository: MonevRepository,
    private val themeRepository: ThemePreferenceRepository,
    private val donationRepository: DonationRepository,
    private val widgetUpdater: WidgetUpdater,
    private val ed25519PublicKeyConfigured: Boolean = BuildConfig.ED25519_PUBLIC_KEY_B64.isNotBlank(),
    private val pollIntervalMillis: Long = 3_000L,
    private val maxPollAttempts: Int = 100,
    private val onThemeSynced: suspend () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ThemeStoreUiState(isPublicKeyConfigured = ed25519PublicKeyConfigured),
    )
    val uiState: StateFlow<ThemeStoreUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null
    private var activeUserHash: String? = null

    init {
        observeThemePreferences()
        // Silent on purpose: a lapsed license that is renewed here simply unlocks the themes again.
        renewSilently()
    }

    private fun renewSilently() {
        viewModelScope.launch {
            val outcome = themeRepository.renewLicenseIfDue().getOrNull()
            if (outcome is LicenseRenewalOutcome.Renewed) {
                widgetUpdater.updateAllWidgets()
                viewModelScope.launch { runCatching { onThemeSynced() } }
            }
        }
    }

    private fun observeThemePreferences() {
        viewModelScope.launch {
            themeRepository.preferencesFlow.collect { prefs ->
                val resolved = ThemeCatalog.resolveWithUnlocked(prefs)
                _uiState.update { state ->
                    state.copy(
                        themes = resolved,
                        activeThemeId = prefs.activeThemeId,
                        isSupporter = prefs.isSupporter,
                        isLicenseBound = prefs.isDeviceBoundLicense,
                        licenseLapse = prefs.licenseLapse,
                        recoveryCode = prefs.licenseTransactionId?.takeIf { prefs.isDeviceBoundLicense },
                    )
                }
            }
        }
    }

    /**
     * Renews the license when it is nearly out or has run out. Nothing is said while the license still
     * counts, so an offline phone is not nagged; once the themes are locked the reason is shown instead.
     */
    fun renewLicense() {
        if (_uiState.value.isLicenseBusy) return
        val wasLocked = _uiState.value.licenseLapse != null
        viewModelScope.launch {
            _uiState.update { it.copy(isLicenseBusy = true, userMessage = null, licenseActionError = null) }
            val outcome = themeRepository.renewLicenseIfDue()
                .getOrElse { LicenseRenewalOutcome.Unchecked(lapse = null) }
            if (outcome is LicenseRenewalOutcome.Renewed) {
                widgetUpdater.updateAllWidgets()
                viewModelScope.launch { runCatching { onThemeSynced() } }
            }
            _uiState.update { state ->
                state.copy(
                    isLicenseBusy = false,
                    userMessage = renewalMessage(outcome, wasLocked = wasLocked || state.licenseLapse != null),
                )
            }
        }
    }

    private fun renewalMessage(outcome: LicenseRenewalOutcome, wasLocked: Boolean): String? = when (outcome) {
        is LicenseRenewalOutcome.Renewed -> if (wasLocked) {
            "Lisensi diperpanjang, semua tema aktif lagi."
        } else {
            null
        }

        is LicenseRenewalOutcome.Refused,
        LicenseRenewalOutcome.NotNeeded,
        -> null

        is LicenseRenewalOutcome.Unchecked -> when {
            // The server compared the proof with its own clock, so only a wrong clock gets this answer.
            outcome.clockIsWrong -> "Jam HP tidak akurat, lisensi belum bisa diperpanjang. Atur tanggal dan waktu ke otomatis."
            // Silence while the license still counts; the card below says why the themes are locked otherwise.
            wasLocked -> "Belum bisa terhubung ke server. Periksa internet, lalu coba lagi."
            else -> null
        }
    }

    fun openRestoreDialog() {
        _uiState.update { it.copy(restoreDialog = RestoreLicenseDialogState(), licenseActionError = null, userMessage = null) }
    }

    fun updateRestoreCode(code: String) {
        // The server issues codes without spaces, so the ones around a pasted code are dropped.
        _uiState.update { it.copy(restoreDialog = it.restoreDialog?.copy(code = code.trim()), licenseActionError = null) }
    }

    fun dismissRestoreDialog() {
        if (_uiState.value.isLicenseBusy) return
        _uiState.update { it.copy(restoreDialog = null, licenseActionError = null) }
    }

    /** Moves the license behind the typed code to this phone. The dialog stays open on a failure. */
    fun submitRestoreLicense() {
        val code = _uiState.value.restoreDialog?.code ?: return
        if (code.isEmpty()) {
            _uiState.update { it.copy(licenseActionError = "Masukkan kode pemulihan.") }
            return
        }
        restoreLicense(code)
    }

    /** For a license that sits on another phone: binds the stored one to this phone again. */
    fun moveLicenseHere() {
        val code = _uiState.value.recoveryCode ?: return
        restoreLicense(code)
    }

    /** Said after the recovery code lands on the clipboard. */
    fun onRecoveryCodeCopied(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    private fun restoreLicense(code: String) {
        if (_uiState.value.isLicenseBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLicenseBusy = true, licenseActionError = null) }
            val userHash = monevRepository.getParticipantUserHash()
            if (userHash.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        isLicenseBusy = false,
                        licenseActionError = "ID peserta belum tersedia. Sinkronkan Dashboard terlebih dahulu.",
                    )
                }
                return@launch
            }
            themeRepository.restoreLicense(code, userHash)
                .onSuccess { payload ->
                    widgetUpdater.updateAllWidgets()
                    viewModelScope.launch { runCatching { onThemeSynced() } }
                    _uiState.update {
                        it.copy(
                            isLicenseBusy = false,
                            restoreDialog = null,
                            userMessage = if (payload.isDeviceBound) {
                                "Lisensi dipindah ke HP ini. Semua tema aktif lagi."
                            } else {
                                "Lisensi dipulihkan. Semua tema aktif lagi."
                            },
                        )
                    }
                }
                .onFailure { error ->
                    // Said inline, not in a snackbar: a snackbar would sit behind the dialog.
                    _uiState.update {
                        it.copy(isLicenseBusy = false, licenseActionError = restoreErrorMessage(error))
                    }
                }
        }
    }

    private fun restoreErrorMessage(error: Throwable): String =
        when ((error as? MonevException.ApiException)?.errorCode) {
            "license_not_found" -> "Kode tidak ditemukan. Periksa kodenya lagi."
            "license_not_owned" -> "Donasi ini tercatat untuk akun MagangHub lain."
            "not_paid" -> "Transaksi ini belum dibayar."
            "rebind_limit_reached" -> "Lisensi ini sudah sering dipindahkan, jadi tidak bisa dipindah lagi."
            "stale_proof" -> "Jam HP tidak akurat. Atur tanggal dan waktu ke otomatis, lalu coba lagi."
            else -> error.message ?: "Gagal memulihkan lisensi."
        }

    fun selectTheme(themeId: String) {
        val pack = _uiState.value.themes.firstOrNull { it.id == themeId } ?: return
        if (!pack.isUnlocked) {
            openDonationSheet()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSelectingTheme = true, userMessage = null) }
            themeRepository.selectTheme(themeId)
                .onSuccess {
                    widgetUpdater.updateAllWidgets()
                    viewModelScope.launch { runCatching { onThemeSynced() } }
                    _uiState.update {
                        it.copy(
                            isSelectingTheme = false,
                            userMessage = "Tema ${pack.name} diterapkan.",
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isSelectingTheme = false,
                            userMessage = error.message ?: "Gagal memilih tema.",
                        )
                    }
                }
        }
    }

    fun openDonationSheet() {
        pollJob?.cancel()
        _uiState.update { state ->
            state.copy(
                donationSheet = DonationSheetState(
                    errorMessage = if (!ed25519PublicKeyConfigured) {
                        "Public key Ed25519 belum dikonfigurasi pada build ini. Verifikasi lisensi offline dinonaktifkan."
                    } else {
                        null
                    },
                ),
            )
        }
        if (ed25519PublicKeyConfigured) {
            startDonation()
        }
    }

    /** Creates a Rp10.000 supporter order; there is a single tier since the bundle. */
    fun startDonation() {
        val normalizedTier = ThemeCatalog.SUPPORTER_TIER
        pollJob?.cancel()

        if (!ed25519PublicKeyConfigured) {
            _uiState.update { state ->
                state.copy(
                    donationSheet = DonationSheetState(
                        selectedTier = normalizedTier,
                        errorMessage = "Public key Ed25519 belum dikonfigurasi pada build ini.",
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    donationSheet = DonationSheetState(
                        selectedTier = normalizedTier,
                        isCreatingOrder = true,
                    ),
                )
            }

            val userHash = monevRepository.getParticipantUserHash()
            if (userHash.isNullOrBlank()) {
                _uiState.update { state ->
                    state.copy(
                        donationSheet = state.donationSheet?.copy(
                            isCreatingOrder = false,
                            errorMessage = "ID peserta belum tersedia. Sinkronkan Dashboard terlebih dahulu.",
                        ),
                    )
                }
                return@launch
            }
            activeUserHash = userHash

            // With the phone's public key the server binds the license to this phone; without one the
            // donor still gets the version 1 license.
            val deviceKey = themeRepository.devicePublicKey()
            donationRepository.createDonation(userHash = userHash, tier = normalizedTier, deviceKey = deviceKey)
                .onSuccess { order ->
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                isCreatingOrder = false,
                                order = order,
                                status = DonationPaymentStatus.PENDING,
                                errorMessage = null,
                            ),
                        )
                    }
                    startPollingOrder(transactionId = order.transactionId, userHash = userHash)
                }
                .onFailure { error ->
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                isCreatingOrder = false,
                                errorMessage = error.message ?: "Gagal membuat QRIS donasi.",
                            ),
                        )
                    }
                }
        }
    }

    fun checkDonationStatusNow() {
        val sheet = _uiState.value.donationSheet ?: return
        val txId = sheet.order?.transactionId ?: return
        viewModelScope.launch {
            val userHash = activeUserHash ?: monevRepository.getParticipantUserHash()
            if (userHash.isNullOrBlank()) {
                _uiState.update { state ->
                    state.copy(
                        donationSheet = state.donationSheet?.copy(
                            errorMessage = "ID peserta belum tersedia untuk verifikasi lisensi.",
                        ),
                    )
                }
                return@launch
            }
            _uiState.update { state ->
                state.copy(donationSheet = state.donationSheet?.copy(isCheckingStatus = true))
            }
            val finished = pollSingleStatus(txId, userHash)
            _uiState.update { state ->
                state.copy(donationSheet = state.donationSheet?.copy(isCheckingStatus = false))
            }
            if (finished) {
                pollJob?.cancel()
            }
        }
    }

    private fun startPollingOrder(transactionId: String, userHash: String) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            repeat(maxPollAttempts) {
                if (!isActive) return@launch
                delay(pollIntervalMillis)
                if (!isActive) return@launch
                val finished = pollSingleStatus(transactionId, userHash)
                if (finished) return@launch
            }
        }
    }

    /** Returns true when the order reached a terminal state (PAID verified/failed, EXPIRED, FAILED). */
    private suspend fun pollSingleStatus(transactionId: String, userHash: String): Boolean {
        val result = donationRepository.checkDonationStatus(transactionId)
        val statusResult = result.getOrNull() ?: return false

        return when (statusResult.status) {
            DonationPaymentStatus.PENDING -> false
            DonationPaymentStatus.EXPIRED -> {
                _uiState.update { state ->
                    state.copy(
                        donationSheet = state.donationSheet?.copy(
                            status = DonationPaymentStatus.EXPIRED,
                            errorMessage = "Kode QRIS telah kedaluwarsa. Silakan buat ulang.",
                        ),
                    )
                }
                true
            }

            DonationPaymentStatus.FAILED -> {
                _uiState.update { state ->
                    state.copy(
                        donationSheet = state.donationSheet?.copy(
                            status = DonationPaymentStatus.FAILED,
                            errorMessage = "Pembayaran gagal diproses.",
                        ),
                    )
                }
                true
            }

            DonationPaymentStatus.PAID -> {
                val token = statusResult.licenseToken
                if (token.isNullOrBlank()) {
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                status = DonationPaymentStatus.PAID,
                                errorMessage = "Pembayaran diterima, menunggu token lisensi. Ketuk Cek Status.",
                            ),
                        )
                    }
                    return false
                }

                val verifyResult = themeRepository.verifyAndSaveLicense(
                    licenseToken = token,
                    expectedUserHash = userHash,
                )
                verifyResult.onSuccess { payload ->
                    widgetUpdater.updateAllWidgets()
                    viewModelScope.launch { runCatching { onThemeSynced() } }
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                status = DonationPaymentStatus.PAID,
                                errorMessage = null,
                                unlockedSuccessMessage = "Donasi diterima!",
                                unlockedLicenseIsBound = payload.isDeviceBound,
                                unlockedRecoveryCode = if (payload.isDeviceBound) payload.transactionId else null,
                            ),
                        )
                    }
                }.onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                status = DonationPaymentStatus.PAID,
                                errorMessage = "Verifikasi lisensi Ed25519 gagal: ${err.message}",
                            ),
                        )
                    }
                }
                true
            }
        }
    }

    fun dismissDonationSheet() {
        pollJob?.cancel()
        pollJob = null
        _uiState.update { it.copy(donationSheet = null) }
    }

    fun clearUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    override fun onCleared() {
        pollJob?.cancel()
        super.onCleared()
    }
}
