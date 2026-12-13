package id.monev.widget.ui.autosubmit

import id.monev.widget.data.repository.InMemoryAutoSubmitStore
import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.repository.AutoSubmitPreflight
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.AutoSubmitScheduler
import id.monev.widget.domain.repository.AutoSubmitUseCase
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import id.monev.widget.domain.usecase.SkipReason
import id.monev.widget.ui.FakeMonevRepository
import id.monev.widget.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class FakeScheduler(var exact: Boolean = true) : AutoSubmitScheduler {
    var scheduled = 0
    var cancelled = 0
    override fun canScheduleExactAlarms(): Boolean = exact
    override fun scheduleAll() { scheduled++ }
    override fun cancelAll() { cancelled++ }
}

private class FakeRunner(var report: AutoSubmitReport = AutoSubmitReport.Skipped(SkipReason.NO_DRAFT)) : AutoSubmitUseCase {
    val triggers = mutableListOf<AutoSubmitTrigger>()
    override suspend fun run(trigger: AutoSubmitTrigger): AutoSubmitReport {
        triggers.add(trigger)
        return report
    }
    override suspend fun preflight(): AutoSubmitPreflight = AutoSubmitPreflight.Nothing(SkipReason.NOT_ENABLED)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AutoSubmitViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    private val long = "x".repeat(100)

    private fun viewModel(
        store: InMemoryAutoSubmitStore = InMemoryAutoSubmitStore(AutoSubmitSettings()),
        scheduler: FakeScheduler = FakeScheduler(),
        runner: FakeRunner = FakeRunner(),
    ) = AutoSubmitViewModel(store, runner, scheduler, FakeMonevRepository(), clockMillis = { 1_000L })

    @Test
    fun `starts off with nothing armed`() = runTest(dispatcher) {
        val scheduler = FakeScheduler()
        val vm = viewModel(scheduler = scheduler)
        runCurrent()

        assertFalse(vm.uiState.value.settings.enabled)
        assertEquals(0, scheduler.scheduled)
        assertTrue(vm.uiState.value.today.isNotBlank())
    }

    @Test
    fun `enabling needs the exact alarm permission and an explicit acceptance`() = runTest(dispatcher) {
        val scheduler = FakeScheduler(exact = false)
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings())
        val vm = viewModel(store, scheduler)
        runCurrent()

        vm.requestEnable()
        assertFalse(vm.uiState.value.showDisclaimer)
        assertNotNull(vm.uiState.value.message)
        assertFalse(vm.uiState.value.canScheduleExactAlarms)
        assertFalse(store.getSettings().enabled)

        scheduler.exact = true
        vm.requestEnable()
        assertTrue(vm.uiState.value.showDisclaimer)
        assertFalse("nothing is switched on before the user accepts", store.getSettings().enabled)
        assertEquals(0, scheduler.scheduled)

        vm.dismissDisclaimer()
        assertFalse(store.getSettings().enabled)

        vm.requestEnable()
        vm.confirmEnable()
        assertTrue(store.getSettings().enabled)
        assertEquals(1_000L, store.getSettings().consentAtEpochMillis)
        assertEquals(1, scheduler.scheduled)
        assertFalse(vm.uiState.value.showDisclaimer)
    }

    @Test
    fun `disabling cancels the alarms`() = runTest(dispatcher) {
        val scheduler = FakeScheduler()
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true, consentAtEpochMillis = 1L))
        val vm = viewModel(store, scheduler)
        runCurrent()

        vm.disable()

        assertFalse(store.getSettings().enabled)
        assertEquals(1, scheduler.cancelled)
    }

    @Test
    fun `saves the draft for today only and warns when a field is too short`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings())
        val vm = viewModel(store)
        runCurrent()
        val today = vm.uiState.value.today

        vm.onFieldChange(DraftField.ACTIVITY, long)
        vm.onFieldChange(DraftField.LESSON, long)
        vm.onFieldChange(DraftField.OBSTACLES, "pendek")
        assertFalse(vm.uiState.value.draftIsValid)
        vm.saveDraft()

        val saved = store.getDraft()
        assertEquals(today, saved?.date)
        assertEquals("pendek", saved?.obstacles)
        assertTrue(vm.uiState.value.message.orEmpty().contains("100"))

        vm.onFieldChange(DraftField.OBSTACLES, long)
        assertTrue(vm.uiState.value.draftIsValid)

        vm.onFieldChange(DraftField.ACTIVITY, "")
        vm.onFieldChange(DraftField.LESSON, "")
        vm.onFieldChange(DraftField.OBSTACLES, "")
        vm.saveDraft()
        assertNull(store.getDraft())
    }

    @Test
    fun `an old draft from another day is not loaded into the editor`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(
            AutoSubmitSettings(),
            id.monev.widget.domain.model.AutoInputDraft("2001-01-01", long, long, long),
        )
        val vm = viewModel(store)
        runCurrent()

        assertEquals("", vm.uiState.value.activityLog)
        assertFalse(vm.uiState.value.draftSaved)
    }

    @Test
    fun `skip today stores the date and can be undone`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true))
        val vm = viewModel(store)
        runCurrent()
        val today = vm.uiState.value.today

        vm.setSkipToday(true)
        assertEquals(today, store.getSettings().skipDate)
        vm.setSkipToday(false)
        assertNull(store.getSettings().skipDate)
    }

    @Test
    fun `the trial run uses the dry run trigger, saves the draft first and sends nothing`() = runTest(dispatcher) {
        val runner = FakeRunner(AutoSubmitReport.DryRun("{}", listOf("ok")))
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings())
        val vm = viewModel(store = store, runner = runner)
        runCurrent()
        vm.onFieldChange(DraftField.ACTIVITY, long)

        vm.runDryRun()
        runCurrent()

        assertEquals(listOf(AutoSubmitTrigger.DRY_RUN), runner.triggers)
        assertNotNull(store.getDraft())
        assertTrue(vm.uiState.value.dryRun is AutoSubmitReport.DryRun)
        assertFalse(vm.uiState.value.isRunningDryRun)
        assertFalse(store.getSettings().enabled)
    }

    @Test
    fun `a real send needs the feature on, a valid draft and a saved draft`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = false))
        val runner = FakeRunner()
        val vm = viewModel(store = store, runner = runner)
        runCurrent()

        vm.requestSend()
        assertFalse(vm.uiState.value.showSendConfirm)
        assertNotNull(vm.uiState.value.message)

        store.updateSettings { it.copy(enabled = true) }
        vm.refreshPlatform()
        vm.onFieldChange(DraftField.ACTIVITY, "pendek")
        vm.requestSend()
        assertFalse(vm.uiState.value.showSendConfirm)

        vm.onFieldChange(DraftField.ACTIVITY, long)
        vm.onFieldChange(DraftField.LESSON, long)
        vm.onFieldChange(DraftField.OBSTACLES, long)
        vm.requestSend()
        assertFalse("unsaved edits must not be sent", vm.uiState.value.showSendConfirm)

        vm.saveDraft()
        assertTrue(vm.uiState.value.canSendNow)
        vm.requestSend()
        assertTrue(vm.uiState.value.showSendConfirm)
        assertTrue("nothing is sent before the confirmation", runner.triggers.isEmpty())
    }

    @Test
    fun `cancelling the confirmation sends nothing`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true))
        val runner = FakeRunner()
        val vm = viewModel(store = store, runner = runner)
        runCurrent()
        vm.onFieldChange(DraftField.ACTIVITY, long)
        vm.onFieldChange(DraftField.LESSON, long)
        vm.onFieldChange(DraftField.OBSTACLES, long)
        vm.saveDraft()
        vm.requestSend()

        vm.dismissSendConfirm()
        runCurrent()

        assertFalse(vm.uiState.value.showSendConfirm)
        assertTrue(runner.triggers.isEmpty())
    }

    @Test
    fun `confirming sends once through the MANUAL path, refreshes the dashboard and shows the result`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true))
        val runner = FakeRunner(AutoSubmitReport.Submitted("2026-12-09", verified = false))
        val monev = FakeMonevRepository()
        val vm = AutoSubmitViewModel(store, runner, FakeScheduler(), monev, clockMillis = { 1_000L })
        runCurrent()
        vm.onFieldChange(DraftField.ACTIVITY, long)
        vm.onFieldChange(DraftField.LESSON, long)
        vm.onFieldChange(DraftField.OBSTACLES, long)
        vm.saveDraft()
        vm.requestSend()

        vm.confirmSend()
        vm.confirmSend() // a double tap must not start a second run
        runCurrent()

        assertEquals(listOf(AutoSubmitTrigger.MANUAL), runner.triggers)
        assertEquals(true, monev.lastForceRefreshArg)
        assertEquals(AutoSubmitReport.Submitted("2026-12-09", verified = false), vm.uiState.value.sendResult)
        assertFalse(vm.uiState.value.isSending)
        assertFalse(vm.uiState.value.showSendConfirm)
    }

    @Test
    fun `a failed send is shown with its details and does not refresh`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true))
        val failed = AutoSubmitReport.Failed(
            id.monev.widget.domain.repository.FailureKind.REJECTED,
            "HTTP 422: [VALIDATION] too short (request-id abc)",
            secondsLeft = 600L,
        )
        val monev = FakeMonevRepository()
        val vm = AutoSubmitViewModel(store, FakeRunner(failed), FakeScheduler(), monev, clockMillis = { 1_000L })
        runCurrent()
        vm.onFieldChange(DraftField.ACTIVITY, long)
        vm.onFieldChange(DraftField.LESSON, long)
        vm.onFieldChange(DraftField.OBSTACLES, long)
        vm.saveDraft()
        vm.requestSend()

        vm.confirmSend()
        runCurrent()

        assertEquals(failed, vm.uiState.value.sendResult)
        assertNull(monev.lastForceRefreshArg)
    }

    @Test
    fun `setSubmitTime clamps hours persists settings and reschedules when enabled`() = runTest(dispatcher) {
        val store = InMemoryAutoSubmitStore(AutoSubmitSettings(enabled = true, consentAtEpochMillis = 1L))
        val scheduler = FakeScheduler()
        val vm = viewModel(store = store, scheduler = scheduler)
        runCurrent()

        vm.setSubmitTime(21, 30)
        assertEquals(21, store.getSettings().submitHour)
        assertEquals(30, store.getSettings().submitMinute)
        assertEquals(1, scheduler.scheduled)
        assertTrue(vm.uiState.value.message.orEmpty().contains("21:30"))
        assertTrue(vm.uiState.value.message.orEmpty().contains("21:10"))

        vm.setSubmitTime(12, 0)
        assertEquals(17, store.getSettings().submitHour)
        assertEquals(0, store.getSettings().submitMinute)

        vm.setSubmitTime(23, 59)
        assertEquals(23, store.getSettings().submitHour)
        assertEquals(55, store.getSettings().submitMinute)
    }
}
