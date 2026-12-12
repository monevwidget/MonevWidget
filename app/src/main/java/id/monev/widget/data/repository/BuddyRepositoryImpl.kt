package id.monev.widget.data.repository

import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.local.BuddyLocalStore
import id.monev.widget.data.remote.BuddyApiClient
import id.monev.widget.data.remote.BuddyCredentials
import id.monev.widget.data.remote.BuddyFriendsDto
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.repository.BuddyApiException
import id.monev.widget.domain.repository.BuddyProfile
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.Friend
import id.monev.widget.domain.repository.FriendRequest
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.usecase.BuddyInvite
import id.monev.widget.domain.usecase.BuddyStatusLogic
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
) : BuddyRepository {

    // A broken Keystore must never break construction: it only means Tracking Teman starts switched off.
    private val state = MutableStateFlow(runCatching { store.getCachedState() }.getOrNull() ?: BuddyState())

    override val stateFlow: Flow<BuddyState> = state.asStateFlow()

    override suspend fun getState(): BuddyState = state.value

    override suspend fun enable(nickname: String): Result<BuddyProfile> = runSuspendCatching {
        val cleanName = BuddyInvite.normalizeNickname(nickname)
            ?: throw IllegalArgumentException(
                "Nama panggilan 1-24 karakter: huruf, angka, spasi, titik, strip, garis bawah atau apostrof.",
            )
        val prefs = themeRepository.getPreferences()
        val registered = apiClient.register(cleanName, supportingLicense(prefs), proofFor(prefs))

        store.saveCredentials(BuddyCredentials(handle = registered.handle, secret = registered.secret))
        store.saveLastPushed(null)
        val profile = BuddyProfile(
            handle = registered.handle,
            nickname = registered.nickname,
            supporter = registered.supporter,
            friendLimit = registered.friendLimit,
        )
        publish(BuddyState(profile = profile, lastSyncedEpochMillis = clockMillis()))
        profile
    }

    override suspend fun refresh(): Result<BuddyState> = runSuspendCatching {
        val credentials = requireCredentials()
        upgradeSupporterIfNeeded(credentials)
        val dto = authorized { apiClient.friends(credentials) }
        publish(toState(dto))
    }

    override suspend fun pushStatus(snapshot: DashboardSnapshot): Result<Boolean> = runSuspendCatching {
        val credentials = store.getCredentials() ?: return@runSuspendCatching false
        val zone = MonevStatsCalculator.resolveZoneId(snapshot.profile.provinceCode)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clockMillis()), zone)
        val payload = BuddyStatusLogic.payloadFrom(snapshot, now) ?: return@runSuspendCatching false
        if (!BuddyStatusLogic.shouldPush(payload, store.getLastPushed())) return@runSuspendCatching false

        authorized { apiClient.pushStatus(credentials, payload.date, payload.status.name, payload.streak) }
        store.saveLastPushed(payload)
        true
    }

    override suspend fun sendRequest(code: String): Result<Unit> = runSuspendCatching {
        val credentials = requireCredentials()
        val handle = BuddyInvite.normalize(code)
            ?: throw IllegalArgumentException("Kode undangan tidak valid. Contoh: MN-ABCD-EFGH.")
        authorized { apiClient.requestFriend(credentials, handle) }
    }

    override suspend fun respond(fromHandle: String, accept: Boolean): Result<Unit> = runSuspendCatching {
        val credentials = requireCredentials()
        authorized { apiClient.respond(credentials, fromHandle, accept) }
    }

    override suspend fun unlink(handle: String): Result<Unit> = runSuspendCatching {
        val credentials = requireCredentials()
        authorized { apiClient.unlink(credentials, handle) }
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
    }

    private suspend fun upgradeSupporterIfNeeded(credentials: BuddyCredentials) {
        val profile = state.value.profile ?: return
        if (profile.supporter) return
        val prefs = themeRepository.getPreferences()
        val licenseToken = supportingLicense(prefs) ?: return
        // Best effort: a failure here must not block showing friends.
        runCatching { apiClient.updateProfile(credentials, licenseToken = licenseToken, proof = proofFor(prefs)) }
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
                throw BuddyApiException(401, e.errorCode, "Akun Tracking Teman tidak dikenali server. Aktifkan ulang.")
            }
            throw e
        }
    }

    private fun requireCredentials(): BuddyCredentials =
        store.getCredentials() ?: throw IllegalStateException("Tracking Teman belum diaktifkan.")

    private fun toState(dto: BuddyFriendsDto): BuddyState = BuddyState(
        profile = BuddyProfile(
            handle = dto.me.handle,
            nickname = dto.me.nickname,
            supporter = dto.me.supporter,
            friendLimit = dto.me.friendLimit,
        ),
        friends = dto.friends.map { friend ->
            Friend(
                handle = friend.handle,
                nickname = friend.nickname,
                status = friend.status?.status?.let { raw ->
                    runCatching { FriendStatus.valueOf(raw) }.getOrDefault(FriendStatus.UNKNOWN)
                } ?: FriendStatus.UNKNOWN,
                statusDate = friend.status?.date,
                streak = friend.status?.streak ?: 0,
                updatedAtIso = friend.status?.updatedAt,
            )
        },
        pending = dto.pendingIn.map { FriendRequest(fromHandle = it.from, nickname = it.nickname, atIso = it.at) },
        lastSyncedEpochMillis = clockMillis(),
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
}
