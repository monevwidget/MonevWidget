package id.monev.widget.domain.usecase

import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Facts about the daily 17:00 alarm, all epoch millis (0 = never). Two signals are kept apart on purpose:
 * [lastFiredMillis] is set only by the alarm itself, while [lastCheckRanMillis] is set by any attendance check,
 * including the fallback worker. If the fallback also counted as "the alarm fired" it would hide exactly the
 * failure we want to detect: an OEM killing exact alarms.
 */
data class AlarmHeartbeat(
    /** Trigger time of the alarm that is currently armed. */
    val armedForMillis: Long = 0L,
    /** When the exact daily alarm last actually fired. */
    val lastFiredMillis: Long = 0L,
    /** Trigger time of the latest alarm that never fired. */
    val lastMissedForMillis: Long = 0L,
    /** When an attendance check last ran, whatever started it. */
    val lastCheckRanMillis: Long = 0L,
)

sealed interface AlarmStatus {
    data object Ok : AlarmStatus

    /** The alarm armed for [triggerMillis] never fired. The phone may simply have been off. */
    data class Missed(val triggerMillis: Long) : AlarmStatus
}

/** Pure rules for noticing that the system silently dropped our alarm. */
object AlarmHealth {
    /** An alarm that has not fired this long after its trigger time is considered lost. */
    const val GRACE_MILLIS = 20 * 60 * 1000L

    /**
     * Called every time the alarm is (re)armed. If the alarm armed before was due more than [GRACE_MILLIS] ago and
     * never fired, remember it as missed BEFORE the new trigger replaces it; once replaced the evidence is gone.
     */
    fun onArm(heartbeat: AlarmHeartbeat, nowMillis: Long, newTriggerMillis: Long): AlarmHeartbeat {
        val previous = heartbeat.armedForMillis
        val missed = previous > 0L &&
            previous != newTriggerMillis &&
            heartbeat.lastFiredMillis < previous &&
            nowMillis >= previous + GRACE_MILLIS
        return heartbeat.copy(
            armedForMillis = newTriggerMillis,
            lastMissedForMillis = if (missed) previous else heartbeat.lastMissedForMillis,
        )
    }

    fun onFire(heartbeat: AlarmHeartbeat, nowMillis: Long): AlarmHeartbeat = heartbeat.copy(lastFiredMillis = nowMillis)

    fun onCheckRan(heartbeat: AlarmHeartbeat, nowMillis: Long): AlarmHeartbeat =
        heartbeat.copy(lastCheckRanMillis = nowMillis)

    /** A miss stays visible until the alarm fires again; a later successful fire clears it. */
    fun status(heartbeat: AlarmHeartbeat): AlarmStatus =
        if (heartbeat.lastMissedForMillis > 0L && heartbeat.lastFiredMillis < heartbeat.lastMissedForMillis) {
            AlarmStatus.Missed(heartbeat.lastMissedForMillis)
        } else {
            AlarmStatus.Ok
        }
}

/** When the hourly fallback worker should deliver the reminder itself because the alarms look dead. */
object WatchdogPolicy {
    val WINDOW_START: LocalTime = LocalTime.of(17, 5)
    val WINDOW_END: LocalTime = LocalTime.of(23, 10)

    /** The hourly alarm normally keeps checks fresh; older than this means the alarms did not run. */
    const val STALE_AFTER_MILLIS = 70 * 60 * 1000L

    fun shouldRunFallbackCheck(now: ZonedDateTime, lastCheckRanMillis: Long, hasSession: Boolean): Boolean {
        if (!hasSession) return false
        val time = now.toLocalTime()
        if (time < WINDOW_START || time > WINDOW_END) return false
        return now.toInstant().toEpochMilli() - lastCheckRanMillis > STALE_AFTER_MILLIS
    }
}
