package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendStatus
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** What one device tells its friends for a day. [status] is never [FriendStatus.UNKNOWN]. */
data class BuddyStatusPayload(
    val date: String,
    val status: FriendStatus,
    val streak: Int,
)

/** Pure rules for Tracking Teman: what to report, when to send it, how to read a friend's status. */
object BuddyStatusLogic {
    /** Nudging a friend before this time would just be nagging. */
    val NUDGE_START: LocalTime = LocalTime.of(17, 30)

    /**
     * Maps a dashboard snapshot to today's report, or null when nothing trustworthy can be said:
     * a stale offline cache (its day is not today), an expired session, or an inactive participant.
     */
    fun payloadFrom(snapshot: DashboardSnapshot, now: ZonedDateTime): BuddyStatusPayload? {
        val today = snapshot.today ?: return null
        if (snapshot.sessionExpired) return null
        val lifecycle = snapshot.profile.participantStatus
        if (lifecycle.equals("INACTIVE", ignoreCase = true) || lifecycle.equals("UPCOMING", ignoreCase = true)) {
            return null
        }
        if (today.date != now.toLocalDate().toString()) return null

        val status = when {
            snapshot.isTodayHoliday || today.status == DayStatus.HOLIDAY -> FriendStatus.HOLIDAY
            today.status == DayStatus.NEEDS_REVISION -> FriendStatus.REVISION
            snapshot.hasCheckedInToday -> FriendStatus.FILLED
            else -> FriendStatus.NOT_FILLED
        }
        return BuddyStatusPayload(date = today.date, status = status, streak = snapshot.currentStreak)
    }

    /**
     * Only send what changed. A plain "not filled yet" is not sent at all (friends read the absence of news
     * as unknown), which saves one server write per user per day; it is sent only to retract an earlier
     * report of the same day.
     */
    fun shouldPush(candidate: BuddyStatusPayload, lastPushed: BuddyStatusPayload?): Boolean {
        if (candidate == lastPushed) return false
        if (candidate.status == FriendStatus.NOT_FILLED && lastPushed?.date != candidate.date) return false
        return true
    }

    /** A report from another day says nothing about today. */
    fun effectiveStatus(friend: Friend, today: LocalDate): FriendStatus =
        if (friend.statusDate == today.toString()) friend.status else FriendStatus.UNKNOWN

    fun shouldNudge(friend: Friend, now: ZonedDateTime, isWorkDay: Boolean): Boolean {
        if (!isWorkDay || now.toLocalTime() < NUDGE_START) return false
        return when (effectiveStatus(friend, now.toLocalDate())) {
            FriendStatus.NOT_FILLED, FriendStatus.UNKNOWN -> true
            FriendStatus.FILLED, FriendStatus.HOLIDAY, FriendStatus.REVISION -> false
        }
    }

    fun nudgeText(friend: Friend): String =
        "Hei ${friend.nickname}, jangan lupa isi absen dan logbook Monev hari ini ya! (pengingat dari MonevWidget)"

    fun inviteText(profile: BuddyProfile): String =
        "Tambahkan aku di Tracking Teman MonevWidget. Kode undangan: ${BuddyInvite.format(profile.handle)}"
}

/** Invite code helpers shared by the UI and the repository; same rules as the backend's `normalizeHandle`. */
object BuddyInvite {
    private const val HANDLE_LENGTH = 8
    private val HANDLE_REGEX = Regex("^[A-HJ-NP-Z2-9]{8}$")
    private val NICKNAME_REGEX = Regex("^[\\p{L}\\p{N} ._'-]{1,24}$")

    /** `ABCDEFGH` -> `MN-ABCD-EFGH`. */
    fun format(handle: String): String =
        if (handle.length == HANDLE_LENGTH) "MN-${handle.take(4)}-${handle.drop(4)}" else handle

    /** Accepts `MN-ABCD-EFGH`, `abcd efgh` or `ABCDEFGH`; returns the 8 canonical characters or null. */
    fun normalize(input: String?): String? {
        var cleaned = input.orEmpty().uppercase().replace(Regex("[\\s-]+"), "")
        if (cleaned.startsWith("MN") && cleaned.length == HANDLE_LENGTH + 2) {
            cleaned = cleaned.drop(2)
        }
        return cleaned.takeIf { HANDLE_REGEX.matches(it) }
    }

    /** Trims and collapses whitespace like the backend; null when the name is not 1-24 valid characters. */
    fun normalizeNickname(input: String?): String? {
        val collapsed = input.orEmpty().trim().replace(Regex("\\s+"), " ")
        return collapsed.takeIf { NICKNAME_REGEX.matches(it) }
    }
}
