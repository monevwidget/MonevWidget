package id.monev.widget.domain.scheduler

/** Schedules the 17:00 WIB daily check and 18:00-23:00 adaptive hourly retries. */
interface ReminderScheduler {
    fun scheduleDailyReminder()

    fun scheduleNextHourlyRetry(hour: Int)

    fun cancelTodayRetries()

    fun rescheduleAll()

    fun canScheduleExactAlarms(): Boolean
}

/** Schedules hourly evening group checks starting at 19:30 when group alerts are opted in. */
interface GroupReminderScheduler {
    fun syncSchedule()

    fun scheduleNextCheck()

    fun cancelAll()
}

/** Triggers immediate re-rendering of all placed MonevWidget instances. */
interface WidgetUpdater {
    suspend fun updateAllWidgets()
}
