package id.monev.widget.worker

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import id.monev.widget.MonevApplication
import java.time.LocalDate
import java.time.ZoneId

/**
 * Handles the safety-net alarms and the buttons on the last-call notification. Registered with
 * `exported="false"`: only this app's own alarms and notification PendingIntents can reach it.
 */
class AutoSubmitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? MonevApplication ?: return
        when (intent?.action) {
            AutoSubmitActions.LAST_CALL -> {
                // Alarms are one-shot: arm tomorrow's pair first, then do today's work.
                app.autoSubmitScheduler.scheduleAll()
                AutoSubmitWorker.enqueue(context, AutoSubmitWorker.MODE_LAST_CALL)
            }
            AutoSubmitActions.SUBMIT -> {
                app.autoSubmitScheduler.scheduleAll()
                AutoSubmitWorker.enqueue(context, AutoSubmitWorker.MODE_SUBMIT_SCHEDULED)
            }
            AutoSubmitActions.SEND_NOW -> {
                app.autoSubmitNotifier.cancelLastCall()
                AutoSubmitWorker.enqueue(context, AutoSubmitWorker.MODE_SUBMIT_MANUAL)
            }
            AutoSubmitActions.SKIP_TODAY -> {
                val zone = app.autoSubmitStore.getSettings().zoneId
                    ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
                val today = LocalDate.now(zone).toString()
                app.autoSubmitStore.updateSettings { it.copy(skipDate = today) }
                app.autoSubmitNotifier.cancelLastCall()
            }
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                app.autoSubmitScheduler.scheduleAll()
        }
    }
}
