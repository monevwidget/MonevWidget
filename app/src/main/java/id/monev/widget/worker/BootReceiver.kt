package id.monev.widget.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import id.monev.widget.MonevApplication
import id.monev.widget.widget.WidgetDependenciesBridge
import java.time.ZonedDateTime

/** Re-registers daily alarms and checks attendance state after device reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in HANDLED_ACTIONS) return

        WidgetDependenciesBridge.getReminderScheduler(context).rescheduleAll()
        WidgetDependenciesBridge.getGroupReminderScheduler(context).syncSchedule()
        // No-op unless the user opted in to the configurable Auto-Input safety net.
        (context.applicationContext as? MonevApplication)?.autoSubmitScheduler?.scheduleAll()

        val now = ZonedDateTime.now()
        if (ReminderDecisionEngine.isInEveningRetryWindow(now) ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AttendanceCheckWorker.enqueueOneShotCheck(
                context = context,
                triggerSource = AttendanceCheckWorker.TRIGGER_BOOT,
            )
        }
    }

    companion object {
        private val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
