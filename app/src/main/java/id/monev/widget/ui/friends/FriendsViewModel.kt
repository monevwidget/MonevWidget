package id.monev.widget.ui.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.usecase.MonevStatsCalculator
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** UI state for [FriendsScreen]. */
data class FriendsUiState(
    val buddy: BuddyState = BuddyState(),
    val isWorking: Boolean = false,
    val message: String? = null,
    /** False on a holiday or scheduled off day, when nudging a member would only be noise. */
    val isWorkDay: Boolean = true,
    val zoneId: ZoneId = ZoneId.of("Asia/Jakarta"),
)

/** Drives opt-in, group create/join/leave/rotate, per-group alert opt-in, and refresh for Tracking Grup. */
class FriendsViewModel(
    private val buddyRepository: BuddyRepository,
    private val monevRepository: MonevRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FriendsUiState(buddy = BuddyState()))
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            buddyRepository.stateFlow.collect { state ->
                _uiState.update { it.copy(buddy = state) }
            }
        }
        viewModelScope.launch {
            val snapshot = monevRepository.getCachedSnapshot()
            if (snapshot != null) {
                _uiState.update {
                    it.copy(
                        isWorkDay = !snapshot.isTodayHoliday,
                        zoneId = MonevStatsCalculator.resolveZoneId(snapshot.profile.provinceCode),
                    )
                }
            }
            if (buddyRepository.getState().isEnabled) {
                refresh()
            }
        }
    }

    fun refresh() {
        launchUnitWork { buddyRepository.refresh().map { } }
    }

    fun enable(nickname: String) {
        launchUnitWork(successMessage = "Tracking Grup aktif.") {
            buddyRepository.enable(nickname).map { }
        }
    }

    fun createGroup(name: String) {
        launchMessageWork {
            buddyRepository.createGroup(name).map { group ->
                "Grup \"${group.name}\" siap. Bagikan kodenya ke temanmu."
            }
        }
    }

    fun joinGroup(code: String) {
        launchUnitWork(successMessage = "Berhasil bergabung ke grup.") {
            buddyRepository.joinGroup(code).map { }
        }
    }

    fun leaveGroup(groupId: String) {
        launchUnitWork(successMessage = "Kamu keluar dari grup.") {
            buddyRepository.leaveGroup(groupId)
        }
    }

    fun rotateGroupCode(groupId: String) {
        launchUnitWork(successMessage = "Kode grup diperbarui. Bagikan kode baru ke teman berikutnya.") {
            buddyRepository.rotateGroupCode(groupId).map { }
        }
    }

    fun setGroupNotifyEnabled(groupId: String, enabled: Boolean) {
        viewModelScope.launch {
            buddyRepository.setGroupNotifyEnabled(groupId, enabled)
                .onFailure { error ->
                    _uiState.update { it.copy(message = friendlyMessage(error)) }
                }
        }
    }

    fun disable() {
        launchUnitWork(successMessage = "Tracking Grup dinonaktifkan.") {
            buddyRepository.disable()
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun launchUnitWork(successMessage: String? = null, block: suspend () -> Result<Unit>) {
        launchMessageWork { block().map { successMessage } }
    }

    private fun launchMessageWork(block: suspend () -> Result<String?>) {
        if (_uiState.value.isWorking) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWorking = true, message = null) }
            block()
                .onSuccess { msg -> _uiState.update { it.copy(isWorking = false, message = msg ?: it.message) } }
                .onFailure { error -> _uiState.update { it.copy(isWorking = false, message = friendlyMessage(error)) } }
        }
    }

    companion object {
        fun friendlyMessage(error: Throwable): String {
            val api = error as? BuddyApiException
                ?: return error.message?.takeIf { it.isNotBlank() } ?: "Terjadi kesalahan."
            return when (api.errorCode) {
                "invalid_nickname" -> "Nama panggilan 1-24 karakter: huruf, angka, spasi, titik, strip, garis bawah atau apostrof."
                "invalid_group_name" -> "Nama grup 1-32 karakter yang valid."
                "invalid_group_code" -> "Kode grup tidak ditemukan atau formatnya salah. Contoh: GR-ABCD-EFGH."
                "group_not_found" -> "Kode grup tidak ditemukan."
                "group_full" -> "Anggota grup ini sudah penuh."
                "group_limit_reached" -> "Batas grup yang kamu buat sudah penuh. Donasi untuk membuat lebih banyak grup."
                "already_member" -> "Kamu sudah menjadi anggota grup ini."
                "not_group_owner" -> "Hanya pembuat grup yang dapat mengganti kode grup."
                "not_a_member" -> "Kamu bukan anggota grup ini."
                "rate_limited" -> "Terlalu banyak permintaan. Tunggu sebentar lalu coba lagi."
                else -> api.message?.takeIf { it.isNotBlank() } ?: "Gagal menghubungi server Tracking Grup."
            }
        }
    }
}
