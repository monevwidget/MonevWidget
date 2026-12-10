package id.monev.widget.ui.friends

import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendRequest
import id.monev.widget.domain.repository.FriendStatus
import java.time.ZoneId
import java.time.ZonedDateTime

/** Fixed data for the Tracking Teman screenshots, so every picture is deterministic. */
internal object FriendsFixtures {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    /** 19:30 WIB: after the 17:30 nudge start, so a friend who has not filled gets the nudge button. */
    val now: ZonedDateTime = ZonedDateTime.of(2026, 12, 10, 19, 30, 0, 0, zone)

    val profile = BuddyProfile(handle = "K7MQ4XWD", nickname = "Gymnastiar", supporter = false, friendLimit = 5)

    val filledFriend = Friend(
        handle = "H3NR8T2A",
        nickname = "Budi Santoso",
        status = FriendStatus.FILLED,
        statusDate = "2026-12-10",
        streak = 12,
        updatedAtIso = "2026-12-10T10:05:00Z",
    )

    val waitingFriend = Friend(
        handle = "P5WZ9C6E",
        nickname = "Citra Lestari",
        status = FriendStatus.NOT_FILLED,
        statusDate = "2026-12-10",
        streak = 0,
        updatedAtIso = "2026-12-10T08:40:00Z",
    )

    val request = FriendRequest(fromHandle = "D2YF7KQM", nickname = "Dimas Prakoso", atIso = "2026-12-10T11:00:00Z")

    val notEnabled = FriendsUiState()

    val enabledNoFriends = FriendsUiState(buddy = BuddyState(profile = profile))

    val withFriends = FriendsUiState(
        buddy = BuddyState(
            profile = profile,
            friends = listOf(filledFriend, waitingFriend),
            pending = listOf(request),
        ),
    )
}
