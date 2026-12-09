package id.monev.widget.data.local

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.monev.widget.domain.repository.AlarmHeartbeatStore
import id.monev.widget.domain.repository.PlatformProbe
import id.monev.widget.domain.repository.ReadinessStore
import id.monev.widget.domain.usecase.AlarmHeartbeat
import id.monev.widget.domain.usecase.PlatformSnapshot

/** Heartbeat of the daily alarm in plain preferences; one process-wide lock keeps read-modify-write safe. */
class SharedPrefsAlarmHeartbeatStore(context: Context) : AlarmHeartbeatStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): AlarmHeartbeat = synchronized(LOCK) { readLocked() }

    override fun update(transform: (AlarmHeartbeat) -> AlarmHeartbeat): AlarmHeartbeat = synchronized(LOCK) {
        val updated = transform(readLocked())
        prefs.edit()
            .putLong(KEY_ARMED_FOR, updated.armedForMillis)
            .putLong(KEY_LAST_FIRED, updated.lastFiredMillis)
            .putLong(KEY_LAST_MISSED_FOR, updated.lastMissedForMillis)
            .putLong(KEY_LAST_CHECK_RAN, updated.lastCheckRanMillis)
            .commit()
        updated
    }

    private fun readLocked() = AlarmHeartbeat(
        armedForMillis = prefs.getLong(KEY_ARMED_FOR, 0L),
        lastFiredMillis = prefs.getLong(KEY_LAST_FIRED, 0L),
        lastMissedForMillis = prefs.getLong(KEY_LAST_MISSED_FOR, 0L),
        lastCheckRanMillis = prefs.getLong(KEY_LAST_CHECK_RAN, 0L),
    )

    companion object {
        private val LOCK = Any()
        const val PREFS_NAME = "monev_alarm_heartbeat"
        private const val KEY_ARMED_FOR = "armed_for"
        private const val KEY_LAST_FIRED = "last_fired"
        private const val KEY_LAST_MISSED_FOR = "last_missed_for"
        private const val KEY_LAST_CHECK_RAN = "last_check_ran"
    }
}

class SharedPrefsReadinessStore(context: Context) : ReadinessStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isSetupSeen(): Boolean = prefs.getBoolean(KEY_SETUP_SEEN, false)

    override fun markSetupSeen() {
        prefs.edit().putBoolean(KEY_SETUP_SEEN, true).apply()
    }

    override fun isAutostartAcknowledged(): Boolean = prefs.getBoolean(KEY_AUTOSTART_ACK, false)

    override fun acknowledgeAutostart() {
        prefs.edit().putBoolean(KEY_AUTOSTART_ACK, true).apply()
    }

    companion object {
        const val PREFS_NAME = "monev_readiness"
        private const val KEY_SETUP_SEEN = "setup_seen"
        private const val KEY_AUTOSTART_ACK = "autostart_ack"
    }
}

/** Reads the real permission and battery state of this device. */
class AndroidPlatformProbe(context: Context) : PlatformProbe {
    private val appContext = context.applicationContext

    override fun snapshot(): PlatformSnapshot = PlatformSnapshot(
        notificationsEnabled = notificationsEnabled(),
        exactAlarmsAllowed = exactAlarmsAllowed(),
        ignoringBatteryOptimizations = ignoringBatteryOptimizations(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
    )

    private fun notificationsEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private fun exactAlarmsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return true
        return alarmManager.canScheduleExactAlarms()
    }

    private fun ignoringBatteryOptimizations(): Boolean {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return powerManager.isIgnoringBatteryOptimizations(appContext.packageName)
    }
}
