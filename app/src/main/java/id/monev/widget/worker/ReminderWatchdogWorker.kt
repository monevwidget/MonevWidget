package id.monev.widget.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.monev.widget.MonevApplication
import id.monev.widget.data.local.SharedPrefsAlarmHeartbeatStore
import id.monev.widget.domain.usecase.MonevStatsCalculator
import id.monev.widget.domain.usecase.WatchdogPolicy
import id.monev.widget.widget.WidgetDependenciesBridge
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Hourly safety net under the exact alarms. JobScheduler-backed work survives some OEM task killers that drop
 * alarms, so this worker does two things: it re-arms the alarms if the system lost them, and during the evening it
 * delivers the reminder itself when no attendance check has run for over an hour.
 *
 * It never writes the alarm heartbeat: the dashboard warning must keep reflecting whether the ALARM fired.
 */
class ReminderWatchdogWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = WidgetDependenciesBridge.getMonevRepositoryOrNull(applicationContext) ?: return Result.success()
        try {
            val hasSession = runCatching { repo.hasValidSession() }.getOrDefault(false)
            if (hasSession) {
                runCatching { WidgetDependenciesBridge.getReminderScheduler(applicationContext).scheduleDailyReminder() }
            }
            runCatching { (applicationContext as? MonevApplication)?.autoSubmitScheduler?.scheduleAll() }
            runCatching { WidgetDependenciesBridge.getGroupReminderScheduler(applicationContext).syncSchedule() }

            val provinceCode = runCatching { repo.getCachedSnapshot()?.profile?.provinceCode }.getOrNull()
            val zone: ZoneId = MonevStatsCalculator.resolveZoneId(provinceCode)
            val now = ZonedDateTime.now(zone)
            val lastCheck = SharedPrefsAlarmHeartbeatStore(applicationContext).read().lastCheckRanMillis
            val triggeredFallback = WatchdogPolicy.shouldRunFallbackCheck(now, lastCheck, hasSession)
            if (triggeredFallback) {
                // MANUAL is not an alarm trigger: the check still decides by itself whether anyone must be reminded.
                AttendanceCheckWorker.enqueueOneShotCheck(applicationContext, AttendanceCheckWorker.TRIGGER_MANUAL)
            }
            val buddyStore = WidgetDependenciesBridge.getBuddyStoreOrNull(applicationContext)
            val hasBuddySession = runCatching { buddyStore?.getCredentials() != null }.getOrDefault(false)
            if (!triggeredFallback && (hasSession || hasBuddySession)) {
                WidgetSyncWorker.enqueueOneShotSync(applicationContext)
            }
            val activeSlot = GroupCheckScheduler.activeSlotKey(now)
            if (activeSlot != null &&
                hasBuddySession &&
                buddyStore != null &&
                buddyStore.getNotifyGroupIds().isNotEmpty() &&
                buddyStore.getLastGroupAlertSlot() != activeSlot
            ) {
                GroupCheckWorker.enqueueOneShotCheck(applicationContext)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A periodic safety net must never fail loudly; the next hour tries again.
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "monev_reminder_watchdog"

        /** Idempotent: KEEP leaves an already scheduled watchdog alone. */
        fun ensureScheduled(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReminderWatchdogWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
