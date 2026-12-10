package id.monev.widget.ui.setup

import id.monev.widget.domain.usecase.AlarmStatus
import id.monev.widget.domain.usecase.PlatformSnapshot
import id.monev.widget.domain.usecase.ReadinessEvaluator
import id.monev.widget.domain.usecase.ReadinessReport

/** Real checklists from the real evaluator (a Tecno phone, so all four steps apply), at three stages of setup. */
internal object SetupFixtures {
    /** 9 Dec 2026, 17:00 in Asia/Jakarta. */
    const val MISSED_AT_MILLIS = 1_796_810_400_000L
    const val MISSED_AT_TEXT = "9 Des 17:00"

    private fun report(
        notifications: Boolean,
        alarms: Boolean,
        battery: Boolean,
        autostartConfirmed: Boolean,
    ): ReadinessReport = ReadinessEvaluator.evaluate(
        platform = PlatformSnapshot(
            notificationsEnabled = notifications,
            exactAlarmsAllowed = alarms,
            ignoringBatteryOptimizations = battery,
            manufacturer = "TECNO",
        ),
        autostartAcknowledged = autostartConfirmed,
        alarmStatus = AlarmStatus.Ok,
    )

    val zeroOfFour = report(notifications = false, alarms = false, battery = false, autostartConfirmed = false)
    val twoOfFour = report(notifications = true, alarms = true, battery = false, autostartConfirmed = false)
    val fourOfFour = report(notifications = true, alarms = true, battery = true, autostartConfirmed = true)

    /** The untouched checklist, after the 17:00 alarm never fired (the card must also hold up at a large font). */
    val zeroOfFourWithMissedAlarm = zeroOfFour.copy(alarmMissedForMillis = MISSED_AT_MILLIS)

    /** The same two-of-four checklist, after the 17:00 alarm never fired. */
    val twoOfFourWithMissedAlarm = twoOfFour.copy(alarmMissedForMillis = MISSED_AT_MILLIS)
}
