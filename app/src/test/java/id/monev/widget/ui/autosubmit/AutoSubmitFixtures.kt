package id.monev.widget.ui.autosubmit

import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.FailureKind

/** Fixed data for the Auto-Input screenshots. Each draft field is above the 100-character minimum on purpose. */
internal object AutoSubmitFixtures {
    const val TODAY = "2026-12-10"

    const val ACTIVITY =
        "Menyusun dan membersihkan dataset kehadiran peserta magang, lalu membuat ringkasan statistik per unit kerja " +
            "untuk bahan rapat evaluasi mingguan bersama mentor."

    const val LESSON =
        "Belajar bahwa data yang rapi di awal menghemat banyak waktu saat analisis, dan bahwa tiap kolom perlu aturan " +
            "validasi yang jelas sebelum dipakai."

    const val OBSTACLES =
        "Beberapa file sumber memakai format tanggal yang berbeda sehingga perlu diseragamkan dulu, dan itu menyita " +
            "waktu lebih lama dari perkiraan."

    private val enabledSettings = AutoSubmitSettings(enabled = true, consentAtEpochMillis = 1_796_900_000_000L, zoneId = "Asia/Jakarta")

    val disabled = AutoSubmitUiState(today = TODAY)

    val enabledEmptyDraft = AutoSubmitUiState(settings = enabledSettings, today = TODAY)

    /** One field long enough, one half written, one empty, nothing saved yet: every counter state at once. */
    val partialDraft = AutoSubmitUiState(
        settings = enabledSettings,
        today = TODAY,
        activityLog = ACTIVITY,
        lessonLearned = "Belajar merapikan data sebelum dianalisis.",
        draftSaved = false,
    )

    val validDraft = AutoSubmitUiState(
        settings = enabledSettings.copy(lastResultSummary = "9 Des 23:50: Berhasil dikirim."),
        today = TODAY,
        activityLog = ACTIVITY,
        lessonLearned = LESSON,
        obstacles = OBSTACLES,
        draftSaved = true,
    )

    val noExactAlarm = disabled.copy(canScheduleExactAlarms = false)

    val dryRunPassed = validDraft.copy(
        dryRun = AutoSubmitReport.DryRun(
            requestBody = "{\"date\":\"2026-12-10\",\"status\":\"Hadir\",\"activity_log\":\"$ACTIVITY\"," +
                "\"lesson_learned\":\"$LESSON\",\"obstacles\":\"$OBSTACLES\"}",
            checks = listOf(
                "Absen hari ini belum tercatat",
                "Bukan hari libur dan bukan hari di luar jadwal",
                "Draft untuk hari ini, tiap kolom minimal 100 karakter",
                "Teks berbeda dari laporan terakhir",
                "Tidak ada survei yang menghalangi absen",
            ),
        ),
    )

    val dryRunSkipped = validDraft.copy(dryRun = AutoSubmitReport.Skipped(id.monev.widget.domain.usecase.SkipReason.ALREADY_FILLED))

    /** The message is built like `AutoSubmitRunner.describe`: HTTP status, server message and request id. */
    val sendFailed = validDraft.copy(
        sendResult = AutoSubmitReport.Failed(
            kind = FailureKind.REJECTED,
            message = "HTTP 422: Uraian aktivitas tidak valid (request-id 7f3a9c21-4b6e-4d0a-9c1f-5e2b8a60d314)",
            secondsLeft = 540L,
        ),
    )

    val sendSubmitted = validDraft.copy(sendResult = AutoSubmitReport.Submitted(date = TODAY, verified = true))
}
