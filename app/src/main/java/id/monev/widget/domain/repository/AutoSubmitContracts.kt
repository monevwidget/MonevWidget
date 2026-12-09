package id.monev.widget.domain.repository

import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.usecase.AutoSubmitTrigger
import id.monev.widget.domain.usecase.SkipReason

/** Persistent state of the safety net: opt-in, today's draft, the attempt marker. */
interface AutoSubmitStore {
    fun getSettings(): AutoSubmitSettings

    /** Applies [transform] and persists synchronously, so a marker written before a POST survives a crash. */
    fun updateSettings(transform: (AutoSubmitSettings) -> AutoSubmitSettings): AutoSubmitSettings

    fun getDraft(): AutoInputDraft?

    fun saveDraft(draft: AutoInputDraft?)
}

/** Outcome of one run. Every non-dry run ends in exactly one of [Submitted], [Skipped] or [Failed]. */
sealed interface AutoSubmitReport {
    /** [verified] is true when the app confirmed the record by reading it back after an uncertain response. */
    data class Submitted(val date: String, val verified: Boolean) : AutoSubmitReport

    data class Skipped(val reason: SkipReason) : AutoSubmitReport

    data class Failed(
        val kind: FailureKind,
        val message: String,
        val secondsLeft: Long,
    ) : AutoSubmitReport

    /** Nothing was sent. [requestBody] is exactly what would have been posted; [checks] lists what passed. */
    data class DryRun(val requestBody: String, val checks: List<String>) : AutoSubmitReport
}

enum class FailureKind {
    SESSION_EXPIRED,
    PREFLIGHT_UNAVAILABLE,
    TOO_LATE,
    REJECTED,
    UNKNOWN_OUTCOME,
}

/** Runs the whole safety net once. Implemented by `AutoSubmitRunner`. */
interface AutoSubmitUseCase {
    suspend fun run(trigger: AutoSubmitTrigger): AutoSubmitReport

    /** Same checks as [run] but only decides whether a last-call alert is warranted; sends nothing. */
    suspend fun preflight(): AutoSubmitPreflight
}

sealed interface AutoSubmitPreflight {
    /** Still unfilled: show the last-call alert. [hasDraft] decides between "will send" and "write it now". */
    data class NeedsAttention(val hasDraft: Boolean, val draftPreview: String?, val skipReason: SkipReason?) : AutoSubmitPreflight

    data class Nothing(val reason: SkipReason) : AutoSubmitPreflight

    data class Unavailable(val message: String) : AutoSubmitPreflight
}

/** Posts the user-visible notifications of the safety net. */
interface AutoSubmitNotifier {
    fun showLastCall(preflight: AutoSubmitPreflight.NeedsAttention)

    fun showResult(report: AutoSubmitReport)

    fun cancelLastCall()
}

/** Arms the 23:30 and 23:50 alarms. */
interface AutoSubmitScheduler {
    fun canScheduleExactAlarms(): Boolean

    fun scheduleAll()

    fun cancelAll()
}
