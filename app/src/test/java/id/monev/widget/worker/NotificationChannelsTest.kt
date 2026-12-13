package id.monev.widget.worker

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import id.monev.widget.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationChannelsTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    @Test
    fun `creates dedicated channels with the four custom ogg notification sounds`() {
        val helper = MonevNotificationHelper(context)
        helper.createChannelsIfNeeded()

        val gentle = manager.getNotificationChannel(MonevNotificationHelper.CHANNEL_ATTENDANCE_REMINDER_GENTLE)!!
        val urgent = manager.getNotificationChannel(MonevNotificationHelper.CHANNEL_ATTENDANCE_REMINDER_URGENT)!!
        val group = manager.getNotificationChannel(MonevNotificationHelper.CHANNEL_GROUP_REMINDER)!!
        val success = manager.getNotificationChannel(MonevNotificationHelper.CHANNEL_ATTENDANCE_SUCCESS)!!

        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_monev_pulse), gentle.sound)
        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_reminder_21), urgent.sound)
        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_monev_chime), group.sound)
        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_monev_coin), success.sound)

        val autoNotifier = AutoSubmitNotifierImpl(context)
        autoNotifier.ensureChannel()
        val autoLastCall = manager.getNotificationChannel(AutoSubmitNotifierImpl.CHANNEL_ID)!!
        val autoSuccess = manager.getNotificationChannel(AutoSubmitNotifierImpl.CHANNEL_SUCCESS)!!
        val autoAlert = manager.getNotificationChannel(AutoSubmitNotifierImpl.CHANNEL_ALERT)!!
        val autoRunning = manager.getNotificationChannel(AutoSubmitNotifierImpl.CHANNEL_RUNNING)!!

        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_monev_pulse), autoLastCall.sound)
        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_monev_coin), autoSuccess.sound)
        assertEquals(NotificationSoundHelper.rawSoundUri(context, R.raw.notif_reminder_21), autoAlert.sound)
        assertNull(autoRunning.sound)
    }

    @Test
    fun `shouldCelebrateCheckIn triggers once per day only when reminded earlier on that date`() {
        val helper = MonevNotificationHelper(context)
        val today = "2026-12-13"

        // Not reminded today -> no reward ping.
        assertFalse(helper.shouldCelebrateCheckIn(today))

        helper.markRemindedDate(today)
        assertTrue(helper.shouldCelebrateCheckIn(today))

        helper.markCelebratedDate(today)
        assertFalse(helper.shouldCelebrateCheckIn(today))
    }
}
