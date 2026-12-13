package id.monev.widget.worker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.monev.widget.MainActivity
import id.monev.widget.R

/** Manages NotificationChannels with bundled audio cues and adaptive Monev notifications. */
class MonevNotificationHelper(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun createChannelsIfNeeded() {
        notificationManager.deleteNotificationChannel(LEGACY_CHANNEL_ATTENDANCE_REMINDER)
        val attrs = NotificationSoundHelper.notificationAudioAttributes

        val gentleReminderChannel = NotificationChannel(
            CHANNEL_ATTENDANCE_REMINDER_GENTLE,
            "Pengingat Absen Harian",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Pengingat halus mulai jam 17:00 hingga 20:00 saat belum absen."
            enableVibration(true)
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_monev_pulse), attrs)
        }

        val urgentReminderChannel = NotificationChannel(
            CHANNEL_ATTENDANCE_REMINDER_URGENT,
            "Pengingat Absen Mendesak (21:00+)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Pengingat tegas mulai pukul 21:00 atau saat logbook perlu revisi."
            enableVibration(true)
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_reminder_21), attrs)
        }

        val sessionChannel = NotificationChannel(
            CHANNEL_SESSION_ALERT,
            "Status Sesi SiapKerja",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifikasi saat sesi login SiapKerja perlu diperbarui."
        }

        val groupChannel = NotificationChannel(
            CHANNEL_GROUP_REMINDER,
            "Pengingat Grup Teman",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Pengingat per jam mulai 19:30 bila anggota grup yang dipilih terkonfirmasi belum absen."
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_monev_chime), attrs)
        }

        val successChannel = NotificationChannel(
            CHANNEL_ATTENDANCE_SUCCESS,
            "Absen Berhasil Tercatat",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifikasi saat absen hari ini terkonfirmasi tercatat setelah pengingat."
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_monev_coin), attrs)
        }

        notificationManager.createNotificationChannel(gentleReminderChannel)
        notificationManager.createNotificationChannel(urgentReminderChannel)
        notificationManager.createNotificationChannel(sessionChannel)
        notificationManager.createNotificationChannel(groupChannel)
        notificationManager.createNotificationChannel(successChannel)
    }

    fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    fun showAttendanceReminder(
        title: String,
        message: String,
        isUrgent: Boolean = false,
        remindedDate: String? = null,
    ) {
        if (remindedDate != null) {
            markRemindedDate(remindedDate)
        }
        createChannelsIfNeeded()
        if (!canPostNotifications()) return

        val channelId = if (isUrgent) CHANNEL_ATTENDANCE_REMINDER_URGENT else CHANNEL_ATTENDANCE_REMINDER_GENTLE
        val notification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(mainActivityPendingIntent(REQUEST_CODE_REMINDER_TAP))
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_REMINDER, notification)
    }

    @SuppressLint("MissingPermission")
    fun showAttendanceSuccessNotification(
        date: String,
        streak: Int,
    ) {
        markCelebratedDate(date)
        createChannelsIfNeeded()
        if (!canPostNotifications()) return

        val message = if (streak > 0) {
            "Mantap! Absen dan logbook hari ini sudah tercatat · Streak $streak hari."
        } else {
            "Mantap! Absen dan logbook Monev hari ini sudah tercatat."
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ATTENDANCE_SUCCESS)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle("Telah Absen Hari Ini")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(mainActivityPendingIntent(REQUEST_CODE_SUCCESS_TAP))
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_ATTENDANCE_SUCCESS, notification)
    }

    @SuppressLint("MissingPermission")
    fun showSessionExpiredNotification() {
        createChannelsIfNeeded()
        if (!canPostNotifications()) return

        val message = "Sesi Monev MagangHub kedaluwarsa. Ketuk untuk login ulang via SiapKerja."
        val notification = NotificationCompat.Builder(appContext, CHANNEL_SESSION_ALERT)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle("Login Ulang Diperlukan")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(mainActivityPendingIntent(REQUEST_CODE_SESSION_TAP))
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_SESSION_EXPIRED, notification)
    }

    @SuppressLint("MissingPermission")
    fun showGroupMissingReminder(
        title: String,
        message: String,
    ) {
        createChannelsIfNeeded()
        if (!canPostNotifications()) return

        val notification = NotificationCompat.Builder(appContext, CHANNEL_GROUP_REMINDER)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(mainActivityPendingIntent(REQUEST_CODE_GROUP_TAP, navigateTarget = TARGET_FRIENDS))
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_GROUP_REMINDER, notification)
    }

    fun cancelGroupReminder() {
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_GROUP_REMINDER)
    }

    fun cancelAttendanceReminder() {
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_REMINDER)
    }

    fun cancelSessionExpiredNotification() {
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_SESSION_EXPIRED)
    }

    fun isSessionExpiredNotified(): Boolean =
        prefs.getBoolean(KEY_SESSION_EXPIRED_NOTIFIED, false)

    fun markSessionExpiredNotified(notified: Boolean) {
        prefs.edit().putBoolean(KEY_SESSION_EXPIRED_NOTIFIED, notified).apply()
    }

    fun markRemindedDate(date: String) {
        prefs.edit().putString(KEY_LAST_REMINDED_DATE, date).apply()
    }

    fun shouldCelebrateCheckIn(date: String): Boolean =
        prefs.getString(KEY_LAST_REMINDED_DATE, null) == date &&
            prefs.getString(KEY_LAST_CELEBRATED_DATE, null) != date

    fun markCelebratedDate(date: String) {
        prefs.edit().putString(KEY_LAST_CELEBRATED_DATE, date).apply()
    }

    private fun mainActivityPendingIntent(requestCode: Int, navigateTarget: String? = null): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (navigateTarget != null) {
                putExtra(EXTRA_NAVIGATE_TARGET, navigateTarget)
            }
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val LEGACY_CHANNEL_ATTENDANCE_REMINDER = "monev_attendance_reminder"

        const val CHANNEL_ATTENDANCE_REMINDER_GENTLE = "monev_attendance_reminder_gentle"
        const val CHANNEL_ATTENDANCE_REMINDER_URGENT = "monev_attendance_reminder_urgent"
        const val CHANNEL_SESSION_ALERT = "monev_session_alert"
        const val CHANNEL_GROUP_REMINDER = "monev_group_reminder"
        const val CHANNEL_ATTENDANCE_SUCCESS = "monev_attendance_success"

        const val NOTIFICATION_ID_REMINDER = 1001
        const val NOTIFICATION_ID_SESSION_EXPIRED = 1002
        const val NOTIFICATION_ID_GROUP_REMINDER = 1006
        const val NOTIFICATION_ID_ATTENDANCE_SUCCESS = 1007

        const val EXTRA_NAVIGATE_TARGET = "navigate_target"
        const val TARGET_FRIENDS = "friends"

        private const val REQUEST_CODE_REMINDER_TAP = 2001
        private const val REQUEST_CODE_SESSION_TAP = 2002
        private const val REQUEST_CODE_GROUP_TAP = 2006
        private const val REQUEST_CODE_SUCCESS_TAP = 2007

        private const val PREFS_NAME = "monev_worker_prefs"
        private const val KEY_SESSION_EXPIRED_NOTIFIED = "session_expired_notified"
        private const val KEY_LAST_REMINDED_DATE = "last_reminded_date"
        private const val KEY_LAST_CELEBRATED_DATE = "last_celebrated_date"
    }
}
