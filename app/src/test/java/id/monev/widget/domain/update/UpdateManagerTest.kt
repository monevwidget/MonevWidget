package id.monev.widget.domain.update

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateManagerTest {
    private val installed = InstalledApp("id.monev.widget", "1.0.3", 4, setOf("AA:BB"))
    private val newer = release("1.1.0")
    private lateinit var apk: File

    private var nowMillis = 10L * UpdateManager.CHECK_INTERVAL_MILLIS
    private val store = FakeStore()
    private val source = FakeSource()
    private val fetcher = FakeFetcher()
    private val inspector = FakeInspector()

    @Before
    fun setUp() {
        apk = File.createTempFile("update", ".apk")
        fetcher.file = apk
    }

    @After
    fun tearDown() {
        apk.delete()
    }

    private fun TestScope.manager(scope: CoroutineScope = this) =
        UpdateManager(source, fetcher, inspector, store, installed, scope) { nowMillis }

    private fun release(version: String) = AppRelease(
        tag = "v$version",
        versionName = version,
        notes = "Catatan",
        pageUrl = "https://github.com/monevwidget/MonevWidget/releases/tag/v$version",
        apkName = "MonevWidget-$version.apk",
        apkUrl = "https://github.com/monevwidget/MonevWidget/releases/download/v$version/MonevWidget-$version.apk",
        apkSizeBytes = 1000,
        apkSha256 = null,
    )

    @Test
    fun `a newer release becomes available and is remembered`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(newer), manager.state.value)
        assertEquals(newer, store.knownRelease)
        assertEquals(nowMillis, store.lastCheckedAtMillis)
    }

    @Test
    fun `the same version or no release at all means up to date`() = runTest {
        store.knownRelease = newer
        source.results += ReleaseLookup.Found(release("1.0.3"))
        source.results += ReleaseLookup.NoRelease
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, manager.state.value)
        assertNull(store.knownRelease)
        manager.checkNow()
        advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, manager.state.value)
    }

    @Test
    fun `a manual check shows its error and an automatic one stays quiet`() = runTest {
        source.results += UpdateException(UpdateFailure.OFFLINE)
        source.results += UpdateException(UpdateFailure.OFFLINE)
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateFailure.OFFLINE), manager.state.value)

        val quiet = manager()
        quiet.checkIfDue()
        advanceUntilIdle()
        assertEquals(UpdateState.Idle, quiet.state.value)
        assertEquals("a failed check is not counted as done", 0L, store.lastCheckedAtMillis)
    }

    @Test
    fun `the automatic check runs once a day, only when switched on, and waits after a failure`() = runTest {
        source.results += UpdateException(UpdateFailure.SERVER)
        source.results += ReleaseLookup.NoRelease
        val manager = manager()

        manager.setAutoCheck(false)
        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals("switched off", 0, source.calls)

        manager.setAutoCheck(true)
        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals(1, source.calls)

        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals("too soon after a failed try", 1, source.calls)

        nowMillis += UpdateManager.RETRY_INTERVAL_MILLIS
        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals(2, source.calls)

        nowMillis += UpdateManager.CHECK_INTERVAL_MILLIS - 1
        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals("less than a day since the last good check", 2, source.calls)

        nowMillis += 1
        source.results += ReleaseLookup.NoRelease
        manager.checkIfDue()
        advanceUntilIdle()
        assertEquals(3, source.calls)
    }

    @Test
    fun `a downloaded and verified file is ready to install`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        inspector.facts = ApkFacts("id.monev.widget", 5, setOf("AA:BB"))
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        advanceUntilIdle()
        assertEquals(UpdateState.Ready(newer, apk), manager.state.value)
        assertTrue(apk.exists())
    }

    @Test
    fun `a file signed by someone else is deleted and never becomes ready`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        inspector.facts = ApkFacts("id.monev.widget", 5, setOf("EVIL:KEY"))
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateFailure.WRONG_SIGNER, newer), manager.state.value)
        assertFalse(apk.exists())
    }

    @Test
    fun `a failed download can be retried`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        fetcher.failure = UpdateException(UpdateFailure.CORRUPT)
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        advanceUntilIdle()
        assertEquals(UpdateState.Failed(UpdateFailure.CORRUPT, newer), manager.state.value)

        fetcher.failure = null
        inspector.facts = ApkFacts("id.monev.widget", 5, setOf("AA:BB"))
        manager.download()
        advanceUntilIdle()
        assertEquals(UpdateState.Ready(newer, apk), manager.state.value)
    }

    @Test
    fun `progress is reported while downloading`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        fetcher.hang = true
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        runCurrent()
        assertEquals(UpdateState.Downloading(newer, 400, 1000), manager.state.value)
        manager.cancelDownload()
        advanceUntilIdle()
    }

    @Test
    fun `cancelling a download goes back to the offer`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        fetcher.hang = true
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        runCurrent()
        manager.cancelDownload()
        advanceUntilIdle()
        assertEquals(UpdateState.Available(newer), manager.state.value)
    }

    @Test
    fun `a check does not disturb a download or a ready file`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        inspector.facts = ApkFacts("id.monev.widget", 5, setOf("AA:BB"))
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.download()
        advanceUntilIdle()
        val calls = source.calls
        manager.checkNow()
        advanceUntilIdle()
        assertEquals(calls, source.calls)
        assertTrue(manager.state.value is UpdateState.Ready)
    }

    @Test
    fun `dismissing hides the card for that version only`() = runTest {
        source.results += ReleaseLookup.Found(newer)
        val manager = manager()
        manager.checkNow()
        advanceUntilIdle()
        manager.dismissBanner()
        assertEquals("1.1.0", manager.settings.value.dismissedVersion)
        assertEquals("1.1.0", store.dismissedVersion)
    }

    @Test
    fun `a release remembered from an earlier run is offered again unless the app has caught up`() = runTest {
        store.knownRelease = newer
        assertEquals(UpdateState.Available(newer), manager().state.value)

        store.knownRelease = release("1.0.3")
        assertEquals(UpdateState.Idle, manager().state.value)
    }

    @Test
    fun `old downloads are cleaned up when the manager starts`() = runTest {
        manager()
        advanceUntilIdle()
        assertEquals("1.0.3", fetcher.clearedFor)
    }

    private class FakeSource : ReleaseSource {
        val results = ArrayDeque<Any>()
        var calls = 0

        override suspend fun latestRelease(): ReleaseLookup {
            calls++
            return when (val next = results.removeFirst()) {
                is UpdateException -> throw next
                else -> next as ReleaseLookup
            }
        }
    }

    private class FakeFetcher : ApkFetcher {
        lateinit var file: File
        var failure: UpdateException? = null
        var hang = false
        var clearedFor: String? = null

        override suspend fun fetch(release: AppRelease, onProgress: (Long, Long) -> Unit): File {
            failure?.let { throw it }
            if (hang) {
                onProgress(400, 1000)
                awaitCancellation()
            }
            onProgress(release.apkSizeBytes, release.apkSizeBytes)
            return file
        }

        override fun clearStale(installedVersionName: String) {
            clearedFor = installedVersionName
        }
    }

    private class FakeInspector : ApkInspector {
        var facts: ApkFacts? = null
        override fun inspect(apk: File): ApkFacts? = facts
    }

    private class FakeStore : UpdateStore {
        override var autoCheckEnabled = true
        override var lastCheckedAtMillis = 0L
        override var dismissedVersion: String? = null
        override var knownRelease: AppRelease? = null
    }
}
