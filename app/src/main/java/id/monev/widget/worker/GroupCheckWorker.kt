package id.monev.widget.worker

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.usecase.BuddyStatusLogic
import id.monev.widget.domain.usecase.MonevStatsCalculator
import id.monev.widget.widget.WidgetDependenciesBridge
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.coroutines.cancellation.CancellationException

/**
 * Hourly evening worker (`19:30`, `20:30`, `21:30`, `22:30` local time) that refreshes Tracking Grup state
 * for opted-in groups and posts one bundled notification when members are confirmed [FriendStatus.NOT_FILLED].
 */
class GroupCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = execute(
        context = applicationContext,
        runAttemptCount = runAttemptCount,
    )

    companion object {
        const val UNIQUE_WORK_NAME = "monev_group_check_work"
        private const val MAX_RETRY_ATTEMPTS = 2

        fun enqueueOneShotCheck(context: Context) {
            val request = OneTimeWorkRequestBuilder<GroupCheckWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        @VisibleForTesting
        internal suspend fun execute(
            context: Context,
            runAttemptCount: Int = 0,
            nowOverride: ZonedDateTime? = null,
            onNotify: ((String, String) -> Unit)? = null,
        ): Result {
            val appContext = context.applicationContext
            val buddyRepo = WidgetDependenciesBridge.getBuddyRepositoryOrNull(appContext) ?: return Result.success()
            val buddyStore = WidgetDependenciesBridge.getBuddyStoreOrNull(appContext) ?: return Result.success()
            val scheduler = WidgetDependenciesBridge.getGroupReminderScheduler(appContext)

            val hasCredentials = runCatching { buddyStore.getCredentials() != null }.getOrDefault(false)
            val optedInIds = runCatching { buddyStore.getNotifyGroupIds() }.getOrDefault(emptySet())
            if (!hasCredentials || optedInIds.isEmpty()) {
                scheduler.cancelAll()
                return Result.success()
            }

            // Re-arm the next slot right away because exact idle-allowed alarms are one-shot.
            scheduler.scheduleNextCheck()

            val monevRepo = WidgetDependenciesBridge.getMonevRepositoryOrNull(appContext)
            val cachedSnapshot = runCatching { monevRepo?.getCachedSnapshot() }.getOrNull()
            val zone: ZoneId = nowOverride?.zone
                ?: cachedSnapshot?.profile?.provinceCode?.let { MonevStatsCalculator.resolveZoneId(it) }
                ?: ZoneId.systemDefault()
            val now = nowOverride ?: ZonedDateTime.now(zone)

            val slotKey = GroupCheckScheduler.activeSlotKey(now) ?: return Result.success()
            if (buddyStore.getLastGroupAlertSlot() == slotKey) {
                return Result.success()
            }

            if (!isWorkDay(cachedSnapshot, now)) {
                buddyStore.saveLastGroupAlertSlot(slotKey)
                return Result.success()
            }

            val refreshResult = try {
                buddyRepo.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            }

            val refreshedState = refreshResult.getOrElse { error ->
                if (error is BuddyApiException && error.statusCode in 400..499) {
                    return Result.success()
                }
                return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            }

            buddyStore.saveLastGroupAlertSlot(slotKey)

            val alerts = BuddyStatusLogic.collectNotFilledAlerts(
                groups = refreshedState.groups,
                notifyGroupIds = refreshedState.notifyGroupIds,
                selfHandle = refreshedState.profile?.handle,
                today = now.toLocalDate(),
                isWorkDay = true,
            )
            val summary = BuddyStatusLogic.formatGroupAlertSummary(alerts)
            if (summary != null) {
                if (onNotify != null) {
                    onNotify(summary.first, summary.second)
                } else {
                    MonevNotificationHelper(appContext).showGroupMissingReminder(summary.first, summary.second)
                }
            }
            return Result.success()
        }

        private fun isWorkDay(snapshot: DashboardSnapshot?, now: ZonedDateTime): Boolean {
            if (snapshot == null) return true
            val lifecycle = snapshot.profile.participantStatus
            if (lifecycle.equals("INACTIVE", ignoreCase = true) || lifecycle.equals("UPCOMING", ignoreCase = true)) {
                return false
            }
            val todayIso = now.toLocalDate().toString()
            if (snapshot.today?.date == todayIso &&
                (snapshot.isTodayHoliday || snapshot.today.status == DayStatus.HOLIDAY)
            ) {
                return false
            }
            val dayName = now.dayOfWeek.name
            if (snapshot.profile.offDays.any { it.equals(dayName, ignoreCase = true) }) {
                return false
            }
            return true
        }
    }
}
