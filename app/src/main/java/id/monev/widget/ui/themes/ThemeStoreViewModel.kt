package id.monev.widget.ui.themes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.BuildConfig
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationPaymentStatus
import id.monev.widget.domain.repository.DonationRepository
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
    val selectedTier: ThemeTier = ThemeTier.ESTEH_5K,
    val isCreatingOrder: Boolean = false,
    val isCheckingStatus: Boolean = false,
    val order: DonationOrder? = null,
    val status: DonationPaymentStatus = DonationPaymentStatus.PENDING,
    val errorMessage: String? = null,
    val unlockedSuccessMessage: String? = null,
)

/** UI state for [ThemeStoreScreen]. */
data class ThemeStoreUiState(
    val themes: List<ThemePack> = ThemeCatalog.allThemes,
    val activeThemeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val isPublicKeyConfigured: Boolean = false,
    val isSelectingTheme: Boolean = false,
    val userMessage: String? = null,
    val donationSheet: DonationSheetState? = null,
)

/** Manages theme selection, Mayar.id QRIS order creation, status polling, and Ed25519 license unlock. */
class ThemeStoreViewModel(
    private val monevRepository: MonevRepository,
    private val themeRepository: ThemePreferenceRepository,
    private val donationRepository: DonationRepository,
    private val widgetUpdater: WidgetUpdater,
    private val ed25519PublicKeyConfigured: Boolean = BuildConfig.ED25519_PUBLIC_KEY_B64.isNotBlank(),
    private val pollIntervalMillis: Long = 3_000L,
    private val maxPollAttempts: Int = 100,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ThemeStoreUiState(isPublicKeyConfigured = ed25519PublicKeyConfigured),
    )
    val uiState: StateFlow<ThemeStoreUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null
    private var activeUserHash: String? = null

    init {
        observeThemePreferences()
    }

    private fun observeThemePreferences() {
        viewModelScope.launch {
            themeRepository.preferencesFlow.collect { prefs ->
                val resolved = ThemeCatalog.resolveWithUnlocked(prefs.unlockedThemeIds)
                _uiState.update { state ->
                    state.copy(
                        themes = resolved,
                        activeThemeId = prefs.activeThemeId,
                    )
                }
            }
        }
    }

    fun selectTheme(themeId: String) {
        val pack = _uiState.value.themes.firstOrNull { it.id == themeId } ?: return
        if (!pack.isUnlocked) {
            val requiredTier = if (pack.tier == ThemeTier.FREE) ThemeTier.ESTEH_5K else pack.tier
            openDonationSheet(requiredTier)
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSelectingTheme = true, userMessage = null) }
            themeRepository.selectTheme(themeId)
                .onSuccess {
                    widgetUpdater.updateAllWidgets()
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

    fun openDonationSheet(initialTier: ThemeTier = ThemeTier.ESTEH_5K) {
        val normalizedTier = if (initialTier == ThemeTier.FREE) ThemeTier.ESTEH_5K else initialTier
        pollJob?.cancel()
        _uiState.update { state ->
            state.copy(
                donationSheet = DonationSheetState(
                    selectedTier = normalizedTier,
                    errorMessage = if (!ed25519PublicKeyConfigured) {
                        "Public key Ed25519 belum dikonfigurasi pada build ini. Verifikasi lisensi offline dinonaktifkan."
                    } else {
                        null
                    },
                ),
            )
        }
        if (ed25519PublicKeyConfigured) {
            startDonation(normalizedTier)
        }
    }

    fun selectDonationTier(tier: ThemeTier) {
        val normalizedTier = if (tier == ThemeTier.FREE) ThemeTier.ESTEH_5K else tier
        val currentSheet = _uiState.value.donationSheet ?: return
        if (currentSheet.selectedTier == normalizedTier &&
            currentSheet.order != null &&
            currentSheet.status == DonationPaymentStatus.PENDING &&
            currentSheet.errorMessage == null
        ) {
            return
        }
        startDonation(normalizedTier)
    }

    fun startDonation(tier: ThemeTier = _uiState.value.donationSheet?.selectedTier ?: ThemeTier.ESTEH_5K) {
        val normalizedTier = if (tier == ThemeTier.FREE) ThemeTier.ESTEH_5K else tier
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

            donationRepository.createDonation(userHash = userHash, tier = normalizedTier)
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
                verifyResult.onSuccess {
                    widgetUpdater.updateAllWidgets()
                    _uiState.update { state ->
                        state.copy(
                            donationSheet = state.donationSheet?.copy(
                                status = DonationPaymentStatus.PAID,
                                errorMessage = null,
                                unlockedSuccessMessage = "Pembayaran terverifikasi! Tema berhasil dibuka permanen.",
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
