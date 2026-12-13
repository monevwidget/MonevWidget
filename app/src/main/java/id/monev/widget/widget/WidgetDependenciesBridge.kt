package id.monev.widget.widget

import android.content.Context
import androidx.annotation.VisibleForTesting
import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.GroupReminderScheduler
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
    private var buddyRepositoryProvider: ((Context) -> BuddyRepository)? = null

    @Volatile
    private var buddyStoreProvider: ((Context) -> BuddyLocalStore)? = null

    @Volatile
    private var reminderSchedulerProvider: ((Context) -> ReminderScheduler)? = null

    @Volatile
    private var groupReminderSchedulerProvider: ((Context) -> GroupReminderScheduler)? = null

    @Volatile
    private var widgetUpdaterProvider: ((Context) -> WidgetUpdater)? = null

    fun configure(
        monevRepository: MonevRepository,
        themePreferenceRepository: ThemePreferenceRepository,
        reminderScheduler: ReminderScheduler,
        widgetUpdater: WidgetUpdater,
        buddyRepository: BuddyRepository? = null,
        buddyStore: BuddyLocalStore? = null,
        groupReminderScheduler: GroupReminderScheduler? = null,
    ) {
        monevRepositoryProvider = { monevRepository }
        themePreferenceRepositoryProvider = { themePreferenceRepository }
        reminderSchedulerProvider = { reminderScheduler }
        widgetUpdaterProvider = { widgetUpdater }
        buddyRepositoryProvider = buddyRepository?.let { repo -> { repo } }
        buddyStoreProvider = buddyStore?.let { store -> { store } }
        groupReminderSchedulerProvider = groupReminderScheduler?.let { sched -> { sched } }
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
        buddyRepository: ((Context) -> BuddyRepository)? = null,
        buddyStore: ((Context) -> BuddyLocalStore)? = null,
        groupReminderScheduler: ((Context) -> GroupReminderScheduler)? = null,
    ) {
        monevRepositoryProvider = monevRepository
        themePreferenceRepositoryProvider = themePreferenceRepository
        reminderSchedulerProvider = reminderScheduler
        widgetUpdaterProvider = widgetUpdater
        buddyRepositoryProvider = buddyRepository
        buddyStoreProvider = buddyStore
        groupReminderSchedulerProvider = groupReminderScheduler
    }

    fun getMonevRepositoryOrNull(context: Context): MonevRepository? =
        monevRepositoryProvider?.invoke(context.applicationContext)

    fun getThemePreferenceRepositoryOrNull(context: Context): ThemePreferenceRepository? =
        themePreferenceRepositoryProvider?.invoke(context.applicationContext)

    fun getBuddyRepositoryOrNull(context: Context): BuddyRepository? =
        buddyRepositoryProvider?.invoke(context.applicationContext)

    fun getBuddyStoreOrNull(context: Context): BuddyLocalStore? =
        buddyStoreProvider?.invoke(context.applicationContext)

    fun getReminderScheduler(context: Context): ReminderScheduler {
        val appContext = context.applicationContext
        return reminderSchedulerProvider?.invoke(appContext)
            ?: DailyReminderSchedulerImpl(appContext)
    }

    fun getGroupReminderScheduler(context: Context): GroupReminderScheduler =
        groupReminderSchedulerProvider?.invoke(context.applicationContext)
            ?: NoOpGroupReminderScheduler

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
        buddyRepositoryProvider = null
        buddyStoreProvider = null
        reminderSchedulerProvider = null
        groupReminderSchedulerProvider = null
        widgetUpdaterProvider = null
    }

    private object NoOpGroupReminderScheduler : GroupReminderScheduler {
        override fun syncSchedule() = Unit
        override fun scheduleNextCheck() = Unit
        override fun cancelAll() = Unit
    }
}
