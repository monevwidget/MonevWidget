package id.monev.widget.ui.setup

import androidx.lifecycle.ViewModel
import id.monev.widget.domain.repository.AlarmHeartbeatStore
import id.monev.widget.domain.repository.PlatformProbe
import id.monev.widget.domain.repository.ReadinessStore
import id.monev.widget.domain.usecase.AlarmHealth
import id.monev.widget.domain.usecase.ReadinessEvaluator
import id.monev.widget.domain.usecase.ReadinessReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the phone allows right now, plus whether the 17:00 alarm has really been firing. It is re-read on every
 * `refresh()` (the screens call it when they resume from the system settings), never cached across visits.
 */
class ReadinessViewModel(
    private val probe: PlatformProbe,
    private val store: ReadinessStore,
    private val heartbeat: AlarmHeartbeatStore,
) : ViewModel() {

    private val _report = MutableStateFlow(compute())
    val report: StateFlow<ReadinessReport> = _report.asStateFlow()

    fun refresh() {
        _report.value = compute()
    }

    /** OEM autostart cannot be read from Android, so the user confirms it by hand. */
    fun acknowledgeAutostart() {
        store.acknowledgeAutostart()
        refresh()
    }

    fun isSetupSeen(): Boolean = store.isSetupSeen()

    fun markSetupSeen() {
        store.markSetupSeen()
    }

    private fun compute(): ReadinessReport = ReadinessEvaluator.evaluate(
        platform = probe.snapshot(),
        autostartAcknowledged = store.isAutostartAcknowledged(),
        alarmStatus = AlarmHealth.status(heartbeat.read()),
    )
}
