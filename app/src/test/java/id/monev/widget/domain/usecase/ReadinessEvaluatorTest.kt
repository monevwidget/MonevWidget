package id.monev.widget.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessEvaluatorTest {

    private fun platform(
        notifications: Boolean = true,
        exact: Boolean = true,
        battery: Boolean = true,
        manufacturer: String = "Google",
    ) = PlatformSnapshot(notifications, exact, battery, manufacturer)

    @Test
    fun `a plain Android phone has three steps and none are manual`() {
        val report = ReadinessEvaluator.evaluate(platform(), autostartAcknowledged = false, alarmStatus = AlarmStatus.Ok)

        assertEquals(
            listOf(ReadinessId.NOTIFICATIONS, ReadinessId.EXACT_ALARMS, ReadinessId.BATTERY),
            report.items.map { it.id },
        )
        assertTrue(report.items.all { it.verifiable })
        assertTrue(report.isComplete)
        assertEquals("3/3", "${report.doneCount}/${report.totalCount}")
    }

    @Test
    fun `each missing permission is a pending step with its own reason`() {
        val report = ReadinessEvaluator.evaluate(
            platform(notifications = false, exact = false, battery = false),
            autostartAcknowledged = false,
            alarmStatus = AlarmStatus.Ok,
        )

        assertEquals(0, report.doneCount)
        assertFalse(report.isComplete)
        assertTrue(report.items.all { it.why.isNotBlank() })
    }

    @Test
    fun `aggressive brands get a fourth step that Android cannot verify`() {
        for (brand in listOf("TECNO", "Xiaomi", "OPPO", "vivo", "HUAWEI", "samsung", "Infinix", "realme", "Redmi")) {
            val report = ReadinessEvaluator.evaluate(platform(manufacturer = brand), false, AlarmStatus.Ok)
            val autostart = report.items.single { it.id == ReadinessId.AUTOSTART }
            assertFalse("$brand cannot be verified", autostart.verifiable)
            assertFalse("$brand is not done until the user confirms", autostart.done)
            assertFalse(report.isComplete)
        }
    }

    @Test
    fun `confirming the autostart step completes the list`() {
        val report = ReadinessEvaluator.evaluate(platform(manufacturer = "TECNO"), true, AlarmStatus.Ok)
        assertTrue(report.isComplete)
        assertEquals(4, report.totalCount)
    }

    @Test
    fun `phones without known restrictions get no extra step`() {
        for (brand in listOf("Google", "Motorola", "Nothing", "")) {
            val report = ReadinessEvaluator.evaluate(platform(manufacturer = brand), false, AlarmStatus.Ok)
            assertTrue("$brand has no autostart step", report.items.none { it.id == ReadinessId.AUTOSTART })
        }
    }

    @Test
    fun `each brand gets its own hint and unknown brands a generic one`() {
        assertTrue(ReadinessEvaluator.oemHint("TECNO").contains("HiOS"))
        assertTrue(ReadinessEvaluator.oemHint("Xiaomi").contains("Autostart"))
        assertTrue(ReadinessEvaluator.oemHint("samsung").contains("Sleeping apps"))
        assertTrue(ReadinessEvaluator.oemHint("Unknown").contains("latar belakang"))
    }

    @Test
    fun `a missed alarm is reported even when every permission is granted`() {
        val ok = ReadinessEvaluator.evaluate(platform(), false, AlarmStatus.Ok)
        assertNull(ok.alarmMissedForMillis)

        val missed = ReadinessEvaluator.evaluate(platform(), false, AlarmStatus.Missed(123L))
        assertTrue("permissions are fine but the alarm did not run", missed.isComplete)
        assertEquals(123L, missed.alarmMissedForMillis)
    }
}
