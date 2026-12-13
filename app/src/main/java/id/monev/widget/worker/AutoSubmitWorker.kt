package id.monev.widget.worker

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.monev.widget.MonevApplication
import id.monev.widget.R
import id.monev.widget.domain.repository.AutoSubmitPreflight
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.FailureKind
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the 23:30 last-call check or the 23:50 / manual submission.
 *
 * This worker NEVER returns `Result.retry()`: WorkManager's backoff could fire a second POST, or one after
 * midnight. Retrying is the runner's job and it does it at most once, after reading the record back.
 */
class AutoSubmitWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonevApplication ?: return Result.failure()
        val mode = inputData.getString(KEY_MODE) ?: return Result.failure()
        val notifier = app.autoSubmitNotifier

        try {
            when (mode) {
                MODE_LAST_CALL -> {
                    if (!app.autoSubmitStore.getSettings().enabled) return Result.success()
                    when (val preflight = app.autoSubmitRunner.preflight()) {
                        is AutoSubmitPreflight.NeedsAttention -> notifier.showLastCall(preflight)
                        is AutoSubmitPreflight.Nothing -> notifier.cancelLastCall()
                        // Cannot tell: better one extra reminder than a silent missed day.
                        is AutoSubmitPreflight.Unavailable ->
                            notifier.showLastCall(AutoSubmitPreflight.NeedsAttention(false, null, null))
                    }
                }
                MODE_SUBMIT_SCHEDULED, MODE_SUBMIT_MANUAL -> {
                    val trigger = if (mode == MODE_SUBMIT_MANUAL) AutoSubmitTrigger.MANUAL else AutoSubmitTrigger.SCHEDULED
                    val report = app.autoSubmitRunner.run(trigger)
                    notifier.cancelLastCall()
                    notifier.showResult(report)
                    if (report is AutoSubmitReport.Submitted) {
                        runCatching { app.monevRepository.refreshSnapshot(forceRefresh = true) }
                        runCatching { app.widgetUpdater.updateAllWidgets() }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Whatever went wrong, the user must hear about it while there is still time to fill the form.
            if (mode != MODE_LAST_CALL) {
                notifier.showResult(
                    AutoSubmitReport.Failed(
                        kind = FailureKind.UNKNOWN_OUTCOME,
                        message = "Terjadi kesalahan tak terduga (${e.message}). Cek portal sekarang.",
                        secondsLeft = 0L,
                    ),
                )
            }
        }
        return Result.success()
    }

    /** Needed on Android 11 and older, where expedited work runs as a short foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        AutoSubmitNotifierImpl(applicationContext).ensureChannel()
        val notification: Notification = NotificationCompat.Builder(applicationContext, AutoSubmitNotifierImpl.CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle("Auto-input absen")
            .setContentText("Memeriksa dan mengirim laporan harian...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID_RUNNING, notification)
    }

    companion object {
        const val KEY_MODE = "mode"
        const val MODE_LAST_CALL = "last_call"
        const val MODE_SUBMIT_SCHEDULED = "submit_scheduled"
        const val MODE_SUBMIT_MANUAL = "submit_manual"
        private const val NOTIFICATION_ID_RUNNING = 1005
        private const val UNIQUE_SUBMIT = "monev_auto_submit_run"
        private const val UNIQUE_LAST_CALL = "monev_auto_submit_last_call"

        /**
         * Submissions are expedited (so Doze and standby do not delay the 23:50 run), with the fallback to a
         * normal request when the expedited quota is used up. `KEEP` makes a second alarm or a double tap
         * join the run that is already queued or running instead of starting another one.
         */
        fun enqueue(context: Context, mode: String) {
            val builder = OneTimeWorkRequestBuilder<AutoSubmitWorker>()
                .setInputData(Data.Builder().putString(KEY_MODE, mode).build())
            val isSubmit = mode != MODE_LAST_CALL
            if (isSubmit) {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                if (isSubmit) UNIQUE_SUBMIT else UNIQUE_LAST_CALL,
                ExistingWorkPolicy.KEEP,
                builder.build(),
            )
        }
    }
}
