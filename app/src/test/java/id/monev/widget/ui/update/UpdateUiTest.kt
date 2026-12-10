package id.monev.widget.ui.update

import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.UpdateFailure
import id.monev.widget.domain.update.UpdateState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateUiTest {
    private val release = AppRelease("v1.1.0", "1.1.0", "", "", "MonevWidget-1.1.0.apk", "https://x/a.apk", 10, null)

    @Test
    fun `the dashboard card shows an offer and a ready file`() {
        assertEquals(UpdateBannerUi(release, ready = false), updateBannerFor(UpdateState.Available(release), null))
        assertEquals(UpdateBannerUi(release, ready = true), updateBannerFor(UpdateState.Ready(release, File("a.apk")), null))
    }

    @Test
    fun `the dashboard card stays away when there is nothing to offer`() {
        listOf(
            UpdateState.Idle,
            UpdateState.Checking,
            UpdateState.UpToDate,
            UpdateState.Downloading(release, 1, 10),
            UpdateState.Failed(UpdateFailure.OFFLINE),
        ).forEach { assertNull(it.toString(), updateBannerFor(it, null)) }
    }

    @Test
    fun `a dismissed version stays hidden but a newer one comes back`() {
        assertNull(updateBannerFor(UpdateState.Available(release), dismissedVersion = "1.1.0"))
        assertEquals(
            UpdateBannerUi(release, ready = false),
            updateBannerFor(UpdateState.Available(release), dismissedVersion = "1.0.9"),
        )
    }

    @Test
    fun `every failure has a message`() {
        UpdateFailure.entries.forEach { it.messageRes() }
    }
}
