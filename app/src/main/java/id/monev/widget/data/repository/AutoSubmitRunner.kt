package id.monev.widget.data.repository

import id.monev.widget.data.remote.AttendanceWithLogRequest
import id.monev.widget.data.remote.HomeStatusDto
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.data.remote.UserProfileDto
import id.monev.widget.domain.model.AttemptOutcome
import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitAttempt
import id.monev.widget.domain.repository.AutoSubmitPreflight
import id.monev.widget.domain.repository.AutoSubmitReport
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.repository.AutoSubmitUseCase
import id.monev.widget.domain.repository.FailureKind
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.usecase.AutoSubmitGuard
import id.monev.widget.domain.usecase.AutoSubmitInputs
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import id.monev.widget.domain.usecase.MonevStatsCalculator
import id.monev.widget.domain.usecase.SkipReason
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json

/**
 * The 23:50 safety net, run once. Everything is checked at execution time against live data, never trusted from
 * when the alarm was scheduled:
 *
 * 1. opt-in and "skip today"; 2. participant active; 3. `GET /users/me/home` says no attendance, no holiday, no
 * off day; 4. no survey blocks attendance; 5. the draft is for the server's today, long enough and not the text
 * that was last sent; 6. it is not too late.
 *
 * A marker "attempted for date X" is persisted BEFORE the POST. After a timeout, I/O error or 5xx the outcome is
 * unknown, so the attendance is read back: present means done, absent allows at most one more POST while time
 * remains. The POST is never repeated blindly and never retried by WorkManager.
 */
class AutoSubmitRunner(
    private val apiClient: MonevApiClient,
    private val store: AutoSubmitStore,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : AutoSubmitUseCase {

    private class Gathered(
        val me: UserProfileDto,
        val home: HomeStatusDto,
        val zone: ZoneId,
        val surveyBlocks: Boolean,
        val active: Boolean,
    )

    private sealed interface Gather {
        data class Ok(val data: Gathered) : Gather
        data class Stop(val report: AutoSubmitReport) : Gather
    }

    override suspend fun run(trigger: AutoSubmitTrigger): AutoSubmitReport {
        val report = execute(trigger)
        if (trigger != AutoSubmitTrigger.DRY_RUN) {
            recordSummary(report)
        }
        return report
    }

    override suspend fun preflight(): AutoSubmitPreflight {
        val gathered = when (val g = gather()) {
            is Gather.Ok -> g.data
            is Gather.Stop -> return when (val report = g.report) {
                is AutoSubmitReport.Skipped -> AutoSubmitPreflight.Nothing(report.reason)
                is AutoSubmitReport.Failed -> AutoSubmitPreflight.Unavailable(report.message)
                else -> AutoSubmitPreflight.Unavailable("Pemeriksaan tidak bisa dilakukan.")
            }
        }
        val draft = store.getDraft()
        val inputs = inputsFor(gathered, AutoSubmitTrigger.MANUAL, draft)
        return when (val skip = AutoSubmitGuard.evaluate(inputs)) {
            null -> AutoSubmitPreflight.NeedsAttention(
                hasDraft = true,
                draftPreview = draft?.activityLog?.trim()?.take(PREVIEW_LENGTH),
                skipReason = null,
            )
            SkipReason.NO_DRAFT, SkipReason.DRAFT_NOT_TODAY, SkipReason.DRAFT_TOO_SHORT,
            SkipReason.DRAFT_DUPLICATE, SkipReason.SURVEY_BLOCKS,
            -> AutoSubmitPreflight.NeedsAttention(hasDraft = false, draftPreview = null, skipReason = skip)
            else -> AutoSubmitPreflight.Nothing(skip)
        }
    }

    private suspend fun execute(trigger: AutoSubmitTrigger): AutoSubmitReport {
        val gathered = when (val g = gather()) {
            is Gather.Ok -> g.data
            is Gather.Stop -> return g.report
        }
        val draft = store.getDraft()
        val inputs = inputsFor(gathered, trigger, draft)
        AutoSubmitGuard.evaluate(inputs)?.let { return AutoSubmitReport.Skipped(it) }
        // The guard only passes with a draft; this keeps the compiler and any future change honest.
        val readyDraft = draft ?: return AutoSubmitReport.Skipped(SkipReason.NO_DRAFT)

        if (trigger != AutoSubmitTrigger.DRY_RUN && AutoSubmitGuard.isTooLate(inputs.now)) {
            return AutoSubmitReport.Failed(
                kind = FailureKind.TOO_LATE,
                message = "Terlambat: sudah lewat batas aman pengiriman. Isi manual di portal sebelum 23:59.",
                secondsLeft = AutoSubmitGuard.secondsLeft(inputs.now),
            )
        }

        val request = AttendanceWithLogRequest(
            date = gathered.home.date,
            status = "PRESENT",
            activityLog = readyDraft.activityLog.trim(),
            lessonLearned = readyDraft.lessonLearned.trim(),
            obstacles = readyDraft.obstacles.trim(),
            // No real location fix is available in the background, and none is ever invented.
            latitude = null,
            longitude = null,
        )
        if (trigger == AutoSubmitTrigger.DRY_RUN) {
            return AutoSubmitReport.DryRun(
                requestBody = PRETTY_JSON.encodeToString(AttendanceWithLogRequest.serializer(), request),
                checks = listOf(
                    "Peserta aktif",
                    "Hari kerja, bukan libur (${gathered.home.date})",
                    "Belum ada absen hari ini",
                    "Tidak ada survei yang memblokir absen",
                    "Draft untuk hari ini, tiap kolom minimal ${AutoSubmitGuard.MIN_FIELD_LENGTH} karakter",
                    "Teks berbeda dari laporan terakhir yang terkirim",
                ),
            )
        }

        // Persisted (synchronously) before any byte of the POST leaves the device.
        store.updateSettings {
            it.copy(attempt = AutoSubmitAttempt(gathered.home.date, clockMillis(), AttemptOutcome.STARTED))
        }
        val buildId = apiClient.fetchFrontendBuildId()
        return submit(request, buildId, gathered, readyDraft)
    }

    private suspend fun submit(
        request: AttendanceWithLogRequest,
        buildId: String?,
        gathered: Gathered,
        draft: AutoInputDraft,
    ): AutoSubmitReport {
        var attempts = 0
        while (true) {
            attempts += 1
            val uncertain: Throwable
            try {
                apiClient.createAttendanceWithDailyLog(request, buildId)
                return markSubmitted(draft, request.date, verified = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MonevException.SessionExpiredException) {
                // A 401 means the server refused the token before doing anything: certain, safe to report.
                return rejected(request.date, FailureKind.SESSION_EXPIRED, "Sesi SIAPkerja habis. Login ulang lalu isi manual.", gathered)
            } catch (e: MonevException.UnauthenticatedException) {
                return rejected(request.date, FailureKind.SESSION_EXPIRED, "Belum login SIAPkerja.", gathered)
            } catch (e: MonevException.ApiException) {
                when {
                    e.statusCode == 409 -> {
                        // Most likely "already exists": confirm by reading it back, never by posting again.
                        return when (attendancePresent(gathered, request.date)) {
                            true -> markSubmitted(draft, request.date, verified = true)
                            else -> rejected(request.date, FailureKind.REJECTED, describe(e), gathered)
                        }
                    }
                    e.statusCode in 400..499 && e.statusCode != 408 && e.statusCode != 429 ->
                        return rejected(request.date, FailureKind.REJECTED, describe(e), gathered)
                    else -> uncertain = e
                }
            } catch (e: MonevException.NetworkUnavailableException) {
                uncertain = e
            } catch (e: Exception) {
                uncertain = e
            }

            // The request may or may not have been processed: look before doing anything else.
            when (attendancePresent(gathered, request.date)) {
                true -> return markSubmitted(draft, request.date, verified = true)
                null -> return AutoSubmitReport.Failed(
                    kind = FailureKind.UNKNOWN_OUTCOME,
                    message = "Tidak bisa memastikan apakah absen terkirim (${describe(uncertain)}). Cek di portal sekarang.",
                    secondsLeft = secondsLeft(gathered),
                )
                false -> {
                    val left = secondsLeft(gathered)
                    if (attempts >= MAX_POST_ATTEMPTS || left < AutoSubmitGuard.MIN_SECONDS_LEFT_FOR_RETRY) {
                        return AutoSubmitReport.Failed(
                            kind = FailureKind.UNKNOWN_OUTCOME,
                            message = "Absen belum tercatat dan pengiriman gagal (${describe(uncertain)}). Isi manual di portal sekarang.",
                            secondsLeft = left,
                        )
                    }
                }
            }
        }
    }

    /** Reads today's attendance back: true = present, false = absent, null = could not find out. */
    private suspend fun attendancePresent(gathered: Gathered, date: String): Boolean? = try {
        apiClient.getAttendances(gathered.me.id, date, date).any { it.date.take(10) == date }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun markSubmitted(draft: AutoInputDraft, date: String, verified: Boolean): AutoSubmitReport {
        store.updateSettings {
            it.copy(
                attempt = AutoSubmitAttempt(date, it.attempt?.startedAtEpochMillis ?: clockMillis(), AttemptOutcome.SUBMITTED),
                lastSubmittedFingerprint = draft.fingerprint(),
            )
        }
        return AutoSubmitReport.Submitted(date = date, verified = verified)
    }

    private fun rejected(date: String, kind: FailureKind, message: String, gathered: Gathered): AutoSubmitReport {
        store.updateSettings {
            it.copy(attempt = AutoSubmitAttempt(date, it.attempt?.startedAtEpochMillis ?: clockMillis(), AttemptOutcome.REJECTED))
        }
        return AutoSubmitReport.Failed(kind = kind, message = message, secondsLeft = secondsLeft(gathered))
    }

    private suspend fun gather(): Gather {
        return try {
            val me = apiClient.getMe()
            val home = apiClient.getHome()
            val zone = MonevStatsCalculator.resolveZoneId(me.internshipLocationProvinceCode)
            // The alarms are armed in the participant's own timezone, so remember it for the scheduler.
            if (store.getSettings().zoneId != zone.id) {
                store.updateSettings { it.copy(zoneId = zone.id) }
            }
            val surveyBlocks = runCatching { apiClient.getSurveys() }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    // Surveys are a pre-check only; if they cannot be read the POST itself will report a block.
                    emptyList()
                }
                .any { it.blocksAttendance }
            val lifecycle = MonevStatsCalculator.resolveParticipantLifecycle(
                startDate = me.internshipStartDate,
                endDate = me.internshipEndDate,
                activeInternship = me.participantStatus?.activeInternship,
                statusReason = me.participantStatus?.reason,
                today = LocalDate.parse(home.date.take(10)),
            )
            Gather.Ok(Gathered(me, home, zone, surveyBlocks, active = lifecycle == "ACTIVE"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: MonevException.SessionExpiredException) {
            Gather.Stop(failed(FailureKind.SESSION_EXPIRED, "Sesi SIAPkerja habis. Login ulang di aplikasi."))
        } catch (e: MonevException.UnauthenticatedException) {
            Gather.Stop(failed(FailureKind.SESSION_EXPIRED, "Belum login SIAPkerja."))
        } catch (e: MonevException.ApiException) {
            if (e.statusCode == 409 && INACTIVE_CODES.any { it in e.message.orEmpty().uppercase() }) {
                Gather.Stop(AutoSubmitReport.Skipped(SkipReason.INACTIVE))
            } else {
                Gather.Stop(failed(FailureKind.PREFLIGHT_UNAVAILABLE, "Pemeriksaan ke Monev gagal: ${e.message}"))
            }
        } catch (e: Exception) {
            Gather.Stop(failed(FailureKind.PREFLIGHT_UNAVAILABLE, "Tidak bisa memeriksa status ke Monev: ${e.message}"))
        }
    }

    private fun inputsFor(gathered: Gathered, trigger: AutoSubmitTrigger, draft: AutoInputDraft?): AutoSubmitInputs =
        AutoSubmitInputs(
            now = nowIn(gathered.zone),
            trigger = trigger,
            settings = store.getSettings(),
            draft = draft,
            serverToday = gathered.home.date.take(10),
            hasAttendance = gathered.home.hasAttendance,
            isHoliday = gathered.home.isHoliday,
            isScheduledOffDay = gathered.home.isScheduledOffDay,
            participantActive = gathered.active,
            surveyBlocksAttendance = gathered.surveyBlocks,
        )

    private fun nowIn(zone: ZoneId): ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), zone)

    private fun secondsLeft(gathered: Gathered): Long = AutoSubmitGuard.secondsLeft(nowIn(gathered.zone))

    /** Status, server error and request id: the only trace of our own POST, since TLS cannot be sniffed. */
    private fun describe(error: Throwable): String = when (error) {
        is MonevException.ApiException ->
            "HTTP ${error.statusCode}: ${error.message}" + (error.requestId?.let { " (request-id $it)" } ?: "")
        else -> error.message ?: error::class.java.simpleName
    }

    private fun failed(kind: FailureKind, message: String): AutoSubmitReport.Failed =
        AutoSubmitReport.Failed(kind = kind, message = message, secondsLeft = 0L)

    private fun recordSummary(report: AutoSubmitReport) {
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM HH:mm"))
        val text = when (report) {
            is AutoSubmitReport.Submitted -> "Berhasil dikirim" + if (report.verified) " (dipastikan dari Monev)" else ""
            is AutoSubmitReport.Skipped -> "Tidak dikirim: ${report.reason.message}"
            is AutoSubmitReport.Failed -> "GAGAL: ${report.message}"
            is AutoSubmitReport.DryRun -> return
        }
        store.updateSettings { it.copy(lastResultSummary = "$time. $text") }
    }

    companion object {
        /** The first POST plus at most one more, and only after reading back that the record is absent. */
        const val MAX_POST_ATTEMPTS = 2
        private const val PREVIEW_LENGTH = 160
        private val INACTIVE_CODES = listOf("PARTICIPANT_INACTIVE", "PARTICIPANT_DEACTIVATED", "PARTICIPANT_RESIGNED")
        // Same defaults as the real client (null location is omitted), only pretty-printed for the preview.
        private val PRETTY_JSON = Json { prettyPrint = true }
    }
}
