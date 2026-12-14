package id.monev.widget.worker

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.widget.WidgetDependenciesBridge
import id.monev.widget.widget.WidgetThemeAssets
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * Silent background sync worker triggered by launcher widget updates and the hourly watchdog.
 * Keeps Monev attendance, Tracking Grup caches, and homescreen widgets fresh throughout the day
 * without posting daytime attendance reminders (those belong strictly to [AttendanceCheckWorker]).
 */
class WidgetSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        performQuietSync(context = applicationContext, forceRefresh = false)
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "monev_widget_silent_sync"

        /** Enqueues a connected one-shot sync, coalescing rapid widget update broadcasts. */
        fun enqueueOneShotSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<WidgetSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /**
         * Refreshes Monev status (respecting [forceRefresh] and repository cache freshness),
         * refreshes Tracking Grup caches if enabled, celebrates a newly detected check-in once,
         * and redraws all widgets.
         */
        @VisibleForTesting
        internal suspend fun performQuietSync(
            context: Context,
            forceRefresh: Boolean,
        ): Boolean {
            val appContext = context.applicationContext
            val repo = WidgetDependenciesBridge.getMonevRepositoryOrNull(appContext)
            if (repo != null) {
                val hasSession = try {
                    repo.hasValidSession()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    false
                }
                if (hasSession) {
                    val syncResult = try {
                        repo.refreshSnapshot(forceRefresh = forceRefresh)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        kotlin.Result.failure(t)
                    }
                    val snapshot = syncResult.getOrNull()
                    val notifier = MonevNotificationHelper(appContext)
                    if (snapshot != null && !snapshot.sessionExpired) {
                        if (!snapshot.isFromCache) {
                            notifier.markSessionExpiredNotified(false)
                            notifier.cancelSessionExpiredNotification()
                            if (snapshot.isTodayHoliday ||
                                (snapshot.hasCheckedInToday && snapshot.today?.status != DayStatus.NEEDS_REVISION)
                            ) {
                                runCatching { WidgetDependenciesBridge.getReminderScheduler(appContext).cancelTodayRetries() }
                                notifier.cancelAttendanceReminder()
                                val todayStr = snapshot.today?.date ?: LocalDate.now(
                                    WidgetThemeAssets.resolveParticipantZoneId(snapshot.profile.provinceCode),
                                ).toString()
                                if (!snapshot.isTodayHoliday &&
                                    snapshot.today?.status != DayStatus.HOLIDAY &&
                                    snapshot.hasCheckedInToday &&
                                    notifier.shouldCelebrateCheckIn(todayStr)
                                ) {
                                    notifier.showAttendanceSuccessNotification(todayStr, snapshot.currentStreak)
                                }
                            }
                        }
                    } else if (snapshot?.sessionExpired == true ||
                        syncResult.exceptionOrNull() is MonevException.SessionExpiredException
                    ) {
                        if (!notifier.isSessionExpiredNotified()) {
                            notifier.showSessionExpiredNotification()
                            notifier.markSessionExpiredNotified(true)
                        }
                    }
                }
            }

            val buddyRepo = WidgetDependenciesBridge.getBuddyRepositoryOrNull(appContext)
            if (buddyRepo != null) {
                val buddyEnabled = runCatching { buddyRepo.getState().isEnabled }.getOrDefault(false)
                if (buddyEnabled) {
                    try {
                        buddyRepo.refresh()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Best-effort background refresh; foreground actions still surface errors.
                    }
                }
            }

            return try {
                WidgetDependenciesBridge.getWidgetUpdater(appContext).updateAllWidgets()
                true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
            }
        }
    }
}
