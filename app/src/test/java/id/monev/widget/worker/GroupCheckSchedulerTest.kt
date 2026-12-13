package id.monev.widget.worker

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupCheckSchedulerTest {

    private val jakarta = ZoneId.of("Asia/Jakarta")
    private fun at(day: Int, hour: Int, minute: Int, second: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, second, 0, jakarta)

    @Test
    fun `nextCheckTriggerMillis walks 19_30 through 22_30 and rolls over to next day`() {
        assertEquals(at(10, 19, 30).toInstant().toEpochMilli(), GroupCheckScheduler.nextCheckTriggerMillis(at(10, 18, 0)))
        assertEquals(at(10, 20, 30).toInstant().toEpochMilli(), GroupCheckScheduler.nextCheckTriggerMillis(at(10, 19, 30)))
        assertEquals(at(10, 21, 30).toInstant().toEpochMilli(), GroupCheckScheduler.nextCheckTriggerMillis(at(10, 20, 45)))
        assertEquals(at(10, 22, 30).toInstant().toEpochMilli(), GroupCheckScheduler.nextCheckTriggerMillis(at(10, 21, 30)))
        assertEquals(at(11, 19, 30).toInstant().toEpochMilli(), GroupCheckScheduler.nextCheckTriggerMillis(at(10, 22, 30)))
    }

    @Test
    fun `activeSlotKey maps evening slots with 5-minute grace and rejects outside window`() {
        assertNull(GroupCheckScheduler.activeSlotKey(at(10, 19, 24)))
        assertEquals("2026-12-10|19:30", GroupCheckScheduler.activeSlotKey(at(10, 19, 29)))
        assertEquals("2026-12-10|19:30", GroupCheckScheduler.activeSlotKey(at(10, 19, 30)))
        assertEquals("2026-12-10|20:30", GroupCheckScheduler.activeSlotKey(at(10, 20, 31)))
        assertEquals("2026-12-10|22:30", GroupCheckScheduler.activeSlotKey(at(10, 23, 0)))
        assertNull(GroupCheckScheduler.activeSlotKey(at(10, 23, 25)))
    }
}
