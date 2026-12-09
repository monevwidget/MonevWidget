package id.monev.widget.domain.usecase

import java.util.Locale

enum class ReadinessId { NOTIFICATIONS, EXACT_ALARMS, BATTERY, AUTOSTART }

data class ReadinessItem(
    val id: ReadinessId,
    val title: String,
    val why: String,
    val done: Boolean,
    /** False when Android offers no way to check it (OEM autostart); the user confirms it by hand. */
    val verifiable: Boolean = true,
)

/** What the device says right now. Everything here can be read from the system. */
data class PlatformSnapshot(
    val notificationsEnabled: Boolean,
    val exactAlarmsAllowed: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val manufacturer: String,
)

data class ReadinessReport(
    val items: List<ReadinessItem> = emptyList(),
    /** Set while the last 17:00 alarm never fired; the real test, since permissions do not prove reliability. */
    val alarmMissedForMillis: Long? = null,
    /** Which OEM-specific hint applies, for the wizard text. */
    val manufacturer: String = "",
) {
    val doneCount: Int get() = items.count { it.done }
    val totalCount: Int get() = items.size
    val isComplete: Boolean get() = items.all { it.done }
}

/** Decides which setup steps apply to this phone and which of them are done. */
object ReadinessEvaluator {
    /** Brands whose system is known to kill background work unless the user allows it by hand. */
    private val AGGRESSIVE_OEMS = listOf(
        "xiaomi", "redmi", "poco", "oppo", "realme", "oneplus", "vivo", "iqoo",
        "huawei", "honor", "tecno", "infinix", "itel", "transsion", "samsung",
    )

    fun isAggressiveOem(manufacturer: String): Boolean {
        val lower = manufacturer.lowercase(Locale.ROOT)
        return AGGRESSIVE_OEMS.any { it in lower }
    }

    fun oemHint(manufacturer: String): String {
        val lower = manufacturer.lowercase(Locale.ROOT)
        return when {
            "xiaomi" in lower || "redmi" in lower || "poco" in lower ->
                "Di Xiaomi/HyperOS: aktifkan Autostart untuk MonevWidget dan pilih 'Tanpa batasan' di Hemat Baterai."
            "oppo" in lower || "realme" in lower || "oneplus" in lower ->
                "Di Oppo/Realme/OnePlus: izinkan 'Mulai otomatis' dan 'Aktivitas latar belakang' untuk MonevWidget."
            "vivo" in lower || "iqoo" in lower ->
                "Di Vivo/iQOO: izinkan 'Mulai otomatis' dan 'Konsumsi daya latar belakang tinggi' untuk MonevWidget."
            "huawei" in lower || "honor" in lower ->
                "Di Huawei/Honor: matikan 'Kelola otomatis' untuk MonevWidget lalu izinkan Mulai otomatis dan Berjalan di latar belakang."
            "tecno" in lower || "infinix" in lower || "itel" in lower || "transsion" in lower ->
                "Di Tecno/Infinix/itel (HiOS): buka Phone Master atau Pengaturan > Baterai, lalu izinkan MonevWidget berjalan di latar belakang dan jangan dibatasi."
            "samsung" in lower ->
                "Di Samsung: jangan masukkan MonevWidget ke 'Sleeping apps' atau 'Deep sleeping apps' di Pengaturan > Baterai."
            else -> "Izinkan MonevWidget berjalan di latar belakang dan mulai otomatis di pengaturan baterai HP."
        }
    }

    fun evaluate(
        platform: PlatformSnapshot,
        autostartAcknowledged: Boolean,
        alarmStatus: AlarmStatus,
    ): ReadinessReport {
        val items = buildList {
            add(
                ReadinessItem(
                    id = ReadinessId.NOTIFICATIONS,
                    title = "Notifikasi",
                    why = "Tanpa izin ini, pengingat absen jam 17:00 dan pantauan per jam tidak akan muncul.",
                    done = platform.notificationsEnabled,
                ),
            )
            add(
                ReadinessItem(
                    id = ReadinessId.EXACT_ALARMS,
                    title = "Alarm tepat waktu",
                    why = "Supaya pengingat berbunyi tepat jam 17:00, bukan tertunda sistem. Auto-Input juga memerlukannya.",
                    done = platform.exactAlarmsAllowed,
                ),
            )
            add(
                ReadinessItem(
                    id = ReadinessId.BATTERY,
                    title = "Baterai tanpa pembatasan",
                    why = "Tanpa ini sistem bisa menunda atau mematikan alarm saat HP diam.",
                    done = platform.ignoringBatteryOptimizations,
                ),
            )
            if (isAggressiveOem(platform.manufacturer)) {
                add(
                    ReadinessItem(
                        id = ReadinessId.AUTOSTART,
                        title = "Berjalan di latar belakang",
                        why = oemHint(platform.manufacturer) + " Android tidak bisa memeriksa ini, jadi konfirmasi sendiri setelah mengaturnya.",
                        done = autostartAcknowledged,
                        verifiable = false,
                    ),
                )
            }
        }
        return ReadinessReport(
            items = items,
            alarmMissedForMillis = (alarmStatus as? AlarmStatus.Missed)?.triggerMillis,
            manufacturer = platform.manufacturer,
        )
    }
}
