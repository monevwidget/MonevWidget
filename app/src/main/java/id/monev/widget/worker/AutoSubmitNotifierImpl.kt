package id.monev.widget.worker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.monev.widget.MainActivity
import id.monev.widget.R
import id.monev.widget.domain.repository.AutoSubmitNotifier
import id.monev.widget.domain.repository.AutoSubmitPreflight
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.usecase.SkipReason

/** Notifications of the safety net: the configurable last call and the Berhasil / GAGAL result. */
class AutoSubmitNotifierImpl(
    context: Context,
    private val submitTimeProvider: () -> String = { "23:50" },
) : AutoSubmitNotifier {
    private val appContext = context.applicationContext

    fun ensureChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        val attrs = NotificationSoundHelper.notificationAudioAttributes

        val lastCallChannel = NotificationChannel(CHANNEL_ID, "Auto-Input Absen", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pemberitahuan pengingat terakhir sebelum pengiriman otomatis."
            enableVibration(true)
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_monev_pulse), attrs)
        }
        val successChannel = NotificationChannel(CHANNEL_SUCCESS, "Auto-Input Berhasil", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Konfirmasi absen dan laporan harian berhasil dikirim ke Monev."
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_monev_coin), attrs)
        }
        val alertChannel = NotificationChannel(CHANNEL_ALERT, "Auto-Input Gagal atau Terlewat", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Peringatan mendesak jika pengiriman otomatis gagal atau draft belum siap."
            enableVibration(true)
            setSound(NotificationSoundHelper.rawSoundUri(appContext, R.raw.notif_reminder_21), attrs)
        }
        val runningChannel = NotificationChannel(CHANNEL_RUNNING, "Proses Auto-Input", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Notifikasi sementara saat Auto-Input berjalan di latar belakang."
            setSound(null, null)
        }

        manager.createNotificationChannel(lastCallChannel)
        manager.createNotificationChannel(successChannel)
        manager.createNotificationChannel(alertChannel)
        manager.createNotificationChannel(runningChannel)
    }

    @SuppressLint("MissingPermission")
    override fun showLastCall(preflight: AutoSubmitPreflight.NeedsAttention) {
        if (!canPost()) return
        ensureChannel()

        val title: String
        val text: String
        if (preflight.hasDraft) {
            title = "Laporanmu akan dikirim otomatis pukul ${submitTimeProvider()}"
            text = "Draft: \"${preflight.draftPreview.orEmpty()}...\" Kirim sekarang, edit di aplikasi, atau lewati hari ini."
        } else {
            title = "Absen hari ini belum terisi"
            text = when (preflight.skipReason) {
                null -> "Aplikasi tidak bisa memeriksa status ke Monev. Pastikan absen sudah terisi sebelum 23:59."
                SkipReason.NO_DRAFT -> "Tidak ada draft untuk hari ini, jadi tidak ada yang dikirim otomatis. Isi absen di portal sebelum 23:59."
                else -> "${preflight.skipReason.message} Isi absen di portal sebelum 23:59."
            }
        }

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(REQUEST_OPEN_APP))
        if (preflight.hasDraft) {
            builder.addAction(0, "Kirim sekarang", receiverIntent(AutoSubmitActions.SEND_NOW, REQUEST_SEND_NOW))
            builder.addAction(0, "Lewati hari ini", receiverIntent(AutoSubmitActions.SKIP_TODAY, REQUEST_SKIP))
        } else {
            builder.addAction(0, "Buka portal", openPortalIntent())
        }
        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_LAST_CALL, builder.build())
    }

    @SuppressLint("MissingPermission")
    override fun showResult(report: AutoSubmitReport) {
        if (!canPost()) return
        val (title, text) = when (report) {
            is AutoSubmitReport.Submitted -> {
                "Berhasil: absen dan laporan terkirim" to
                    if (report.verified) "Sempat ada gangguan jaringan, tetapi catatan sudah terbaca di Monev." else "Tercatat di Monev untuk ${report.date}."
            }
            is AutoSubmitReport.Failed -> {
                val minutes = report.secondsLeft / 60
                val left = if (report.secondsLeft > 0) " Sisa waktu sekitar $minutes menit." else ""
                "GAGAL: buka portal sekarang" to report.message + left
            }
            is AutoSubmitReport.Skipped -> {
                if (report.reason !in LOUD_SKIPS) return
                "Tidak dikirim otomatis" to "${report.reason.message} Isi absen di portal sebelum 23:59."
            }
            is AutoSubmitReport.DryRun -> return
        }
        ensureChannel()
        val failed = report is AutoSubmitReport.Failed || report is AutoSubmitReport.Skipped
        val resultChannelId = if (failed) CHANNEL_ALERT else CHANNEL_SUCCESS
        val notification = NotificationCompat.Builder(appContext, resultChannelId)
            .setSmallIcon(R.drawable.widget_ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (failed) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (failed) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(if (failed) openPortalIntent() else openAppIntent(REQUEST_OPEN_APP))
            .build()
        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_RESULT, notification)
    }

    override fun cancelLastCall() {
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_LAST_CALL)
    }

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private fun receiverIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            appContext,
            requestCode,
            Intent(appContext, AutoSubmitReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openAppIntent(requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            appContext,
            requestCode,
            Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openPortalIntent(): PendingIntent =
        PendingIntent.getActivity(
            appContext,
            REQUEST_OPEN_PORTAL,
            Intent(Intent.ACTION_VIEW, Uri.parse(PORTAL_FORM_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        private const val LEGACY_CHANNEL_ID = "monev_auto_submit"
        const val CHANNEL_ID = "monev_auto_submit_v2"
        const val CHANNEL_SUCCESS = "monev_auto_submit_success"
        const val CHANNEL_ALERT = "monev_auto_submit_urgent"
        const val CHANNEL_RUNNING = "monev_auto_submit_running"
        const val NOTIFICATION_ID_LAST_CALL = 1003
        const val NOTIFICATION_ID_RESULT = 1004
        private const val REQUEST_OPEN_APP = 2301
        private const val REQUEST_OPEN_PORTAL = 2302
        private const val REQUEST_SEND_NOW = 2303
        private const val REQUEST_SKIP = 2304
        const val PORTAL_FORM_URL = "https://monev.maganghub.kemnaker.go.id/dashboard/riwayat?action=today&view=form"

        /** Skips that leave the day unfilled and therefore deserve a loud notification. */
        private val LOUD_SKIPS = setOf(
            SkipReason.NO_DRAFT,
            SkipReason.DRAFT_NOT_TODAY,
            SkipReason.DRAFT_TOO_SHORT,
            SkipReason.DRAFT_DUPLICATE,
            SkipReason.SURVEY_BLOCKS,
        )
    }
}
