package id.monev.widget.domain.repository

import id.monev.widget.domain.usecase.AlarmHeartbeat
import id.monev.widget.domain.usecase.PlatformSnapshot

/** Reads what the device currently allows. */
interface PlatformProbe {
    fun snapshot(): PlatformSnapshot
}

/** What the user has told the app about the setup, since some steps cannot be verified by the system. */
interface ReadinessStore {
    fun isSetupSeen(): Boolean

    fun markSetupSeen()

    fun isAutostartAcknowledged(): Boolean

    fun acknowledgeAutostart()
}

/** Persistence for [AlarmHeartbeat]; written by the alarm receiver, the scheduler and the check worker. */
interface AlarmHeartbeatStore {
    fun read(): AlarmHeartbeat

    fun update(transform: (AlarmHeartbeat) -> AlarmHeartbeat): AlarmHeartbeat
}
