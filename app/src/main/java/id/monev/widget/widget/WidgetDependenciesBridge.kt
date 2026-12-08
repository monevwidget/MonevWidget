package id.monev.widget.widget

import android.content.Context
import androidx.annotation.VisibleForTesting
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import id.monev.widget.worker.DailyReminderSchedulerImpl

/**
 * Process-level dependency bridge configured by [id.monev.widget.MonevApplication]
 * so homescreen widgets, WorkManager workers, and BroadcastReceivers remain
 * decoupled from concrete `data/` implementations.
 */
object WidgetDependenciesBridge {
    @Volatile
    private var monevRepositoryProvider: ((Context) -> MonevRepository)? = null

    @Volatile
    private var themePreferenceRepositoryProvider: ((Context) -> ThemePreferenceRepository)? = null

    @Volatile
    private var reminderSchedulerProvider: ((Context) -> ReminderScheduler)? = null

    @Volatile
    private var widgetUpdaterProvider: ((Context) -> WidgetUpdater)? = null

    fun configure(
        monevRepository: MonevRepository,
        themePreferenceRepository: ThemePreferenceRepository,
        reminderScheduler: ReminderScheduler,
        widgetUpdater: WidgetUpdater,
    ) {
        monevRepositoryProvider = { monevRepository }
        themePreferenceRepositoryProvider = { themePreferenceRepository }
        reminderSchedulerProvider = { reminderScheduler }
        widgetUpdaterProvider = { widgetUpdater }
    }

    fun configureProviders(
        monevRepository: (Context) -> MonevRepository,
        themePreferenceRepository: (Context) -> ThemePreferenceRepository,
        reminderScheduler: (Context) -> ReminderScheduler = { ctx ->
            DailyReminderSchedulerImpl(ctx.applicationContext)
        },
        widgetUpdater: (Context) -> WidgetUpdater = { ctx ->
            GlanceWidgetUpdater(ctx.applicationContext)
        },
    ) {
        monevRepositoryProvider = monevRepository
        themePreferenceRepositoryProvider = themePreferenceRepository
        reminderSchedulerProvider = reminderScheduler
        widgetUpdaterProvider = widgetUpdater
    }

    fun getMonevRepositoryOrNull(context: Context): MonevRepository? =
        monevRepositoryProvider?.invoke(context.applicationContext)

    fun getThemePreferenceRepositoryOrNull(context: Context): ThemePreferenceRepository? =
        themePreferenceRepositoryProvider?.invoke(context.applicationContext)

    fun getReminderScheduler(context: Context): ReminderScheduler {
        val appContext = context.applicationContext
        return reminderSchedulerProvider?.invoke(appContext)
            ?: DailyReminderSchedulerImpl(appContext)
    }

    fun getWidgetUpdater(context: Context): WidgetUpdater {
        val appContext = context.applicationContext
        return widgetUpdaterProvider?.invoke(appContext)
            ?: GlanceWidgetUpdater(appContext)
    }

    fun isConfigured(): Boolean =
        monevRepositoryProvider != null &&
            themePreferenceRepositoryProvider != null &&
            reminderSchedulerProvider != null &&
            widgetUpdaterProvider != null

    @VisibleForTesting
    fun reset() {
        monevRepositoryProvider = null
        themePreferenceRepositoryProvider = null
        reminderSchedulerProvider = null
        widgetUpdaterProvider = null
    }
}
