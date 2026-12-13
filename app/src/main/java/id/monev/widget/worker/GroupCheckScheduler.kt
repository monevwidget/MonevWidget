package id.monev.widget.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.domain.scheduler.GroupReminderScheduler
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Schedules opt-in hourly group attendance checks (`19:30`, `20:30`, `21:30`, `22:30` local participant time)
 * when at least one group has alerts enabled. Self-cancels cleanly whenever no groups are opted in.
 */
class GroupCheckScheduler(
    context: Context,
    private val buddyStore: BuddyLocalStore,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : GroupReminderScheduler {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun syncSchedule() {
        val enabled = runCatching {
            buddyStore.getCredentials() != null && buddyStore.getNotifyGroupIds().isNotEmpty()
        }.getOrDefault(false)
        if (!enabled) {
            cancelAll()
            return
        }
        val zone = runCatching { zoneProvider() }.getOrDefault(ZoneId.systemDefault())
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), zone)
        val triggerAtMillis = nextCheckTriggerMillis(now)
        scheduleAlarmCompat(triggerAtMillis, buildPendingIntent())
    }

    override fun scheduleNextCheck() {
        syncSchedule()
    }

    override fun cancelAll() {
        val existing = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_GROUP_CHECK,
            Intent(appContext, AlarmReceiver::class.java).setAction(ACTION_GROUP_CHECK),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun scheduleAlarmCompat(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                return
            } catch (_: SecurityException) {
                // Fall back to idle-allowed inexact alarm if exact alarm permission was revoked.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
    }

    private fun buildPendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        REQUEST_CODE_GROUP_CHECK,
        Intent(appContext, AlarmReceiver::class.java).setAction(ACTION_GROUP_CHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_GROUP_CHECK = "id.monev.widget.action.GROUP_CHECK"
        const val REQUEST_CODE_GROUP_CHECK = 2401

        val CHECK_SLOTS: List<LocalTime> = listOf(
            LocalTime.of(19, 30),
            LocalTime.of(20, 30),
            LocalTime.of(21, 30),
            LocalTime.of(22, 30),
        )

        private val EARLY_GRACE_MINUTES = 5L
        private val WINDOW_END: LocalTime = LocalTime.of(23, 25)

        /** Epoch millis of the strictly next group check slot after [now] (today or tomorrow 19:30). */
        fun nextCheckTriggerMillis(now: ZonedDateTime): Long {
            val today = now.toLocalDate()
            val todayCandidate = CHECK_SLOTS
                .map { slot -> today.atTime(slot).atZone(now.zone) }
                .firstOrNull { candidate -> candidate.isAfter(now) }
            val target = todayCandidate ?: today.plusDays(1).atTime(CHECK_SLOTS.first()).atZone(now.zone)
            return target.toInstant().toEpochMilli()
        }

        /**
         * Slot key (`YYYY-MM-DD|HH:mm`) matching the active evening window, with 5 minutes early-alarm grace,
         * or `null` outside `19:25..23:25`.
         */
        fun activeSlotKey(now: ZonedDateTime): String? {
            val time = now.toLocalTime()
            if (time.isBefore(CHECK_SLOTS.first().minusMinutes(EARLY_GRACE_MINUTES)) || !time.isBefore(WINDOW_END)) {
                return null
            }
            val adjusted = time.plusMinutes(EARLY_GRACE_MINUTES)
            val activeSlot = CHECK_SLOTS.lastOrNull { !it.isAfter(adjusted) } ?: return null
            return "${now.toLocalDate()}|${"%02d:%02d".format(activeSlot.hour, activeSlot.minute)}"
        }
    }
}
