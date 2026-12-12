package id.monev.widget.data.repository

import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.crypto.Ed25519LicenseVerifier
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.model.LicensePayload
import id.monev.widget.domain.repository.LicenseApiClient
import id.monev.widget.domain.repository.LicenseRenewalOutcome
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.repository.ThemePreferences
import id.monev.widget.domain.usecase.LicensePolicy
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [ThemePreferenceRepository] storing theme selections in [OfflineSnapshotStore] and
 * enforcing offline Ed25519 signature verification via [Ed25519LicenseVerifier].
 *
 * A version 2 license is also checked against this phone's key on every read, renewed through
 * [licenseApi] before it runs out, and can be moved here with the donor's recovery reference.
 */
class ThemePreferenceRepositoryImpl(
    private val snapshotStore: OfflineSnapshotStore,
    private val licenseVerifier: Ed25519LicenseVerifier,
    private val deviceSigner: DeviceProofSigner = NoDeviceSigner,
    private val licenseApi: LicenseApiClient? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ThemePreferenceRepository {

    private val licenseMutex = Mutex()

    // Reading the phone's key touches the Keystore, so no collector meets it on the main thread.
    override val preferencesFlow: Flow<ThemePreferences> = snapshotStore.themePreferencesFlow
        .map { LicensePolicy.evaluate(it, clockMillis(), deviceSigner.publicPoint()) }
        .flowOn(ioDispatcher)

    override suspend fun getPreferences(): ThemePreferences = withContext(ioDispatcher) {
        LicensePolicy.evaluate(snapshotStore.getThemePreferences(), clockMillis(), deviceSigner.publicPoint())
    }

    override suspend fun devicePublicKey(): String? = withContext(ioDispatcher) { deviceSigner.publicPoint() }

    override suspend fun selectTheme(themeId: String): Result<Unit> {
        val pack = ThemeCatalog.findById(themeId)
            ?: return Result.failure(IllegalArgumentException("Tema tidak ditemukan: $themeId"))

        return try {
            snapshotStore.updateThemePreferences { current ->
                // Judged on the evaluated copy: a lapsed license must not select a paid theme.
                if (!LicensePolicy.evaluate(current, clockMillis(), deviceSigner.publicPoint()).isUnlocked(pack)) {
                    throw IllegalStateException("Tema ${pack.name} masih terkunci.")
                }
                current.copy(activeThemeId = themeId)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun verifyAndSaveLicense(
        licenseToken: String,
        expectedUserHash: String,
    ): Result<LicensePayload> = withContext(ioDispatcher) { verifyAndSave(licenseToken, expectedUserHash) }

    /**
     * @param serverCheckedTheClock true once the server has accepted a proof stamped with this phone's clock, as it
     * does for a renewal or a move. Such a "now" is right even when an earlier one was not.
     */
    private suspend fun verifyAndSave(
        licenseToken: String,
        expectedUserHash: String,
        serverCheckedTheClock: Boolean = false,
    ): Result<LicensePayload> {
        val verified = licenseVerifier.verify(
            licenseToken = licenseToken,
            expectedUserHash = expectedUserHash,
        )
        val payload = verified.getOrElse { return Result.failure(it) }

        val ownDeviceKey = deviceSigner.publicPoint()
        val bound = payload.isDeviceBound
        // The server binds a license to the key the phone sent with its order. Any other answer means
        // this is not the phone that paid, whatever else the token says.
        if (bound && (ownDeviceKey == null || ownDeviceKey != payload.deviceKey)) {
            return Result.failure(SecurityException("Lisensi ini terikat ke perangkat lain."))
        }

        // Single supporter bundle: any verified license (even a legacy Rp5.000 or Rp25.000 one whose payload
        // lists fewer themes) unlocks every paid theme.
        val knownThemes = payload.unlockedThemes
            .filter { ThemeCatalog.findById(it) != null }
            .toSet() + ThemeCatalog.paidThemeIds
        val normalizedHash = payload.userHash.trim().lowercase()
        val now = clockMillis()

        snapshotStore.updateThemePreferences { current ->
            val mergedUnlocked = if (current.licensedUserHash.equals(normalizedHash, ignoreCase = true)) {
                current.unlockedThemeIds + knownThemes + ThemeCatalog.DEFAULT_THEME_ID
            } else {
                knownThemes + ThemeCatalog.DEFAULT_THEME_ID
            }
            val nextActive = if (current.activeThemeId in mergedUnlocked) {
                current.activeThemeId
            } else {
                ThemeCatalog.DEFAULT_THEME_ID
            }
            current.copy(
                activeThemeId = nextActive,
                unlockedThemeIds = mergedUnlocked,
                licenseToken = licenseToken.trim(),
                licensedUserHash = normalizedHash,
                licenseTransactionId = if (bound) payload.transactionId else null,
                licenseDeviceKey = if (bound) ownDeviceKey else null,
                licenseExpiresAtEpochMillis = if (bound) payload.expiresAtEpochMillis else null,
                licenseServerState = null,
                licenseLastSeenEpochMillis = when {
                    !bound -> 0L
                    // The server answers only a proof stamped within five minutes of its own clock, so this "now"
                    // replaces what was stored. A clock that once ran ahead would otherwise keep the license lapsed
                    // after every renewal, until real time caught up with the time it recorded.
                    serverCheckedTheClock -> now
                    else -> maxOf(now, current.licenseLastSeenEpochMillis)
                },
            )
        }

        return Result.success(payload)
    }

    override suspend fun renewLicenseIfDue(): Result<LicenseRenewalOutcome> = licenseMutex.withLock {
        try {
            Result.success(withContext(ioDispatcher) { renew() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun renew(): LicenseRenewalOutcome {
        val stored = snapshotStore.getThemePreferences()
        if (!stored.isDeviceBoundLicense) return LicenseRenewalOutcome.NotNeeded

        val now = clockMillis()
        val lapse = LicensePolicy.evaluate(stored, now, deviceSigner.publicPoint()).licenseLapse
        // Nothing a request can fix: the license is bound elsewhere or was withdrawn.
        if (lapse == LicenseLapse.OTHER_DEVICE || lapse == LicenseLapse.MOVED || lapse == LicenseLapse.REVOKED) {
            return LicenseRenewalOutcome.Refused(lapse)
        }
        if (!LicensePolicy.needsRenewal(stored, now)) {
            markSeen(stored, now)
            return LicenseRenewalOutcome.NotNeeded
        }

        val api = licenseApi ?: return LicenseRenewalOutcome.Unchecked(lapse)
        val transactionId = stored.licenseTransactionId
        val token = stored.licenseToken
        val userHash = stored.licensedUserHash
        if (transactionId == null || token.isNullOrBlank() || userHash.isNullOrBlank()) {
            return LicenseRenewalOutcome.Unchecked(lapse)
        }
        val proof = DeviceProof.create(
            signer = deviceSigner,
            purpose = DeviceProof.PURPOSE_REFRESH,
            reference = transactionId,
            timestampMillis = clockMillis(),
        ) ?: return LicenseRenewalOutcome.Unchecked(lapse)

        val answer = api.refreshLicense(token, proof.timestampMillis, proof.signature)
            .getOrElse { failure ->
                return when ((failure as? MonevException.ApiException)?.errorCode) {
                    "license_moved" -> LicenseRenewalOutcome.Refused(rememberServerState("moved", LicenseLapse.MOVED))
                    "license_revoked" -> LicenseRenewalOutcome.Refused(rememberServerState("revoked", LicenseLapse.REVOKED))
                    // The server checked the proof against its own clock: the phone's time is off.
                    "stale_proof" -> LicenseRenewalOutcome.Unchecked(lapse, clockIsWrong = true)
                    // Offline, rate limited or a key the server will not take: nothing is decided yet.
                    else -> LicenseRenewalOutcome.Unchecked(lapse)
                }
            }
        // The server found a version 1 license behind the token, which has nothing to renew.
        val renewedToken = answer.licenseToken ?: return LicenseRenewalOutcome.NotNeeded

        val saved = verifyAndSave(renewedToken, userHash, serverCheckedTheClock = true)
        return if (saved.isSuccess) LicenseRenewalOutcome.Renewed else LicenseRenewalOutcome.Unchecked(lapse)
    }

    override suspend fun restoreLicense(reference: String, userHash: String): Result<LicensePayload> = licenseMutex.withLock {
        try {
            Result.success(withContext(ioDispatcher) { restore(reference, userHash) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun restore(reference: String, userHash: String): LicensePayload {
        val api = licenseApi
            ?: throw UnsupportedOperationException("Pemulihan lisensi tidak tersedia.")
        val cleanReference = reference.trim()
        require(cleanReference.isNotEmpty()) { "Kode pemulihan wajib diisi." }
        val ownDeviceKey = deviceSigner.publicPoint()
            ?: throw IllegalStateException("HP ini tidak bisa membuat kunci perangkat.")
        // The server checks the proof over the reference exactly as it receives it.
        val proof = DeviceProof.create(
            signer = deviceSigner,
            purpose = DeviceProof.PURPOSE_RESTORE,
            reference = cleanReference,
            timestampMillis = clockMillis(),
        ) ?: throw IllegalStateException("HP ini tidak bisa menandatangani bukti perangkat.")

        val answer = api.restoreLicense(userHash, ownDeviceKey, cleanReference, proof.timestampMillis, proof.signature)
            .getOrThrow()
        val token = answer.licenseToken
            ?: throw MonevException.ApiException(
                statusCode = 500,
                message = "Server tidak mengirim lisensi baru.",
            )
        return verifyAndSave(token, userHash, serverCheckedTheClock = true).getOrThrow()
    }

    override suspend fun clearUnlockedThemes() {
        snapshotStore.clearThemePreferences()
    }

    /** Writes down that the server no longer honours this license, and returns what that means here. */
    private suspend fun rememberServerState(state: String, lapse: LicenseLapse): LicenseLapse {
        snapshotStore.updateThemePreferences { current ->
            if (current.isDeviceBoundLicense) current.copy(licenseServerState = state) else current
        }
        return lapse
    }

    private suspend fun markSeen(stored: ThemePreferences, now: Long) {
        // Once an hour at most: every write wakes the widget and every screen listening to the preferences.
        if (now - stored.licenseLastSeenEpochMillis < SEEN_WRITE_INTERVAL_MILLIS) return
        snapshotStore.updateThemePreferences { current ->
            if (current.isDeviceBoundLicense) {
                current.copy(licenseLastSeenEpochMillis = maxOf(now, current.licenseLastSeenEpochMillis))
            } else {
                current
            }
        }
    }

    private object NoDeviceSigner : DeviceProofSigner {
        override fun publicPoint(): String? = null
        override fun signDer(message: ByteArray): ByteArray? = null
    }

    private companion object {
        const val SEEN_WRITE_INTERVAL_MILLIS: Long = 60L * 60 * 1000
    }
}
