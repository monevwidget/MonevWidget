package id.monev.widget.ui.setup

import id.monev.widget.domain.repository.AlarmHeartbeatStore
import id.monev.widget.domain.repository.PlatformProbe
import id.monev.widget.domain.repository.ReadinessStore
import id.monev.widget.domain.usecase.AlarmHeartbeat
import id.monev.widget.domain.usecase.PlatformSnapshot
import id.monev.widget.domain.usecase.ReadinessId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeProbe(var snapshotValue: PlatformSnapshot) : PlatformProbe {
    override fun snapshot(): PlatformSnapshot = snapshotValue
}

private class FakeReadinessStore : ReadinessStore {
    var seen = false
    var autostart = false
    override fun isSetupSeen() = seen
    override fun markSetupSeen() { seen = true }
    override fun isAutostartAcknowledged() = autostart
    override fun acknowledgeAutostart() { autostart = true }
}

private class FakeHeartbeat(var value: AlarmHeartbeat = AlarmHeartbeat()) : AlarmHeartbeatStore {
    override fun read() = value
    override fun update(transform: (AlarmHeartbeat) -> AlarmHeartbeat): AlarmHeartbeat {
        value = transform(value)
        return value
    }
}

class ReadinessViewModelTest {

    private val blocked = PlatformSnapshot(
        notificationsEnabled = false,
        exactAlarmsAllowed = false,
        ignoringBatteryOptimizations = false,
        manufacturer = "TECNO",
    )

    @Test
    fun `starts from what the phone allows and re-reads it on refresh`() {
        val probe = FakeProbe(blocked)
        val vm = ReadinessViewModel(probe, FakeReadinessStore(), FakeHeartbeat())

        assertEquals(0, vm.report.value.doneCount)
        assertEquals(4, vm.report.value.totalCount)

        // The user returns from the system settings with notifications and alarms granted.
        probe.snapshotValue = blocked.copy(notificationsEnabled = true, exactAlarmsAllowed = true)
        assertEquals("nothing changes until the screen asks again", 0, vm.report.value.doneCount)
        vm.refresh()
        assertEquals(2, vm.report.value.doneCount)
    }

    @Test
    fun `the OEM step is done only after the user confirms it`() {
        val store = FakeReadinessStore()
        val vm = ReadinessViewModel(
            FakeProbe(blocked.copy(notificationsEnabled = true, exactAlarmsAllowed = true, ignoringBatteryOptimizations = true)),
            store,
            FakeHeartbeat(),
        )
        assertFalse(vm.report.value.isComplete)
        assertFalse(vm.report.value.items.single { it.id == ReadinessId.AUTOSTART }.done)

        vm.acknowledgeAutostart()

        assertTrue(store.autostart)
        assertTrue(vm.report.value.isComplete)
    }

    @Test
    fun `setup is remembered as seen so it is shown only once`() {
        val store = FakeReadinessStore()
        val vm = ReadinessViewModel(FakeProbe(blocked), store, FakeHeartbeat())

        assertFalse(vm.isSetupSeen())
        vm.markSetupSeen()
        assertTrue(vm.isSetupSeen())
    }

    @Test
    fun `a dead alarm shows up even when every permission is granted`() {
        val allGranted = PlatformSnapshot(true, true, true, "Google")
        val heartbeat = FakeHeartbeat()
        val vm = ReadinessViewModel(FakeProbe(allGranted), FakeReadinessStore(), heartbeat)
        assertNull(vm.report.value.alarmMissedForMillis)

        heartbeat.value = AlarmHeartbeat(armedForMillis = 2_000L, lastFiredMillis = 100L, lastMissedForMillis = 1_000L)
        vm.refresh()

        assertTrue(vm.report.value.isComplete)
        assertNotNull(vm.report.value.alarmMissedForMillis)
        assertEquals(1_000L, vm.report.value.alarmMissedForMillis)

        heartbeat.value = heartbeat.value.copy(lastFiredMillis = 3_000L)
        vm.refresh()
        assertNull("firing again clears the warning", vm.report.value.alarmMissedForMillis)
    }
}
