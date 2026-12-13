package id.monev.widget.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import id.monev.widget.domain.repository.AutoSubmitScheduler
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.usecase.AutoSubmitSchedule
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Intent actions used by the safety-net alarms and the notification buttons. */
object AutoSubmitActions {
    const val LAST_CALL = "id.monev.widget.action.AUTO_SUBMIT_LAST_CALL"
    const val SUBMIT = "id.monev.widget.action.AUTO_SUBMIT_SUBMIT"
    const val SEND_NOW = "id.monev.widget.action.AUTO_SUBMIT_SEND_NOW"
    const val SKIP_TODAY = "id.monev.widget.action.AUTO_SUBMIT_SKIP_TODAY"
}

/**
 * Arms the 23:30 last-call and 23:50 submit alarms with [AlarmManager.setExactAndAllowWhileIdle] in the
 * participant's own timezone. Without the exact-alarm permission nothing is armed at all: an inexact alarm
 * could fire after 23:59, so the app refuses to promise 23:50 and the UI says so instead.
 */
class AutoSubmitSchedulerImpl(
    context: Context,
    private val store: AutoSubmitStore,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : AutoSubmitScheduler {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun canScheduleExactAlarms(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmManager.canScheduleExactAlarms() else true

    override fun scheduleAll() {
        val settings = store.getSettings()
        if (!settings.enabled || !canScheduleExactAlarms()) {
            cancelAll()
            return
        }
        val zone = settings.zoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), zone)
        arm(
            AutoSubmitActions.LAST_CALL,
            REQUEST_LAST_CALL,
            AutoSubmitSchedule.nextTriggerMillis(now, AutoSubmitSchedule.lastCallTime(settings)),
        )
        arm(
            AutoSubmitActions.SUBMIT,
            REQUEST_SUBMIT,
            AutoSubmitSchedule.nextTriggerMillis(now, AutoSubmitSchedule.submitTime(settings)),
        )
    }

    override fun cancelAll() {
        cancel(AutoSubmitActions.LAST_CALL, REQUEST_LAST_CALL)
        cancel(AutoSubmitActions.SUBMIT, REQUEST_SUBMIT)
    }

    private fun arm(action: String, requestCode: Int, triggerAtMillis: Long) {
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent(action, requestCode))
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call: leave nothing half-armed.
            cancelAll()
        }
    }

    private fun cancel(action: String, requestCode: Int) {
        val existing = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            Intent(appContext, AutoSubmitReceiver::class.java).setAction(action),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun pendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            appContext,
            requestCode,
            Intent(appContext, AutoSubmitReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        const val REQUEST_LAST_CALL = 2330
        const val REQUEST_SUBMIT = 2350

        /** Local time of the two alarms, for display. */
        val LAST_CALL_TIME: LocalTime = AutoSubmitSchedule.LAST_CALL
        val SUBMIT_TIME: LocalTime = AutoSubmitSchedule.SUBMIT
    }
}
