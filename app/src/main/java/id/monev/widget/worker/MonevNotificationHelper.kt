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

/** Manages NotificationChannels and adaptive Monev reminder / re-login notifications. */
class MonevNotificationHelper(
    private val context: Context,
) {
    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun createChannelsIfNeeded() {
        val reminderChannel = NotificationChannel(
            CHANNEL_ATTENDANCE_REMINDER,
            "Pengingat Absen Harian",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Pengingat harian jam 17:00 dan cek per jam saat belum absen."
            enableVibration(true)
        }

        val sessionChannel = NotificationChannel(
            CHANNEL_SESSION_ALERT,
            "Status Sesi SiapKerja",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifikasi saat sesi login SiapKerja perlu diperbarui."
        }

        notificationManager.createNotificationChannel(reminderChannel)
        notificationManager.createNotificationChannel(sessionChannel)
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
    ) {
        createChannelsIfNeeded()
        if (!canPostNotifications()) return

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ATTENDANCE_REMINDER)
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

    private fun mainActivityPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_ATTENDANCE_REMINDER = "monev_attendance_reminder"
        const val CHANNEL_SESSION_ALERT = "monev_session_alert"

        const val NOTIFICATION_ID_REMINDER = 1001
        const val NOTIFICATION_ID_SESSION_EXPIRED = 1002

        private const val REQUEST_CODE_REMINDER_TAP = 2001
        private const val REQUEST_CODE_SESSION_TAP = 2002

        private const val PREFS_NAME = "monev_worker_prefs"
        private const val KEY_SESSION_EXPIRED_NOTIFIED = "session_expired_notified"
    }
}
