package id.monev.widget.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** High-level hero status banner state derived from [DashboardSnapshot]. */
enum class DashboardBannerKind {
    SESSION_EXPIRED,
    HOLIDAY,
    NEEDS_REVISION,
    CHECKED_IN,
    ABSENT_OR_NOT_FILLED,
}

/** UI state rendered by [DashboardScreen]. */
data class DashboardUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val snapshot: DashboardSnapshot? = null,
    val activeTheme: ThemePack = ThemeCatalog.allThemes.first(),
    val errorMessage: String? = null,
    val sessionExpired: Boolean = false,
    val canScheduleExactAlarms: Boolean = true,
) {
    val bannerKind: DashboardBannerKind
        get() = resolveBannerKind(snapshot = snapshot, sessionExpired = sessionExpired)
}

internal fun resolveBannerKind(
    snapshot: DashboardSnapshot?,
    sessionExpired: Boolean,
): DashboardBannerKind {
    if (sessionExpired || snapshot?.sessionExpired == true) {
        return DashboardBannerKind.SESSION_EXPIRED
    }
    if (snapshot?.isTodayHoliday == true || snapshot?.today?.status == DayStatus.HOLIDAY) {
        return DashboardBannerKind.HOLIDAY
    }
    if (snapshot?.today?.status == DayStatus.NEEDS_REVISION) {
        return DashboardBannerKind.NEEDS_REVISION
    }
    if (snapshot?.hasCheckedInToday == true || snapshot?.today?.status == DayStatus.APPROVED) {
        return DashboardBannerKind.CHECKED_IN
    }
    return DashboardBannerKind.ABSENT_OR_NOT_FILLED
}

/** Coordinates dashboard snapshot sync, theme selection observation, and reminder/widget triggers. */
class DashboardViewModel(
    private val monevRepository: MonevRepository,
    private val themeRepository: ThemePreferenceRepository,
    private val reminderScheduler: ReminderScheduler,
    private val widgetUpdater: WidgetUpdater,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DashboardUiState(
            canScheduleExactAlarms = reminderScheduler.canScheduleExactAlarms(),
        ),
    )
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        observeSnapshot()
        observeActiveTheme()
        loadInitialData()
    }

    private fun observeSnapshot() {
        viewModelScope.launch {
            monevRepository.snapshotFlow.collect { snapshot ->
                if (snapshot != null) {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            snapshot = snapshot,
                            sessionExpired = snapshot.sessionExpired,
                        )
                    }
                }
            }
        }
    }

    private fun observeActiveTheme() {
        viewModelScope.launch {
            themeRepository.preferencesFlow.collect { prefs ->
                val resolvedThemes = ThemeCatalog.resolveWithUnlocked(prefs.unlockedThemeIds)
                val active = resolvedThemes.firstOrNull { it.id == prefs.activeThemeId }
                    ?: resolvedThemes.first()
                _uiState.update { state -> state.copy(activeTheme = active) }
            }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val cached = monevRepository.getCachedSnapshot()
            if (cached != null) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        snapshot = cached,
                        sessionExpired = cached.sessionExpired,
                    )
                }
            }
            refresh(forceRefresh = false)
        }
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isRefreshing = true,
                    errorMessage = null,
                    canScheduleExactAlarms = reminderScheduler.canScheduleExactAlarms(),
                )
            }
            val result = monevRepository.refreshSnapshot(forceRefresh = forceRefresh)
            result.onSuccess { snapshot ->
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        snapshot = snapshot,
                        sessionExpired = snapshot.sessionExpired,
                        errorMessage = null,
                    )
                }
                val needsRevisionToday = snapshot.today?.status == DayStatus.NEEDS_REVISION
                if (!snapshot.sessionExpired &&
                    !needsRevisionToday &&
                    (snapshot.hasCheckedInToday || snapshot.isTodayHoliday)
                ) {
                    reminderScheduler.cancelTodayRetries()
                }
                widgetUpdater.updateAllWidgets()
            }.onFailure { error ->
                val isAuthError = error is MonevException.SessionExpiredException ||
                    error is MonevException.UnauthenticatedException
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        sessionExpired = isAuthError || state.sessionExpired,
                        errorMessage = error.message ?: "Gagal memperbarui data Monev.",
                    )
                }
            }
        }
    }

    fun recheckPlatformPermissions() {
        _uiState.update { state ->
            state.copy(canScheduleExactAlarms = reminderScheduler.canScheduleExactAlarms())
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
