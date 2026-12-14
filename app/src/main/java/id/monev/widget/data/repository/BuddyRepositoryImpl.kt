package id.monev.widget.data.repository

import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.data.remote.BuddyApiClient
import id.monev.widget.data.remote.BuddyCredentials
import id.monev.widget.data.remote.BuddyGroupDto
import id.monev.widget.data.remote.BuddyGroupMemberDto
import id.monev.widget.data.remote.BuddyGroupsDto
import id.monev.widget.data.remote.BuddyProfileDto
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyGroup
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.GroupMember
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.scheduler.GroupReminderScheduler
import id.monev.widget.domain.usecase.BuddyGroupCode
import id.monev.widget.domain.usecase.BuddyInvite
import id.monev.widget.domain.usecase.BuddyStatusLogic
import id.monev.widget.domain.usecase.BuddyStatusPayload
import id.monev.widget.domain.usecase.MonevStatsCalculator
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [BuddyRepository] over [BuddyApiClient] and [BuddyLocalStore]. Opt-in: until [enable] succeeds there are
 * no credentials and every call that would touch the network returns without sending anything.
 */
class BuddyRepositoryImpl(
    private val apiClient: BuddyApiClient,
    private val store: BuddyLocalStore,
    private val themeRepository: ThemePreferenceRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val deviceSigner: DeviceProofSigner = NoDeviceSigner,
    private val groupReminderScheduler: GroupReminderScheduler = NoOpGroupReminderScheduler,
    private val cachedDashboardProvider: suspend () -> DashboardSnapshot? = { null },
) : BuddyRepository {

    // A broken Keystore must never break construction: it only means Tracking Grup starts switched off.
    private val state = MutableStateFlow(loadInitialState())

    override val stateFlow: Flow<BuddyState> = state.asStateFlow()

    override suspend fun getState(): BuddyState = state.value

    private fun loadInitialState(): BuddyState {
        val cached = runCatching { store.getCachedState() }.getOrNull() ?: return BuddyState()
        val storedNotifyIds = runCatching { store.getNotifyGroupIds() }.getOrDefault(emptySet())
        val validIds = cached.groups.map { it.groupId }.toSet()
        return cached.copy(notifyGroupIds = storedNotifyIds.intersect(validIds))
    }

    override suspend fun enable(nickname: String): Result<BuddyProfile> = runSuspendCatching {
        val cleanName = BuddyInvite.normalizeNickname(nickname)
            ?: throw IllegalArgumentException(
                "Nama panggilan 1-24 karakter: huruf, angka, spasi, titik, strip, garis bawah atau apostrof.",
            )
        val prefs = themeRepository.getPreferences()
        val activeTheme = activeThemeId(prefs)
        val registered = apiClient.register(cleanName, supportingLicense(prefs), proofFor(prefs), activeTheme)

        val credentials = BuddyCredentials(handle = registered.handle, secret = registered.secret)
        store.saveCredentials(credentials)
        store.saveLastPushed(null)
        store.saveNotifyGroupIds(emptySet())
        store.saveLastGroupAlertSlot(null)
        val profile = BuddyProfile(
            handle = registered.handle,
            nickname = registered.nickname,
            supporter = registered.supporter,
            themeId = registered.themeId,
            friendLimit = registered.friendLimit,
            maxOwnedGroups = registered.maxOwnedGroups,
        )
        publish(BuddyState(profile = profile, groups = emptyList(), notifyGroupIds = emptySet(), lastSyncedEpochMillis = clockMillis()))
        val cachedSnapshot = try {
            cachedDashboardProvider()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (cachedSnapshot != null) {
            try {
                pushStatusInternal(credentials, cachedSnapshot, registered.themeId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Enabling succeeded; status can sync on the next dashboard or group refresh.
            }
        }
        profile
    }

    override suspend fun refresh(): Result<BuddyState> = runSuspendCatching {
        val credentials = requireCredentials()
        syncProfileIfNeeded(credentials)
        val dto = authorized { apiClient.groups(credentials) }
        val next = publish(toState(dto))
        groupReminderScheduler.syncSchedule()
        next
    }

    override suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean> = runSuspendCatching {
        val credentials = store.getCredentials() ?: return@runSuspendCatching false
        val prefs = themeRepository.getPreferences()
        val activeTheme = activeThemeId(prefs)
        if (state.value.profile?.supporter != true && supportingLicense(prefs) != null) {
            syncProfileIfNeeded(credentials, prefs, activeTheme)
        }
        pushStatusInternal(credentials, snapshot, activeTheme)
    }

    override suspend fun pushCurrentTheme(snapshot: DashboardSnapshot?): Result<Boolean> = runSuspendCatching {
        val credentials = store.getCredentials() ?: return@runSuspendCatching false
        val prefs = themeRepository.getPreferences()
        val activeTheme = activeThemeId(prefs)
        val needsLicense = state.value.profile?.supporter != true
        val licenseToken = if (needsLicense) supportingLicense(prefs) else null
        val updatedDto = authorized {
            apiClient.updateProfile(
                credentials = credentials,
                licenseToken = licenseToken,
                proof = if (licenseToken != null) proofFor(prefs) else null,
                themeId = activeTheme,
            )
        }
        val effectiveSnapshot = snapshot ?: cachedDashboardProvider()
        if (effectiveSnapshot != null) {
            pushStatusInternal(credentials, effectiveSnapshot, updatedDto.themeId)
        } else {
            val last = store.getLastPushed()
            if (last != null && last.themeId != updatedDto.themeId) {
                store.saveLastPushed(last.copy(themeId = updatedDto.themeId))
            }
        }
        val updatedProfile = updatedDto.toDomain()
        val current = state.value
        val nextGroups = current.groups.map { group ->
            group.copy(
                members = group.members.map { member ->
                    if (member.handle == updatedProfile.handle) member.copy(themeId = updatedProfile.themeId) else member
                },
            )
        }
        publish(current.copy(profile = updatedProfile, groups = nextGroups))
        true
    }

    override suspend fun createGroup(name: String): Result<BuddyGroup> = runSuspendCatching {
        val cleanName = BuddyGroupCode.normalizeGroupName(name)
            ?: throw IllegalArgumentException("Nama grup 1-32 karakter: huruf, angka, spasi, titik, strip, garis bawah atau apostrof.")
        val credentials = requireCredentials()
        syncProfileIfNeeded(credentials)
        val groupDto = authorized { apiClient.createGroup(credentials, cleanName) }
        val group = store.getLastPushed()?.let { lastPushed ->
            groupDto.toDomain().withSelfStatus(
                selfHandle = credentials.handle,
                payload = lastPushed,
                updatedAtIso = Instant.ofEpochMilli(clockMillis()).toString(),
                onlyIfUnknown = true,
            )
        } ?: groupDto.toDomain()
        val current = state.value
        val updatedGroups = listOf(group) + current.groups.filterNot { it.groupId == group.groupId }
        publish(current.copy(groups = updatedGroups, lastSyncedEpochMillis = clockMillis()))
        group
    }

    override suspend fun joinGroup(code: String): Result<String> = runSuspendCatching {
        val cleanCode = BuddyGroupCode.normalize(code)
            ?: throw IllegalArgumentException("Kode grup tidak valid. Contoh: GR-ABCD-EFGH.")
        val credentials = requireCredentials()
        val groupId = authorized { apiClient.joinGroup(credentials, cleanCode) }
        val dto = authorized { apiClient.groups(credentials) }
        publish(toState(dto))
        groupReminderScheduler.syncSchedule()
        groupId
    }

    override suspend fun leaveGroup(groupId: String): Result<Unit> = runSuspendCatching {
        val credentials = requireCredentials()
        authorized { apiClient.leaveGroup(credentials, groupId) }
        val remainingGroups = state.value.groups.filterNot { it.groupId == groupId }
        val updatedNotifyIds = store.getNotifyGroupIds() - groupId
        store.saveNotifyGroupIds(updatedNotifyIds)
        publish(state.value.copy(groups = remainingGroups, notifyGroupIds = updatedNotifyIds))
        groupReminderScheduler.syncSchedule()
    }

    override suspend fun rotateGroupCode(groupId: String): Result<String> = runSuspendCatching {
        val credentials = requireCredentials()
        val newGroupId = authorized { apiClient.rotateGroup(credentials, groupId) }
        val storedNotifyIds = store.getNotifyGroupIds()
        val updatedNotifyIds = if (groupId in storedNotifyIds) {
            (storedNotifyIds - groupId) + newGroupId
        } else {
            storedNotifyIds
        }
        store.saveNotifyGroupIds(updatedNotifyIds)
        val updatedGroups = state.value.groups.map { group ->
            if (group.groupId == groupId) group.copy(groupId = newGroupId) else group
        }
        publish(state.value.copy(groups = updatedGroups, notifyGroupIds = updatedNotifyIds))
        groupReminderScheduler.syncSchedule()
        newGroupId
    }

    override suspend fun setGroupNotifyEnabled(groupId: String, enabled: Boolean): Result<Unit> = runSuspendCatching {
        val current = state.value
        val validGroupIds = current.groups.map { it.groupId }.toSet()
        require(groupId in validGroupIds) { "Grup tidak ditemukan di perangkat ini." }
        val candidate = if (enabled) store.getNotifyGroupIds() + groupId else store.getNotifyGroupIds() - groupId
        val nextIds = candidate.intersect(validGroupIds)
        store.saveNotifyGroupIds(nextIds)
        publish(current.copy(notifyGroupIds = nextIds))
        groupReminderScheduler.syncSchedule()
    }

    override suspend fun disable(): Result<Unit> = runSuspendCatching {
        val credentials = store.getCredentials()
        if (credentials != null) {
            try {
                apiClient.leave(credentials)
            } catch (e: BuddyApiException) {
                // 401 means the server already forgot this device; anything else keeps the account so the user can retry.
                if (e.statusCode != 401) throw e
            }
        }
        store.clear()
        state.value = BuddyState()
        groupReminderScheduler.cancelAll()
    }

    private suspend fun pushStatusInternal(
        credentials: BuddyCredentials,
        snapshot: DashboardSnapshot,
        activeTheme: String,
    ): Boolean {
        val zone = MonevStatsCalculator.resolveZoneId(snapshot.profile.provinceCode)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), zone)
        val payload = BuddyStatusLogic.payloadFrom(snapshot, now, activeTheme) ?: return false
        if (!BuddyStatusLogic.shouldPush(payload, store.getLastPushed())) return false

        authorized {
            apiClient.pushStatus(
                credentials = credentials,
                date = payload.date,
                status = payload.status.name,
                streak = payload.streak,
                themeId = payload.themeId,
            )
        }
        store.saveLastPushed(payload)
        val current = state.value
        if (current.groups.isNotEmpty()) {
            val nowIso = Instant.ofEpochMilli(clockMillis()).toString()
            publish(
                current.copy(
                    groups = current.groups.map { it.withSelfStatus(credentials.handle, payload, nowIso) },
                ),
            )
        }
        return true
    }

    private suspend fun syncProfileIfNeeded(
        credentials: BuddyCredentials,
        prefsOverride: ThemePreferences? = null,
        themeOverride: String? = null,
    ) {
        val profile = state.value.profile ?: return
        val prefs = prefsOverride ?: themeRepository.getPreferences()
        val activeTheme = themeOverride ?: activeThemeId(prefs)
        val licenseToken = if (!profile.supporter) supportingLicense(prefs) else null
        val themeChanged = profile.themeId != activeTheme
        if (licenseToken == null && !themeChanged) return
        // Best effort: a failure here must not block showing groups.
        runCatching {
            val updated = apiClient.updateProfile(
                credentials = credentials,
                licenseToken = licenseToken,
                proof = if (licenseToken != null) proofFor(prefs) else null,
                themeId = if (themeChanged || licenseToken != null) activeTheme else null,
            )
            val current = state.value
            if (current.profile != null) {
                state.value = current.copy(profile = updated.toDomain())
            }
        }
    }

    private fun activeThemeId(prefs: ThemePreferences): String {
        if (!prefs.isSupporter) return ThemeCatalog.DEFAULT_THEME_ID
        return ThemeCatalog.findById(prefs.activeThemeId)?.id ?: ThemeCatalog.DEFAULT_THEME_ID
    }

    /** The license token, only while it counts on this phone. A lapsed one is not offered. */
    private fun supportingLicense(prefs: ThemePreferences): String? =
        if (prefs.isSupporter) prefs.licenseToken else null

    /** The proof a version 2 license needs; a version 1 license counts on its signature alone. */
    private fun proofFor(prefs: ThemePreferences): DeviceProof? {
        val transactionId = prefs.licenseTransactionId
        if (!prefs.isDeviceBoundLicense || transactionId.isNullOrBlank()) return null
        return DeviceProof.create(deviceSigner, DeviceProof.PURPOSE_BUDDY, transactionId, clockMillis())
    }

    /** Runs [block]; a 401 means the server no longer knows this device, so local credentials are dropped. */
    private suspend fun <T> authorized(block: suspend () -> T): T {
        try {
            return block()
        } catch (e: BuddyApiException) {
            if (e.statusCode == 401) {
                store.clear()
                state.value = BuddyState()
                groupReminderScheduler.cancelAll()
                throw BuddyApiException(401, e.errorCode, "Akun Tracking Grup tidak dikenali server. Aktifkan ulang.")
            }
            throw e
        }
    }

    private fun requireCredentials(): BuddyCredentials =
        store.getCredentials() ?: throw IllegalStateException("Tracking Grup belum diaktifkan.")

    private fun toState(dto: BuddyGroupsDto): BuddyState {
        val groups = dto.groups.map { it.toDomain() }
        val validGroupIds = groups.map { it.groupId }.toSet()
        val storedNotifyIds = store.getNotifyGroupIds()
        val prunedNotifyIds = storedNotifyIds.intersect(validGroupIds)
        if (prunedNotifyIds != storedNotifyIds) {
            store.saveNotifyGroupIds(prunedNotifyIds)
        }
        return BuddyState(
            profile = dto.me.toDomain(),
            groups = groups,
            notifyGroupIds = prunedNotifyIds,
            lastSyncedEpochMillis = clockMillis(),
        )
    }

    private fun BuddyProfileDto.toDomain(): BuddyProfile = BuddyProfile(
        handle = handle,
        nickname = nickname,
        supporter = supporter,
        themeId = themeId,
        friendLimit = friendLimit,
        maxOwnedGroups = maxOwnedGroups,
    )

    private fun BuddyGroupDto.toDomain(): BuddyGroup = BuddyGroup(
        groupId = groupId,
        name = name,
        ownerHandle = ownerHandle,
        seatLimit = seatLimit,
        createdAtIso = createdAt,
        members = members.map { it.toDomain() },
    )

    private fun BuddyGroupMemberDto.toDomain(): GroupMember = GroupMember(
        handle = handle,
        nickname = nickname,
        themeId = themeId,
        status = status?.status?.let { raw ->
            runCatching { FriendStatus.valueOf(raw) }.getOrDefault(FriendStatus.UNKNOWN)
        } ?: FriendStatus.UNKNOWN,
        statusDate = status?.date,
        streak = status?.streak ?: 0,
        updatedAtIso = status?.updatedAt,
    )

    private fun BuddyGroup.withSelfStatus(
        selfHandle: String,
        payload: BuddyStatusPayload,
        updatedAtIso: String,
        onlyIfUnknown: Boolean = false,
    ): BuddyGroup = copy(
        members = members.map { member ->
            val shouldUpdate = member.handle == selfHandle && (!onlyIfUnknown || member.status == FriendStatus.UNKNOWN)
            if (shouldUpdate) {
                member.copy(
                    themeId = payload.themeId,
                    status = payload.status,
                    statusDate = payload.date,
                    streak = payload.streak,
                    updatedAtIso = updatedAtIso,
                )
            } else {
                member
            }
        },
    )

    private fun publish(next: BuddyState): BuddyState {
        state.value = next
        store.saveCachedState(next)
        return next
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private object NoDeviceSigner : DeviceProofSigner {
        override fun publicPoint(): String? = null
        override fun signDer(message: ByteArray): ByteArray? = null
    }

    private object NoOpGroupReminderScheduler : GroupReminderScheduler {
        override fun syncSchedule() = Unit
        override fun scheduleNextCheck() = Unit
        override fun cancelAll() = Unit
    }
}
