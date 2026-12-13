package id.monev.widget.domain.repository

import id.monev.widget.domain.model.DashboardSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

const val FREE_GROUP_SEAT_LIMIT = 5
const val SUPPORTER_FRIEND_LIMIT = 200
const val MAX_OWNED_GROUPS_FREE = 1
const val MAX_OWNED_GROUPS_SUPPORTER = 5

/** What a group member has reported for a day. [UNKNOWN] means no report for today (not yet filled, or no news). */
@Serializable
enum class FriendStatus {
    FILLED,
    NOT_FILLED,
    HOLIDAY,
    REVISION,
    UNKNOWN,
}

@Serializable
data class BuddyProfile(
    val handle: String,
    val nickname: String,
    val supporter: Boolean = false,
    val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val friendLimit: Int = FREE_GROUP_SEAT_LIMIT,
    val maxOwnedGroups: Int = MAX_OWNED_GROUPS_FREE,
)

/** One member inside a group. Use `BuddyStatusLogic.effectiveStatus` to resolve today's status safely. */
@Serializable
data class GroupMember(
    val handle: String,
    val nickname: String,
    val themeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val status: FriendStatus = FriendStatus.UNKNOWN,
    val statusDate: String? = null,
    val streak: Int = 0,
    val updatedAtIso: String? = null,
)

@Serializable
data class BuddyGroup(
    val groupId: String,
    val name: String,
    val ownerHandle: String,
    val seatLimit: Int = FREE_GROUP_SEAT_LIMIT,
    val createdAtIso: String = "",
    val members: List<GroupMember> = emptyList(),
)

/** Cached snapshot of Tracking Grup state; [profile] is null while the feature is off. */
@Serializable
data class BuddyState(
    val profile: BuddyProfile? = null,
    val groups: List<BuddyGroup> = emptyList(),
    val notifyGroupIds: Set<String> = emptySet(),
    val lastSyncedEpochMillis: Long = 0L,
) {
    val isEnabled: Boolean
        get() = profile != null
}

/** Error answered by the Tracking Grup backend, e.g. `group_full` or `group_not_found`. */
class BuddyApiException(
    val statusCode: Int,
    val errorCode: String?,
    message: String,
) : Exception(message)

/** Opt-in group attendance tracking backed by Cloudflare D1. Nothing is sent unless [enable] succeeded. */
interface BuddyRepository {
    val stateFlow: Flow<BuddyState>

    suspend fun getState(): BuddyState

    suspend fun enable(nickname: String): Result<BuddyProfile>

    suspend fun refresh(): Result<BuddyState>

    /** Sends today's status & active theme if changed. Returns true when something was sent. */
    suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean>

    /** Pushes the current active cat theme when changed (using [snapshot] or cached status). */
    suspend fun pushCurrentTheme(snapshot: DashboardSnapshot? = null): Result<Boolean>

    suspend fun createGroup(name: String): Result<BuddyGroup>

    suspend fun joinGroup(code: String): Result<String>

    suspend fun leaveGroup(groupId: String): Result<Unit>

    suspend fun rotateGroupCode(groupId: String): Result<String>

    suspend fun setGroupNotifyEnabled(groupId: String, enabled: Boolean): Result<Unit>

    /** Erases the account on the server and every local trace. */
    suspend fun disable(): Result<Unit>
}
