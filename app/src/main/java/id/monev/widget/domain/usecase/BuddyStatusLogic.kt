package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyGroup as Group
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.domain.repository.ThemeCatalog
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** What one device tells its groups for a day. [status] is never [FriendStatus.UNKNOWN]. */
data class BuddyStatusPayload(
    val date: String,
    val status: FriendStatus,
    val streak: Int,
    val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
)

/** Confirmed missing members inside one opted-in group. */
data class GroupMissingAlert(
    val groupId: String,
    val groupName: String,
    val missingMembers: List<GroupMember>,
)

/** Pure rules for Tracking Grup: status reporting, member nudging, and hourly group alerts. */
object BuddyStatusLogic {
    /** Nudging a peer before this time would just be nagging. */
    val NUDGE_START: LocalTime = LocalTime.of(17, 30)

    fun payloadFrom(
        snapshot: DashboardSnapshot,
        now: ZonedDateTime,
        themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    ): BuddyStatusPayload? {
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
        val cleanTheme = ThemeCatalog.findById(themeId)?.id ?: ThemeCatalog.DEFAULT_THEME_ID
        return BuddyStatusPayload(
            date = today.date,
            status = status,
            streak = snapshot.currentStreak,
            themeId = cleanTheme,
        )
    }

    /**
     * Only send what changed. A plain "not filled yet" is not sent on its own unless the cat theme changed
     * or we are retracting an earlier report of the same day.
     */
    fun shouldPush(candidate: BuddyStatusPayload, lastPushed: BuddyStatusPayload?): Boolean {
        if (candidate == lastPushed) return false
        if (candidate.status == FriendStatus.NOT_FILLED) {
            if (lastPushed == null) return false
            val sameDayRetraction = lastPushed.date == candidate.date && lastPushed.status != FriendStatus.NOT_FILLED
            val themeChanged = lastPushed.themeId != candidate.themeId
            if (!sameDayRetraction && !themeChanged) return false
        }
        return true
    }

    /** A report from another day says nothing about today. */
    fun effectiveStatus(member: GroupMember, today: LocalDate): FriendStatus =
        if (member.statusDate == today.toString()) member.status else FriendStatus.UNKNOWN

    fun shouldNudge(
        member: GroupMember,
        now: ZonedDateTime,
        isWorkDay: Boolean,
        selfHandle: String? = null,
    ): Boolean {
        if (!isWorkDay || now.toLocalTime() < NUDGE_START) return false
        if (selfHandle != null && member.handle == selfHandle) return false
        return when (effectiveStatus(member, now.toLocalDate())) {
            FriendStatus.NOT_FILLED, FriendStatus.UNKNOWN -> true
            FriendStatus.FILLED, FriendStatus.HOLIDAY, FriendStatus.REVISION -> false
        }
    }

    /**
     * Collects confirmed [FriendStatus.NOT_FILLED] members for opted-in groups only.
     * Strictly excludes [FriendStatus.UNKNOWN] (devices that never synced today) and [selfHandle].
     */
    fun collectNotFilledAlerts(
        groups: List<Group>,
        notifyGroupIds: Set<String>,
        selfHandle: String?,
        today: LocalDate,
        isWorkDay: Boolean,
    ): List<GroupMissingAlert> {
        if (!isWorkDay || notifyGroupIds.isEmpty()) return emptyList()
        return groups.mapNotNull { group ->
            if (group.groupId !in notifyGroupIds) return@mapNotNull null
            val missing = group.members.filter { member ->
                member.handle != selfHandle && effectiveStatus(member, today) == FriendStatus.NOT_FILLED
            }
            if (missing.isEmpty()) null else GroupMissingAlert(group.groupId, group.name, missing)
        }
    }

    fun formatGroupAlertSummary(alerts: List<GroupMissingAlert>): Pair<String, String>? {
        if (alerts.isEmpty()) return null
        val totalMissing = alerts.sumOf { it.missingMembers.size }
        val title = if (alerts.size == 1) {
            "$totalMissing teman di ${alerts[0].groupName} belum absen"
        } else {
            "$totalMissing teman di ${alerts.size} grup belum absen"
        }
        val namesPreview = alerts
            .flatMap { it.missingMembers }
            .distinctBy { it.handle }
            .take(5)
            .joinToString(", ") { it.nickname }
        val suffix = if (totalMissing > 5) " (+lainnya)" else ""
        val message = "Terkonfirmasi belum mengisi Monev hari ini: $namesPreview$suffix. Ketuk untuk colek."
        return title to message
    }

    fun nudgeText(member: GroupMember): String =
        "Hei ${member.nickname}, jangan lupa isi absen dan logbook Monev hari ini ya! (pengingat dari MonevWidget)"

    fun groupInviteText(group: BuddyGroup): String =
        "Gabung ke grup \"${group.name}\" di Tracking Grup MonevWidget pakai kode: ${BuddyGroupCode.format(group.groupId)}"
}

/** Group join code helpers (`GR-XXXX-YYYY`) aligned with backend `normalizeGroupCode`. */
object BuddyGroupCode {
    private const val CODE_LENGTH = 8
    private val CODE_REGEX = Regex("^[A-HJ-NP-Z2-9]{8}$")
    private val GROUP_NAME_REGEX = Regex("^[\\p{L}\\p{N} ._'-]{1,32}$")

    fun format(code: String): String =
        if (code.length == CODE_LENGTH) "GR-${code.take(4)}-${code.drop(4)}" else code

    fun normalize(input: String?): String? {
        var cleaned = input.orEmpty().uppercase().replace(Regex("[\\s-]+"), "")
        if (cleaned.startsWith("GR") && cleaned.length == CODE_LENGTH + 2) {
            cleaned = cleaned.drop(2)
        }
        return cleaned.takeIf { CODE_REGEX.matches(it) }
    }

    fun normalizeGroupName(input: String?): String? {
        val collapsed = input.orEmpty().trim().replace(Regex("\\s+"), " ")
        return collapsed.takeIf { GROUP_NAME_REGEX.matches(it) }
    }
}

/** User handle and nickname validation aligned with the backend. */
object BuddyInvite {
    private const val HANDLE_LENGTH = 8
    private val HANDLE_REGEX = Regex("^[A-HJ-NP-Z2-9]{8}$")
    private val NICKNAME_REGEX = Regex("^[\\p{L}\\p{N} ._'-]{1,24}$")

    fun format(handle: String): String =
        if (handle.length == HANDLE_LENGTH) "MN-${handle.take(4)}-${handle.drop(4)}" else handle

    fun normalize(input: String?): String? {
        var cleaned = input.orEmpty().uppercase().replace(Regex("[\\s-]+"), "")
        if (cleaned.startsWith("MN") && cleaned.length == HANDLE_LENGTH + 2) {
            cleaned = cleaned.drop(2)
        }
        return cleaned.takeIf { HANDLE_REGEX.matches(it) }
    }

    fun normalizeNickname(input: String?): String? {
        val collapsed = input.orEmpty().trim().replace(Regex("\\s+"), " ")
        return collapsed.takeIf { NICKNAME_REGEX.matches(it) }
    }
}
