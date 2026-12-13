package id.monev.widget.ui.friends

import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.domain.repository.MAX_OWNED_GROUPS_SUPPORTER
import id.monev.widget.domain.repository.SUPPORTER_FRIEND_LIMIT
import java.time.ZoneId
import java.time.ZonedDateTime

/** Fixed data for the Tracking Grup screenshots and tests, using fictional personas and distinct cat themes. */
internal object FriendsFixtures {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    /** 19:30 WIB: after the 17:30 nudge start and inside the evening alert window. */
    val now: ZonedDateTime = ZonedDateTime.of(2026, 12, 10, 19, 30, 0, 0, zone)

    val profile = BuddyProfile(
        handle = "K7MQ4XWD",
        nickname = "Raka",
        supporter = true,
        themeId = "moci",
        friendLimit = SUPPORTER_FRIEND_LIMIT,
        maxOwnedGroups = MAX_OWNED_GROUPS_SUPPORTER,
    )

    val selfMember = GroupMember(
        handle = "K7MQ4XWD",
        nickname = "Raka",
        themeId = "moci",
        status = FriendStatus.FILLED,
        statusDate = "2026-12-10",
        streak = 18,
        updatedAtIso = "2026-12-10T10:15:00Z",
    )

    val filledFriend = GroupMember(
        handle = "H3NR8T2A",
        nickname = "Budi Santoso",
        themeId = "chlowie",
        status = FriendStatus.FILLED,
        statusDate = "2026-12-10",
        streak = 12,
        updatedAtIso = "2026-12-10T10:05:00Z",
    )

    val waitingFriend = GroupMember(
        handle = "P5WZ9C6E",
        nickname = "Citra Lestari",
        themeId = "default_cat",
        status = FriendStatus.NOT_FILLED,
        statusDate = "2026-12-10",
        streak = 0,
        updatedAtIso = "2026-12-10T08:40:00Z",
    )

    val sampleGroup = BuddyGroup(
        groupId = "T7MN4P9K",
        name = "Tim Magang Data",
        ownerHandle = "K7MQ4XWD",
        seatLimit = SUPPORTER_FRIEND_LIMIT,
        createdAtIso = "2026-12-01T09:00:00Z",
        members = listOf(selfMember, filledFriend, waitingFriend),
    )

    val notEnabled = FriendsUiState()

    val enabledNoFriends = FriendsUiState(buddy = BuddyState(profile = profile))

    val withFriends = FriendsUiState(
        buddy = BuddyState(
            profile = profile,
            groups = listOf(sampleGroup),
            notifyGroupIds = setOf(sampleGroup.groupId),
        ),
    )
}
