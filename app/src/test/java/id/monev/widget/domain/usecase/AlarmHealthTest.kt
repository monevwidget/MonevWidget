package id.monev.widget.domain.usecase

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmHealthTest {

    private val zone = ZoneId.of("Asia/Jakarta")
    private fun ms(day: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `the first arming never reports a miss`() {
        val h = AlarmHealth.onArm(AlarmHeartbeat(), nowMillis = ms(9, 10), newTriggerMillis = ms(9, 17))
        assertEquals(ms(9, 17), h.armedForMillis)
        assertEquals(AlarmStatus.Ok, AlarmHealth.status(h))
    }

    @Test
    fun `re-arming for the same trigger changes nothing`() {
        val armed = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))
        val again = AlarmHealth.onArm(armed, ms(9, 12), ms(9, 17))
        assertEquals(armed, again)
    }

    @Test
    fun `an alarm that fired is not a miss when the next one is armed`() {
        var h = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))
        h = AlarmHealth.onFire(h, ms(9, 17, 1))
        h = AlarmHealth.onArm(h, ms(9, 17, 1), ms(10, 17))

        assertEquals(AlarmStatus.Ok, AlarmHealth.status(h))
        assertEquals(0L, h.lastMissedForMillis)
    }

    @Test
    fun `an alarm that never fired is remembered as missed before it is replaced`() {
        var h = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))

        // The user opens the app at 18:00: the evening alarm never fired, then tomorrow's gets armed.
        h = AlarmHealth.onArm(h, ms(9, 18), ms(10, 17))

        assertEquals(AlarmStatus.Missed(ms(9, 17)), AlarmHealth.status(h))
        assertEquals(ms(10, 17), h.armedForMillis)
    }

    @Test
    fun `a short delay is tolerated and only a real silence counts`() {
        val armed = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))

        // 10 minutes after the trigger is still inside the grace period.
        assertEquals(AlarmStatus.Ok, AlarmHealth.status(AlarmHealth.onArm(armed, ms(9, 17, 10), ms(10, 17))))
        // 25 minutes is not.
        assertEquals(
            AlarmStatus.Missed(ms(9, 17)),
            AlarmHealth.status(AlarmHealth.onArm(armed, ms(9, 17, 25), ms(10, 17))),
        )
    }

    @Test
    fun `a miss stays visible until the alarm fires again`() {
        var h = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))
        h = AlarmHealth.onArm(h, ms(9, 18), ms(10, 17))
        assertTrue(AlarmHealth.status(h) is AlarmStatus.Missed)

        // Re-arming again the same evening does not clear it, and does not duplicate it.
        h = AlarmHealth.onArm(h, ms(9, 19), ms(10, 17))
        assertTrue(AlarmHealth.status(h) is AlarmStatus.Missed)

        h = AlarmHealth.onFire(h, ms(10, 17, 2))
        assertEquals(AlarmStatus.Ok, AlarmHealth.status(h))
    }

    @Test
    fun `the fallback check does not count as the alarm firing`() {
        var h = AlarmHealth.onArm(AlarmHeartbeat(), ms(9, 10), ms(9, 17))
        // The hourly watchdog ran the check at 18:05 because the alarm was dead.
        h = AlarmHealth.onCheckRan(h, ms(9, 18, 5))
        h = AlarmHealth.onArm(h, ms(9, 18, 6), ms(10, 17))

        assertEquals("the check heartbeat must not hide the dead alarm", AlarmStatus.Missed(ms(9, 17)), AlarmHealth.status(h))
        assertEquals(ms(9, 18, 5), h.lastCheckRanMillis)
    }

    @Test
    fun `the watchdog only steps in during the evening window and only when checks are stale`() {
        fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 9, h, m, 0, 0, zone)
        val fresh = at(17, 40).toInstant().toEpochMilli()
        val stale = at(16, 0).toInstant().toEpochMilli()

        assertFalse("before the window", WatchdogPolicy.shouldRunFallbackCheck(at(17, 0), stale, hasSession = true))
        assertTrue("alarms are dead and the evening has begun", WatchdogPolicy.shouldRunFallbackCheck(at(18, 5), stale, true))
        assertFalse("the hourly alarm kept checks fresh", WatchdogPolicy.shouldRunFallbackCheck(at(18, 5), fresh, true))
        assertFalse("after the window", WatchdogPolicy.shouldRunFallbackCheck(at(23, 30), stale, true))
        assertFalse("no session, nothing to check", WatchdogPolicy.shouldRunFallbackCheck(at(18, 5), stale, hasSession = false))
        assertTrue("never ran at all", WatchdogPolicy.shouldRunFallbackCheck(at(19, 0), 0L, true))
    }
}
