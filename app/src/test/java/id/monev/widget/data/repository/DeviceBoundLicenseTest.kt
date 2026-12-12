package id.monev.widget.data.repository

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import id.monev.widget.data.crypto.DeviceProof
import id.monev.widget.data.crypto.DeviceProofSigner
import id.monev.widget.data.crypto.LicenseTokenFixture
import id.monev.widget.data.crypto.SoftwareDeviceSigner
import id.monev.widget.data.local.InMemoryPreferencesDataStore
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.repository.LicenseApiClient
import id.monev.widget.domain.repository.LicenseIssued
import id.monev.widget.domain.repository.LicenseRenewalOutcome
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.ThemeCatalog
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What the phone does around a version 2 license: storing it, keeping it alive, accepting what the server says
 * about it, and moving it here with a recovery code. The network is scripted, the key is a plain JDK key, and
 * the clock is a variable.
 */
class DeviceBoundLicenseTest {

    private data class Refresh(val token: String, val proof: DeviceProof)

    private data class Restore(val userHash: String, val deviceKey: String, val reference: String, val proof: DeviceProof)

    /** The two license routes, answering whatever a test scripts and recording every call. */
    private class ScriptedLicenseApi : LicenseApiClient {
        val refreshes = mutableListOf<Refresh>()
        val restores = mutableListOf<Restore>()
        var refreshAnswer: (Refresh) -> Result<LicenseIssued> = { Result.failure(IllegalStateException("Not stubbed")) }
        var restoreAnswer: (Restore) -> Result<LicenseIssued> = { Result.failure(IllegalStateException("Not stubbed")) }

        override suspend fun refreshLicense(
            licenseToken: String,
            proofTimestampMillis: Long,
            proofSignature: String,
        ): Result<LicenseIssued> {
            val call = Refresh(licenseToken, DeviceProof(proofTimestampMillis, proofSignature))
            refreshes += call
            return refreshAnswer(call)
        }

        override suspend fun restoreLicense(
            userHash: String,
            deviceKey: String,
            reference: String,
            proofTimestampMillis: Long,
            proofSignature: String,
        ): Result<LicenseIssued> {
            val call = Restore(userHash, deviceKey, reference, DeviceProof(proofTimestampMillis, proofSignature))
            restores += call
            return restoreAnswer(call)
        }
    }

    /** A phone whose key cannot be read, which is what a broken Keystore looks like. */
    private object KeylessSigner : DeviceProofSigner {
        override fun publicPoint(): String? = null
        override fun signDer(message: ByteArray): ByteArray? = null
    }

    private val day = 24L * 60 * 60 * 1000

    /** 2026-12-31T00:00:00Z, the expiry on the license every test starts from. */
    private val expiry = 1_798_675_200_000L
    private val renewedExpiry = expiry + 29 * day
    private val renewedTransactionId = "a1b2c3d4-0000-4000-8000-000000000001"
    private val restoredTransactionId = "b2c3d4e5-0000-4000-8000-000000000002"

    /** Starts twenty days before the expiry: four days after the license was issued, twenty left. */
    private var now = expiry - 20 * day

    private val phone = SoftwareDeviceSigner.generate()
    private val api = ScriptedLicenseApi()
    private lateinit var dataStore: InMemoryPreferencesDataStore
    private lateinit var snapshotStore: OfflineSnapshotStore
    private lateinit var repository: ThemePreferenceRepositoryImpl

    @Before
    fun setUp() {
        dataStore = InMemoryPreferencesDataStore()
        snapshotStore = OfflineSnapshotStore(dataStore)
        repository = newRepository(signer = phone, api = api)
    }

    private fun newRepository(
        signer: DeviceProofSigner,
        api: LicenseApiClient?,
    ) = ThemePreferenceRepositoryImpl(
        snapshotStore = snapshotStore,
        licenseVerifier = LicenseTokenFixture.verifier,
        deviceSigner = signer,
        licenseApi = api,
        clockMillis = { now },
        ioDispatcher = Dispatchers.Unconfined,
    )

    private fun v2Token(
        signer: SoftwareDeviceSigner = phone,
        transactionId: String = LicenseTokenFixture.TRANSACTION_ID,
        issuedAt: String = "2026-12-01T00:00:00.000Z",
        expiresAt: String = "2026-12-31T00:00:00.000Z",
    ): String = LicenseTokenFixture.sign(
        LicenseTokenFixture.v2Json(
            deviceKey = signer.publicPoint(),
            transactionId = transactionId,
            issuedAt = issuedAt,
            expiresAt = expiresAt,
        ),
    )

    /** Puts a version 2 license on this phone the way a paid donation does. */
    private suspend fun saveBoundLicense(): String {
        val token = v2Token()
        assertTrue(repository.verifyAndSaveLicense(token, LicenseTokenFixture.USER_HASH).isSuccess)
        return token
    }

    /** Moves the clock to two days before the expiry, where a renewal is due. */
    private fun nearlyExpired() {
        now = expiry - 2 * day
    }

    @Test
    fun `version 2 license is stored with its phone, its expiry and its recovery code`() = runTest {
        saveBoundLicense()

        val stored = snapshotStore.getThemePreferences()
        assertTrue(stored.isDeviceBoundLicense)
        assertEquals(phone.publicPoint(), stored.licenseDeviceKey)
        assertEquals(expiry, stored.licenseExpiresAtEpochMillis)
        assertEquals(LicenseTokenFixture.TRANSACTION_ID, stored.licenseTransactionId)
        assertEquals(now, stored.licenseLastSeenEpochMillis)
        assertNull(stored.licenseServerState)

        val prefs = repository.getPreferences()
        assertNull(prefs.licenseLapse)
        assertTrue(prefs.isSupporter)
        assertEquals(setOf(ThemeCatalog.DEFAULT_THEME_ID) + ThemeCatalog.paidThemeIds, prefs.unlockedThemeIds)
        assertTrue(repository.selectTheme("cimol").isSuccess)
    }

    @Test
    fun `version 2 license bound to another phone is refused and unlocks nothing`() = runTest {
        val otherPhone = SoftwareDeviceSigner.generate()

        val result = repository.verifyAndSaveLicense(v2Token(signer = otherPhone), LicenseTokenFixture.USER_HASH)

        assertTrue(result.exceptionOrNull() is SecurityException)
        assertFalse(repository.getPreferences().isSupporter)
        assertNull(snapshotStore.getThemePreferences().licenseToken)
    }

    @Test
    fun `version 1 license keeps counting forever and is never renewed`() = runTest {
        val token = LicenseTokenFixture.sign(LicenseTokenFixture.v1Json())
        assertTrue(repository.verifyAndSaveLicense(token, LicenseTokenFixture.USER_HASH).isSuccess)
        now += 400 * day

        val prefs = repository.getPreferences()
        assertTrue(prefs.isSupporter)
        assertNull(prefs.licenseLapse)
        assertFalse(prefs.isDeviceBoundLicense)
        assertNull(snapshotStore.getThemePreferences().licenseTransactionId)
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
        assertTrue("nothing was sent", api.refreshes.isEmpty())
    }

    @Test
    fun `preferences written by an earlier version still hold a supporter`() = runTest {
        // Exactly what 1.0.3 wrote for a donor: none of the version 2 fields exist in it.
        val legacyJson =
            """{"activeThemeId":"moci","unlockedThemeIds":["default_cat","moci","chlowie","mbul","cimol","supri","bejo","bleki"],""" +
                """"licenseToken":"payload.sig","licensedUserHash":"${LicenseTokenFixture.USER_HASH}"}"""
        dataStore.edit { it[stringPreferencesKey("theme_preferences_json")] = legacyJson }
        now += 400 * day

        val prefs = repository.getPreferences()
        assertTrue(prefs.isSupporter)
        assertFalse(prefs.isDeviceBoundLicense)
        assertEquals("moci", prefs.activeThemeId)
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
    }

    @Test
    fun `license with more than a week left is not renewed and nothing is sent`() = runTest {
        saveBoundLicense()

        val outcome = repository.renewLicenseIfDue().getOrThrow()

        assertEquals(LicenseRenewalOutcome.NotNeeded, outcome)
        assertTrue(api.refreshes.isEmpty())
    }

    @Test
    fun `license with less than a week left is renewed with a proof over its transaction id`() = runTest {
        val oldToken = saveBoundLicense()
        nearlyExpired()
        val newToken = v2Token(
            transactionId = renewedTransactionId,
            issuedAt = "2026-12-29T00:00:00.000Z",
            expiresAt = "2027-01-29T00:00:00.000Z",
        )
        api.refreshAnswer = { Result.success(LicenseIssued(licenseToken = newToken, expiresAt = "2027-01-29T00:00:00.000Z")) }

        val outcome = repository.renewLicenseIfDue().getOrThrow()

        assertEquals(LicenseRenewalOutcome.Renewed, outcome)
        val call = api.refreshes.single()
        assertEquals(oldToken, call.token)
        assertEquals(now, call.proof.timestampMillis)
        // The proof is the only thing that could have come from this phone's private key.
        assertTrue(phone.accepts(DeviceProof.PURPOSE_REFRESH, LicenseTokenFixture.TRANSACTION_ID, call.proof))
        assertFalse(phone.accepts(DeviceProof.PURPOSE_REFRESH, renewedTransactionId, call.proof))

        val stored = snapshotStore.getThemePreferences()
        assertEquals(newToken, stored.licenseToken)
        assertEquals(renewedTransactionId, stored.licenseTransactionId)
        assertEquals(renewedExpiry, stored.licenseExpiresAtEpochMillis)
        assertTrue(repository.getPreferences().isSupporter)

        // A fresh license is left alone: the second call costs no request.
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
        assertEquals(1, api.refreshes.size)
    }

    @Test
    fun `a renewed license the server binds to another phone is not saved`() = runTest {
        val oldToken = saveBoundLicense()
        nearlyExpired()
        val elsewhere = v2Token(signer = SoftwareDeviceSigner.generate())
        api.refreshAnswer = { Result.success(LicenseIssued(licenseToken = elsewhere, expiresAt = "2027-01-29T00:00:00.000Z")) }

        val outcome = repository.renewLicenseIfDue().getOrThrow()

        assertEquals(LicenseRenewalOutcome.Unchecked(null), outcome)
        assertEquals(oldToken, snapshotStore.getThemePreferences().licenseToken)
    }

    @Test
    fun `a license the server moved is remembered and never asked for again`() = runTest {
        saveBoundLicense()
        nearlyExpired()
        api.refreshAnswer = { Result.failure(MonevException.ApiException(410, "License moved", errorCode = "license_moved")) }

        assertEquals(LicenseRenewalOutcome.Refused(LicenseLapse.MOVED), repository.renewLicenseIfDue().getOrThrow())

        assertEquals("moved", snapshotStore.getThemePreferences().licenseServerState)
        val prefs = repository.getPreferences()
        assertEquals(LicenseLapse.MOVED, prefs.licenseLapse)
        assertFalse(prefs.isSupporter)
        assertTrue(repository.selectTheme("cimol").isFailure)

        assertEquals(LicenseRenewalOutcome.Refused(LicenseLapse.MOVED), repository.renewLicenseIfDue().getOrThrow())
        assertEquals(1, api.refreshes.size)
    }

    @Test
    fun `a license the server withdrew is remembered as revoked`() = runTest {
        saveBoundLicense()
        nearlyExpired()
        api.refreshAnswer = { Result.failure(MonevException.ApiException(410, "License revoked", errorCode = "license_revoked")) }

        assertEquals(LicenseRenewalOutcome.Refused(LicenseLapse.REVOKED), repository.renewLicenseIfDue().getOrThrow())

        assertEquals("revoked", snapshotStore.getThemePreferences().licenseServerState)
        assertEquals(LicenseLapse.REVOKED, repository.getPreferences().licenseLapse)
        assertEquals(LicenseRenewalOutcome.Refused(LicenseLapse.REVOKED), repository.renewLicenseIfDue().getOrThrow())
        assertEquals(1, api.refreshes.size)
    }

    @Test
    fun `a server that cannot be reached decides nothing while the license is in date`() = runTest {
        saveBoundLicense()
        nearlyExpired()
        api.refreshAnswer = { Result.failure(IOException("offline")) }

        assertEquals(LicenseRenewalOutcome.Unchecked(null), repository.renewLicenseIfDue().getOrThrow())

        val stored = snapshotStore.getThemePreferences()
        assertNull(stored.licenseServerState)
        assertTrue(repository.getPreferences().isSupporter)
    }

    @Test
    fun `an expired license that cannot be renewed stops counting until it can be`() = runTest {
        saveBoundLicense()
        now = expiry + 1
        api.refreshAnswer = { Result.failure(IOException("offline")) }

        assertEquals(LicenseRenewalOutcome.Unchecked(LicenseLapse.EXPIRED), repository.renewLicenseIfDue().getOrThrow())

        val prefs = repository.getPreferences()
        assertEquals(LicenseLapse.EXPIRED, prefs.licenseLapse)
        assertFalse(prefs.isSupporter)
        assertTrue(repository.selectTheme("cimol").isFailure)

        // Online again: the same call brings the donor's own theme back.
        val newToken = v2Token(
            transactionId = renewedTransactionId,
            issuedAt = "2026-12-31T00:00:00.000Z",
            expiresAt = "2027-01-30T00:00:00.000Z",
        )
        api.refreshAnswer = { Result.success(LicenseIssued(licenseToken = newToken, expiresAt = "2027-01-30T00:00:00.000Z")) }
        assertEquals(LicenseRenewalOutcome.Renewed, repository.renewLicenseIfDue().getOrThrow())
        assertTrue(repository.getPreferences().isSupporter)
        assertTrue(repository.selectTheme("cimol").isSuccess)
    }

    @Test
    fun `a renewal the server accepts puts the clock right again after it ran ahead`() = runTest {
        saveBoundLicense()
        // The clock reads ten days ahead. The license still has ten days left, so nothing is renewed and only
        // the time seen is noted.
        now = expiry - 10 * day
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
        // Corrected the next day: that reads as a clock turned back.
        now = expiry - 19 * day
        assertEquals(LicenseLapse.EXPIRED, repository.getPreferences().licenseLapse)
        val newToken = v2Token(
            transactionId = renewedTransactionId,
            issuedAt = "2026-12-12T00:00:00.000Z",
            expiresAt = "2027-01-11T00:00:00.000Z",
        )
        api.refreshAnswer = { Result.success(LicenseIssued(licenseToken = newToken, expiresAt = "2027-01-11T00:00:00.000Z")) }

        assertEquals(LicenseRenewalOutcome.Renewed, repository.renewLicenseIfDue().getOrThrow())

        // The server's answer vouches for the phone's clock, so the time recorded while it was wrong is gone.
        assertEquals(now, snapshotStore.getThemePreferences().licenseLastSeenEpochMillis)
        assertTrue(repository.getPreferences().isSupporter)
        assertTrue(repository.selectTheme("cimol").isSuccess)
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
        assertEquals(1, api.refreshes.size)
    }

    @Test
    fun `a move to this phone that the server accepts puts the clock right again`() = runTest {
        saveBoundLicense()
        now = expiry - 10 * day
        assertEquals(LicenseRenewalOutcome.NotNeeded, repository.renewLicenseIfDue().getOrThrow())
        now = expiry - 19 * day
        assertEquals(LicenseLapse.EXPIRED, repository.getPreferences().licenseLapse)
        val token = v2Token(
            transactionId = restoredTransactionId,
            issuedAt = "2026-12-12T00:00:00.000Z",
            expiresAt = "2027-01-11T00:00:00.000Z",
        )
        api.restoreAnswer = { Result.success(LicenseIssued(licenseToken = token, expiresAt = "2027-01-11T00:00:00.000Z")) }

        repository.restoreLicense(LicenseTokenFixture.TRANSACTION_ID, LicenseTokenFixture.USER_HASH).getOrThrow()

        assertEquals(now, snapshotStore.getThemePreferences().licenseLastSeenEpochMillis)
        assertTrue(repository.getPreferences().isSupporter)
    }

    @Test
    fun `a proof the server calls stale means the phone's clock is off`() = runTest {
        saveBoundLicense()
        nearlyExpired()
        api.refreshAnswer = { Result.failure(MonevException.ApiException(400, "Stale proof", errorCode = "stale_proof")) }

        val outcome = repository.renewLicenseIfDue().getOrThrow()

        assertEquals(LicenseRenewalOutcome.Unchecked(null, clockIsWrong = true), outcome)
        assertTrue(repository.getPreferences().isSupporter)
    }

    @Test
    fun `a license that expires on a phone which cannot read its key is sent nowhere`() = runTest {
        saveBoundLicense()
        val keyless = newRepository(signer = KeylessSigner, api = api)
        nearlyExpired()

        assertEquals(LicenseRenewalOutcome.Unchecked(null), keyless.renewLicenseIfDue().getOrThrow())
        assertTrue(api.refreshes.isEmpty())
        assertNull(keyless.devicePublicKey())
    }

    @Test
    fun `without the license routes nothing is sent`() = runTest {
        saveBoundLicense()
        val offlineRepository = newRepository(signer = phone, api = null)
        nearlyExpired()

        assertEquals(LicenseRenewalOutcome.Unchecked(null), offlineRepository.renewLicenseIfDue().getOrThrow())
        assertTrue(offlineRepository.restoreLicense(LicenseTokenFixture.TRANSACTION_ID, LicenseTokenFixture.USER_HASH).isFailure)
        assertTrue(api.refreshes.isEmpty())
    }

    @Test
    fun `restore binds the paid license to this phone with a proof over the code`() = runTest {
        val token = v2Token(
            transactionId = restoredTransactionId,
            issuedAt = "2026-12-11T00:00:00.000Z",
            expiresAt = "2027-01-10T00:00:00.000Z",
        )
        api.restoreAnswer = { Result.success(LicenseIssued(licenseToken = token, expiresAt = "2027-01-10T00:00:00.000Z")) }

        val payload = repository.restoreLicense(
            reference = "  ${LicenseTokenFixture.TRANSACTION_ID} ",
            userHash = LicenseTokenFixture.USER_HASH,
        ).getOrThrow()

        val call = api.restores.single()
        assertEquals(LicenseTokenFixture.USER_HASH, call.userHash)
        assertEquals(phone.publicPoint(), call.deviceKey)
        // The server checks the proof over the reference as it receives it, spaces included or not.
        assertEquals(LicenseTokenFixture.TRANSACTION_ID, call.reference)
        assertEquals(now, call.proof.timestampMillis)
        assertTrue(phone.accepts(DeviceProof.PURPOSE_RESTORE, LicenseTokenFixture.TRANSACTION_ID, call.proof))
        assertFalse(phone.accepts(DeviceProof.PURPOSE_REFRESH, LicenseTokenFixture.TRANSACTION_ID, call.proof))

        assertEquals(restoredTransactionId, payload.transactionId)
        val stored = snapshotStore.getThemePreferences()
        assertEquals(token, stored.licenseToken)
        assertEquals(restoredTransactionId, stored.licenseTransactionId)
        assertEquals(phone.publicPoint(), stored.licenseDeviceKey)
        assertTrue(repository.getPreferences().isSupporter)
    }

    @Test
    fun `a license moved away earlier comes back to this phone`() = runTest {
        saveBoundLicense()
        nearlyExpired()
        api.refreshAnswer = { Result.failure(MonevException.ApiException(410, "License moved", errorCode = "license_moved")) }
        assertEquals(LicenseRenewalOutcome.Refused(LicenseLapse.MOVED), repository.renewLicenseIfDue().getOrThrow())

        val token = v2Token(
            transactionId = restoredTransactionId,
            issuedAt = "2026-12-29T00:00:00.000Z",
            expiresAt = "2027-01-28T00:00:00.000Z",
        )
        api.restoreAnswer = { Result.success(LicenseIssued(licenseToken = token, expiresAt = "2027-01-28T00:00:00.000Z")) }
        assertTrue(
            repository.restoreLicense(LicenseTokenFixture.TRANSACTION_ID, LicenseTokenFixture.USER_HASH).isSuccess,
        )

        val stored = snapshotStore.getThemePreferences()
        assertNull(stored.licenseServerState)
        assertEquals(restoredTransactionId, stored.licenseTransactionId)
        assertTrue(repository.getPreferences().isSupporter)
    }

    @Test
    fun `an unknown recovery code fails and unlocks nothing`() = runTest {
        api.restoreAnswer = { Result.failure(MonevException.ApiException(404, "Not found", errorCode = "license_not_found")) }

        val result = repository.restoreLicense("no-such-code", LicenseTokenFixture.USER_HASH)

        val failure = result.exceptionOrNull() as MonevException.ApiException
        assertEquals("license_not_found", failure.errorCode)
        assertFalse(repository.getPreferences().isSupporter)
        assertNull(snapshotStore.getThemePreferences().licenseToken)
    }

    @Test
    fun `a license the server hands back for another phone is not saved on restore`() = runTest {
        val elsewhere = v2Token(
            signer = SoftwareDeviceSigner.generate(),
            transactionId = restoredTransactionId,
            expiresAt = "2027-01-10T00:00:00.000Z",
        )
        api.restoreAnswer = { Result.success(LicenseIssued(licenseToken = elsewhere, expiresAt = "2027-01-10T00:00:00.000Z")) }

        val result = repository.restoreLicense(LicenseTokenFixture.TRANSACTION_ID, LicenseTokenFixture.USER_HASH)

        assertTrue(result.exceptionOrNull() is SecurityException)
        assertFalse(repository.getPreferences().isSupporter)
    }

    @Test
    fun `a phone which cannot sign cannot take a license over`() = runTest {
        val keyless = newRepository(signer = KeylessSigner, api = api)
        api.restoreAnswer = { Result.success(LicenseIssued(licenseToken = v2Token(), expiresAt = "2026-12-31T00:00:00.000Z")) }

        assertTrue(keyless.restoreLicense(LicenseTokenFixture.TRANSACTION_ID, LicenseTokenFixture.USER_HASH).isFailure)
        assertTrue(api.restores.isEmpty())
    }

    @Test
    fun `the flow hands out the license evaluated for this phone`() = runTest {
        saveBoundLicense()
        val otherPhone = newRepository(signer = SoftwareDeviceSigner.generate(), api = api)

        assertNull(snapshotStore.themePreferencesFlow.first().licenseLapse)
        assertEquals(LicenseLapse.OTHER_DEVICE, otherPhone.preferencesFlow.first().licenseLapse)
        assertFalse(otherPhone.preferencesFlow.first().isSupporter)
    }
}
