package id.monev.widget.ui.autosubmit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.AutoSubmitScheduler
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.repository.AutoSubmitUseCase
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.usecase.AutoSubmitGuard
import id.monev.widget.domain.usecase.AutoSubmitSchedule
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import id.monev.widget.domain.usecase.MonevStatsCalculator
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DraftField { ACTIVITY, LESSON, OBSTACLES }

data class AutoSubmitUiState(
    val settings: AutoSubmitSettings = AutoSubmitSettings(),
    val today: String = "",
    val activityLog: String = "",
    val lessonLearned: String = "",
    val obstacles: String = "",
    val draftSaved: Boolean = false,
    val canScheduleExactAlarms: Boolean = true,
    val showDisclaimer: Boolean = false,
    val isRunningDryRun: Boolean = false,
    val dryRun: AutoSubmitReport? = null,
    val showSendConfirm: Boolean = false,
    val isSending: Boolean = false,
    val sendResult: AutoSubmitReport? = null,
    val message: String? = null,
) {
    val draftIsValid: Boolean
        get() = listOf(activityLog, lessonLearned, obstacles).all { it.trim().length >= AutoSubmitGuard.MIN_FIELD_LENGTH }

    /** A real send needs the feature on and a valid draft that is saved exactly as shown. */
    val canSendNow: Boolean
        get() = settings.enabled && draftIsValid && draftSaved && !isSending
}

/** Settings, opt-in and draft editor for the 23:50 safety net. Nothing is armed until the user accepts the notice. */
class AutoSubmitViewModel(
    private val store: AutoSubmitStore,
    private val runner: AutoSubmitUseCase,
    private val scheduler: AutoSubmitScheduler,
    private val monevRepository: MonevRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(AutoSubmitUiState())
    val uiState: StateFlow<AutoSubmitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val snapshot = monevRepository.getCachedSnapshot()
            val zone = snapshot?.let { MonevStatsCalculator.resolveZoneId(it.profile.provinceCode) } ?: ZoneId.systemDefault()
            val today = LocalDate.now(zone).toString()
            // The alarms need the participant's zone even before the first run.
            if (snapshot != null && store.getSettings().zoneId != zone.id) {
                store.updateSettings { it.copy(zoneId = zone.id) }
            }
            val draft = store.getDraft()?.takeIf { it.date == today }
            _uiState.update {
                it.copy(
                    settings = store.getSettings(),
                    today = today,
                    activityLog = draft?.activityLog.orEmpty(),
                    lessonLearned = draft?.lessonLearned.orEmpty(),
                    obstacles = draft?.obstacles.orEmpty(),
                    draftSaved = draft != null,
                    canScheduleExactAlarms = scheduler.canScheduleExactAlarms(),
                )
            }
        }
    }

    fun refreshPlatform() {
        _uiState.update { it.copy(canScheduleExactAlarms = scheduler.canScheduleExactAlarms(), settings = store.getSettings()) }
    }

    fun onFieldChange(field: DraftField, text: String) {
        _uiState.update {
            when (field) {
                DraftField.ACTIVITY -> it.copy(activityLog = text, draftSaved = false)
                DraftField.LESSON -> it.copy(lessonLearned = text, draftSaved = false)
                DraftField.OBSTACLES -> it.copy(obstacles = text, draftSaved = false)
            }
        }
    }

    fun saveDraft() {
        val state = _uiState.value
        if (state.today.isBlank()) return
        if (listOf(state.activityLog, state.lessonLearned, state.obstacles).all { it.isBlank() }) {
            store.saveDraft(null)
            _uiState.update { it.copy(draftSaved = false, message = "Draft dikosongkan.") }
            return
        }
        store.saveDraft(
            AutoInputDraft(
                date = state.today,
                activityLog = state.activityLog,
                lessonLearned = state.lessonLearned,
                obstacles = state.obstacles,
                savedAtEpochMillis = clockMillis(),
            ),
        )
        _uiState.update {
            it.copy(
                draftSaved = true,
                message = if (it.draftIsValid) {
                    "Draft untuk ${it.today} tersimpan."
                } else {
                    "Draft tersimpan, tetapi belum dikirim otomatis: tiap kolom minimal ${AutoSubmitGuard.MIN_FIELD_LENGTH} karakter."
                },
            )
        }
    }

    /** Enabling needs exact alarms and an explicit acceptance of the notice. */
    fun requestEnable() {
        if (!scheduler.canScheduleExactAlarms()) {
            _uiState.update {
                it.copy(
                    canScheduleExactAlarms = false,
                    message = "Izinkan alarm tepat waktu dulu di Setelan.",
                )
            }
            return
        }
        _uiState.update { it.copy(showDisclaimer = true) }
    }

    fun dismissDisclaimer() {
        _uiState.update { it.copy(showDisclaimer = false) }
    }

    fun setSubmitTime(hour: Int, minute: Int) {
        val clamped = AutoSubmitSchedule.clampSubmitTime(hour, minute)
        val settings = store.updateSettings {
            it.copy(submitHour = clamped.hour, submitMinute = clamped.minute)
        }
        if (settings.enabled) {
            scheduler.scheduleAll()
        }
        val lastCallLabel = AutoSubmitSchedule.formatTime(AutoSubmitSchedule.lastCallTime(settings))
        val submitLabel = AutoSubmitSchedule.formatTime(clamped)
        _uiState.update {
            it.copy(
                settings = settings,
                message = "Jadwal Auto-Input diatur ke pukul $submitLabel (pengingat pukul $lastCallLabel).",
            )
        }
    }

    fun confirmEnable() {
        val settings = store.updateSettings { it.copy(enabled = true, consentAtEpochMillis = clockMillis()) }
        scheduler.scheduleAll()
        val lastCallLabel = AutoSubmitSchedule.formatTime(AutoSubmitSchedule.lastCallTime(settings))
        val submitLabel = AutoSubmitSchedule.formatTime(AutoSubmitSchedule.submitTime(settings))
        _uiState.update {
            it.copy(
                settings = settings,
                showDisclaimer = false,
                message = "Auto-input aktif. Pemberitahuan pukul $lastCallLabel, pengiriman pukul $submitLabel.",
            )
        }
    }

    fun disable() {
        val settings = store.updateSettings { it.copy(enabled = false) }
        scheduler.cancelAll()
        _uiState.update { it.copy(settings = settings, message = "Auto-input dimatikan.") }
    }

    fun setSkipToday(skip: Boolean) {
        val today = _uiState.value.today
        val settings = store.updateSettings { it.copy(skipDate = if (skip) today else null) }
        _uiState.update { it.copy(settings = settings) }
    }

    /** Runs every check against live Monev data and builds the request, but sends nothing. */
    fun runDryRun() {
        if (_uiState.value.isRunningDryRun) return
        saveDraft()
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDryRun = true, dryRun = null) }
            val report = runner.run(AutoSubmitTrigger.DRY_RUN)
            _uiState.update { it.copy(isRunningDryRun = false, dryRun = report) }
        }
    }

    /** Step one of a supervised real send: show exactly what would go out and ask for confirmation. */
    fun requestSend() {
        val state = _uiState.value
        if (!state.canSendNow) {
            _uiState.update {
                it.copy(
                    message = when {
                        !it.settings.enabled -> "Aktifkan auto-input dulu."
                        !it.draftIsValid -> "Draft belum memenuhi minimal ${AutoSubmitGuard.MIN_FIELD_LENGTH} karakter di tiap kolom."
                        !it.draftSaved -> "Simpan draft dulu supaya yang dikirim sama dengan yang tampil."
                        else -> null
                    },
                )
            }
            return
        }
        _uiState.update { it.copy(showSendConfirm = true, sendResult = null) }
    }

    fun dismissSendConfirm() {
        _uiState.update { it.copy(showSendConfirm = false) }
    }

    /**
     * Sends NOW through the same MANUAL path as the notification button, so there is only one real-send code path.
     * The run is shielded from cancellation: leaving the screen must never abandon a POST halfway.
     */
    fun confirmSend() {
        if (_uiState.value.isSending) return
        _uiState.update { it.copy(showSendConfirm = false, isSending = true, sendResult = null) }
        viewModelScope.launch {
            val report = withContext(NonCancellable) { runner.run(AutoSubmitTrigger.MANUAL) }
            if (report is AutoSubmitReport.Submitted) {
                withContext(NonCancellable) { runCatching { monevRepository.refreshSnapshot(forceRefresh = true) } }
            }
            _uiState.update { it.copy(isSending = false, sendResult = report, settings = store.getSettings()) }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
