package id.monev.widget.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import id.monev.widget.data.local.SharedPrefsAlarmHeartbeatStore
import id.monev.widget.domain.repository.AlarmHeartbeatStore
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.usecase.AlarmHealth
import java.time.ZonedDateTime

/**
 * [ReminderScheduler] backed by [AlarmManager.setExactAndAllowWhileIdle] with graceful
 * fallback to [AlarmManager.setAndAllowWhileIdle] when exact alarm permission is denied.
 */
class DailyReminderSchedulerImpl(
    context: Context,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now() },
    private val heartbeatStore: AlarmHeartbeatStore = SharedPrefsAlarmHeartbeatStore(context),
) : ReminderScheduler {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun scheduleDailyReminder() {
        val now = clock()
        val triggerAtMillis = ReminderDecisionEngine.computeNextDailyReminderTriggerMillis(now)
        // Must happen before the new alarm replaces the old one: this is when a dead alarm is still provable.
        runCatching {
            heartbeatStore.update { AlarmHealth.onArm(it, now.toInstant().toEpochMilli(), triggerAtMillis) }
        }
        val pendingIntent = buildAlarmPendingIntent(
            action = ACTION_DAILY_REMINDER,
            requestCode = REQUEST_CODE_DAILY_REMINDER,
        )
        scheduleAlarmCompat(triggerAtMillis, pendingIntent)
    }

    override fun scheduleNextHourlyRetry(hour: Int) {
        val triggerAtMillis = ReminderDecisionEngine.computeHourlyRetryTriggerMillis(clock(), hour) ?: return
        val pendingIntent = buildAlarmPendingIntent(
            action = ACTION_HOURLY_RETRY,
            requestCode = REQUEST_CODE_HOURLY_RETRY,
            retryHour = hour,
        )
        scheduleAlarmCompat(triggerAtMillis, pendingIntent)
    }

    override fun cancelTodayRetries() {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = ACTION_HOURLY_RETRY
        }
        val existing = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_HOURLY_RETRY,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    override fun rescheduleAll() {
        scheduleDailyReminder()
    }

    override fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun scheduleAlarmCompat(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
    ) {
        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
                return
            } catch (_: SecurityException) {
                // Fall through to inexact idle-allowed alarm if permission was revoked at runtime.
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent,
        )
    }

    private fun buildAlarmPendingIntent(
        action: String,
        requestCode: Int,
        retryHour: Int? = null,
    ): PendingIntent {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            this.action = action
            if (retryHour != null) {
                putExtra(EXTRA_RETRY_HOUR, retryHour)
            }
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_DAILY_REMINDER = "id.monev.widget.action.DAILY_REMINDER"
        const val ACTION_HOURLY_RETRY = "id.monev.widget.action.HOURLY_RETRY"
        const val EXTRA_RETRY_HOUR = "extra_retry_hour"

        const val REQUEST_CODE_DAILY_REMINDER = 1700
        const val REQUEST_CODE_HOURLY_RETRY = 1800
    }
}
