package id.monev.widget.ui.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.SUPPORTER_FRIEND_LIMIT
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
    /** False on a holiday or scheduled off day, when nudging a friend would only be noise. */
    val isWorkDay: Boolean = true,
    val zoneId: ZoneId = ZoneId.of("Asia/Jakarta"),
)

/** Drives opt-in, invite, accept/decline, unlink and refresh for Tracking Teman. */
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
        launchWork { buddyRepository.refresh().map { } }
    }

    fun enable(nickname: String) {
        launchWork(success = "Tracking Teman aktif. Bagikan kode undanganmu ke teman.") {
            buddyRepository.enable(nickname).map { }
        }
    }

    fun addFriend(code: String) {
        launchWork(success = "Permintaan terkirim. Temanmu perlu menerimanya dulu.") {
            buddyRepository.sendRequest(code)
        }
    }

    fun respond(fromHandle: String, accept: Boolean) {
        launchWork(success = if (accept) "Teman ditambahkan." else "Permintaan ditolak.") {
            buddyRepository.respond(fromHandle, accept).onSuccess { buddyRepository.refresh() }
        }
    }

    fun unlink(handle: String) {
        launchWork(success = "Teman dihapus dari daftar.") {
            buddyRepository.unlink(handle).onSuccess { buddyRepository.refresh() }
        }
    }

    fun disable() {
        launchWork(success = "Tracking Teman dinonaktifkan dan datamu dihapus dari server.") {
            buddyRepository.disable()
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun launchWork(success: String? = null, block: suspend () -> Result<Unit>) {
        if (_uiState.value.isWorking) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWorking = true, message = null) }
            val result = block()
            _uiState.update { state ->
                state.copy(
                    isWorking = false,
                    message = result.fold(
                        onSuccess = { success },
                        onFailure = { friendlyMessage(it) },
                    ),
                )
            }
        }
    }

    companion object {
        fun friendlyMessage(error: Throwable): String {
            if (error is BuddyApiException) {
                return when (error.errorCode) {
                    "code_not_found" -> "Kode undangan tidak ditemukan."
                    "already_friends" -> "Kalian sudah berteman."
                    "already_requested" -> "Permintaan sudah terkirim, tunggu temanmu menerimanya."
                    "incoming_request_exists" -> "Orang ini sudah mengirim permintaan ke kamu. Terima di daftar permintaan."
                    "friend_limit_reached" -> "Daftar temanmu penuh. Supporter bisa menambah hingga $SUPPORTER_FRIEND_LIMIT teman."
                    "requester_limit_reached" -> "Daftar teman orang itu penuh."
                    "self_request" -> "Itu kode undanganmu sendiri."
                    "too_many_pending" -> "Orang ini punya terlalu banyak permintaan yang belum dijawab."
                    "request_not_found" -> "Permintaan sudah tidak ada."
                    "requester_gone" -> "Orang itu sudah tidak memakai Tracking Teman."
                    "temporarily_unavailable" -> "Server sedang sibuk. Coba lagi beberapa saat lagi."
                    else -> error.message.orEmpty().ifBlank { "Terjadi kesalahan pada server Tracking Teman." }
                }
            }
            return error.message.orEmpty().ifBlank { "Terjadi kesalahan." }
        }
    }
}
