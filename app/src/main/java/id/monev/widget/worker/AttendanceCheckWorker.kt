package id.monev.widget.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.monev.widget.data.local.SharedPrefsAlarmHeartbeatStore
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.usecase.AlarmHealth
import id.monev.widget.widget.WidgetDependenciesBridge
import id.monev.widget.widget.WidgetThemeAssets
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException

/**
 * Background worker invoked at 17:00 and hourly (18:00..23:00) to sync Monev attendance,
 * refresh all homescreen widgets, and post/stop adaptive notifications.
 */
class AttendanceCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        runCatching {
            SharedPrefsAlarmHeartbeatStore(applicationContext).update { AlarmHealth.onCheckRan(it, System.currentTimeMillis()) }
        }
        val repo = WidgetDependenciesBridge.getMonevRepositoryOrNull(applicationContext)
            ?: return Result.failure()
        val scheduler = WidgetDependenciesBridge.getReminderScheduler(applicationContext)
        val widgetUpdater = WidgetDependenciesBridge.getWidgetUpdater(applicationContext)
        val notificationHelper = MonevNotificationHelper(applicationContext)

        if (!runCatching { repo.hasValidSession() }.getOrDefault(false)) {
            scheduler.cancelTodayRetries()
            runCatching { widgetUpdater.updateAllWidgets() }
            return Result.success()
        }

        val syncResult: kotlin.Result<id.monev.widget.domain.model.DashboardSnapshot> = try {
            repo.refreshSnapshot(forceRefresh = true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            kotlin.Result.failure(t)
        }

        runCatching { widgetUpdater.updateAllWidgets() }

        val snapshot = syncResult.getOrNull()
        val zoneId = WidgetThemeAssets.resolveParticipantZoneId(snapshot?.profile?.provinceCode)
        val now = ZonedDateTime.now(zoneId)
        val triggerSource = inputData.getString(KEY_TRIGGER_SOURCE) ?: TRIGGER_ALARM_DAILY
        val isAlarmTrigger = triggerSource == TRIGGER_ALARM_DAILY ||
            triggerSource == TRIGGER_ALARM_RETRY

        val decision = ReminderDecisionEngine.evaluate(
            syncResult = syncResult,
            now = now,
            sessionExpiredAlreadyNotified = notificationHelper.isSessionExpiredNotified(),
            isAlarmTrigger = isAlarmTrigger,
        )

        when (decision) {
            ReminderDecisionEngine.AttendanceCheckDecision.CheckedInOrHoliday -> {
                notificationHelper.markSessionExpiredNotified(false)
                notificationHelper.cancelSessionExpiredNotification()
                notificationHelper.cancelAttendanceReminder()
                scheduler.cancelTodayRetries()
                val todayStr = now.toLocalDate().toString()
                if (snapshot != null &&
                    !snapshot.isFromCache &&
                    !snapshot.isTodayHoliday &&
                    snapshot.today?.status != DayStatus.HOLIDAY &&
                    snapshot.hasCheckedInToday &&
                    notificationHelper.shouldCelebrateCheckIn(todayStr)
                ) {
                    notificationHelper.showAttendanceSuccessNotification(todayStr, snapshot.currentStreak)
                }
            }
            ReminderDecisionEngine.AttendanceCheckDecision.InactiveOrNotStarted,
            ReminderDecisionEngine.AttendanceCheckDecision.Unauthenticated, -> {
                scheduler.cancelTodayRetries()
            }
            is ReminderDecisionEngine.AttendanceCheckDecision.NotifySessionExpired -> {
                scheduler.cancelTodayRetries()
                if (decision.shouldPostNotification) {
                    notificationHelper.showSessionExpiredNotification()
                    notificationHelper.markSessionExpiredNotified(true)
                }
            }
            is ReminderDecisionEngine.AttendanceCheckDecision.RemindAndScheduleRetry -> {
                notificationHelper.markSessionExpiredNotified(false)
                notificationHelper.cancelSessionExpiredNotification()
                notificationHelper.showAttendanceReminder(
                    title = decision.title,
                    message = decision.message,
                    isUrgent = decision.isUrgent,
                    remindedDate = now.toLocalDate().toString(),
                )
                val nextHour = decision.nextRetryHour
                if (nextHour != null) {
                    scheduler.scheduleNextHourlyRetry(nextHour)
                } else {
                    scheduler.cancelTodayRetries()
                }
            }
            is ReminderDecisionEngine.AttendanceCheckDecision.RetryLaterSilently -> {
                val nextHour = decision.nextRetryHour
                if (nextHour != null) {
                    scheduler.scheduleNextHourlyRetry(nextHour)
                }
            }
        }

        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "monev_attendance_check_work"
        const val KEY_TRIGGER_SOURCE = "trigger_source"

        const val TRIGGER_ALARM_DAILY = "alarm_daily"
        const val TRIGGER_ALARM_RETRY = "alarm_retry"
        const val TRIGGER_BOOT = "boot"
        const val TRIGGER_MANUAL = "manual"

        fun enqueueOneShotCheck(
            context: Context,
            triggerSource: String = TRIGGER_MANUAL,
        ) {
            val input = Data.Builder()
                .putString(KEY_TRIGGER_SOURCE, triggerSource)
                .build()
            val request = OneTimeWorkRequestBuilder<AttendanceCheckWorker>()
                .setInputData(input)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
