package id.monev.widget.worker

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import id.monev.widget.widget.WidgetDependenciesBridge

/** Receives 17:00 daily and 18:00..23:00 hourly retry alarms to run [AttendanceCheckWorker]. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val scheduler = WidgetDependenciesBridge.getReminderScheduler(context)

        when (action) {
            DailyReminderSchedulerImpl.ACTION_DAILY_REMINDER -> {
                // Re-arm tomorrow's 17:00 alarm immediately because setExactAndAllowWhileIdle is one-shot.
                scheduler.scheduleDailyReminder()
                AttendanceCheckWorker.enqueueOneShotCheck(
                    context = context,
                    triggerSource = AttendanceCheckWorker.TRIGGER_ALARM_DAILY,
                )
            }
            DailyReminderSchedulerImpl.ACTION_HOURLY_RETRY -> {
                AttendanceCheckWorker.enqueueOneShotCheck(
                    context = context,
                    triggerSource = AttendanceCheckWorker.TRIGGER_ALARM_RETRY,
                )
            }
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                scheduler.rescheduleAll()
            }
        }
    }
}
