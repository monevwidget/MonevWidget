package id.monev.widget.domain.repository

import id.monev.widget.domain.model.DashboardSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * The friend cap the backend gives a supporter. It is only for copy: the limit the app enforces is the one the server
 * sends in [BuddyProfile.friendLimit]. Keep it equal to `SUPPORTER_FRIEND_LIMIT` in `backend/src/buddy/types.ts`.
 */
const val SUPPORTER_FRIEND_LIMIT = 200

/** What a friend has reported for a day. [UNKNOWN] means no report for today (not yet filled, or no news). */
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
    val friendLimit: Int = 5,
)

/** A linked friend. [status] is the raw server value; use `BuddyStatusLogic.effectiveStatus` for "today". */
@Serializable
data class Friend(
    val handle: String,
    val nickname: String,
    val status: FriendStatus = FriendStatus.UNKNOWN,
    val statusDate: String? = null,
    val streak: Int = 0,
    val updatedAtIso: String? = null,
)

@Serializable
data class FriendRequest(
    val fromHandle: String,
    val nickname: String,
    val atIso: String,
)

/** Cached snapshot of the Tracking Teman state; [profile] is null while the feature is off. */
@Serializable
data class BuddyState(
    val profile: BuddyProfile? = null,
    val friends: List<Friend> = emptyList(),
    val pending: List<FriendRequest> = emptyList(),
    val lastSyncedEpochMillis: Long = 0L,
) {
    val isEnabled: Boolean
        get() = profile != null
}

/** Error answered by the Tracking Teman backend, e.g. `friend_limit_reached` or `code_not_found`. */
class BuddyApiException(
    val statusCode: Int,
    val errorCode: String?,
    message: String,
) : Exception(message)

/** Opt-in mutual friend tracking. Nothing is sent unless [enable] succeeded. */
interface BuddyRepository {
    val stateFlow: Flow<BuddyState>

    suspend fun getState(): BuddyState

    suspend fun enable(nickname: String): Result<BuddyProfile>

    suspend fun refresh(): Result<BuddyState>

    /** Sends today's status if it changed. Returns true when something was sent. Never throws for "feature off". */
    suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean>

    suspend fun sendRequest(code: String): Result<Unit>

    suspend fun respond(fromHandle: String, accept: Boolean): Result<Unit>

    suspend fun unlink(handle: String): Result<Unit>

    /** Erases the account on the server and every local trace. */
    suspend fun disable(): Result<Unit>
}
