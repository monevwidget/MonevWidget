package id.monev.widget.domain.model

import kotlinx.serialization.Serializable

/**
 * The user's own report for one specific day, written ahead of time. It is only ever sent for [date]:
 * a draft from another day is never reused, so the app cannot replay yesterday's text.
 */
@Serializable
data class AutoInputDraft(
    val date: String,
    val activityLog: String,
    val lessonLearned: String,
    val obstacles: String,
    val savedAtEpochMillis: Long = 0L,
) {
    /** Stable fingerprint of the text (case and spacing ignored), used to refuse sending the same text twice. */
    fun fingerprint(): String {
        val normalized = listOf(activityLog, lessonLearned, obstacles)
            .joinToString("\u0000") { it.trim().lowercase().replace(Regex("\\s+"), " ") }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/** What the last automatic attempt for a day did. Written BEFORE the request so a crash can never cause a second POST. */
@Serializable
data class AutoSubmitAttempt(
    val date: String,
    val startedAtEpochMillis: Long,
    val outcome: AttemptOutcome = AttemptOutcome.STARTED,
)

@Serializable
enum class AttemptOutcome {
    /** The POST may or may not have reached the server. */
    STARTED,
    SUBMITTED,
    REJECTED,
}

/** User-controlled state of the automatic safety-net submission. Everything is off until the user opts in. */
@Serializable
data class AutoSubmitSettings(
    val enabled: Boolean = false,
    /** When the user accepted the responsibility notice; null while never accepted. */
    val consentAtEpochMillis: Long? = null,
    /** "Lewati hari ini": no automatic submission for this date. */
    val skipDate: String? = null,
    val attempt: AutoSubmitAttempt? = null,
    /** Fingerprint of the last text that was sent successfully. */
    val lastSubmittedFingerprint: String? = null,
    /** One-line summary of the last run, shown on the settings screen. */
    val lastResultSummary: String? = null,
    /** The participant's timezone id (`Asia/Jakarta`, ...), learned from the profile; the alarms use it. */
    val zoneId: String? = null,
    /** User-configured submission hour (24h, clamped to 17..23). Default: 23. */
    val submitHour: Int = 23,
    /** User-configured submission minute (0..59, clamped at 23:55 max). Default: 50. */
    val submitMinute: Int = 50,
)
