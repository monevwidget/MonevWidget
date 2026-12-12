package id.monev.widget.domain.repository

import id.monev.widget.domain.model.DayStatus
import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.model.LicensePayload
import id.monev.widget.domain.model.ThemePack
import id.monev.widget.domain.model.ThemeTier
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Canonical catalog of built-in free and donation-unlocked hybrid themes. */
object ThemeCatalog {
    const val DEFAULT_THEME_ID = "default_cat"

    /** The one tier offered in the app; every verified license, whatever its tier, grants the full bundle. */
    val SUPPORTER_TIER: ThemeTier = ThemeTier.KOPI_10K

    val allThemes: List<ThemePack> = listOf(
        ThemePack(
            id = DEFAULT_THEME_ID,
            name = "Kucing Magang",
            description = "Maskot default yang ceria memantau absen harianmu.",
            tier = ThemeTier.FREE,
            isUnlocked = true,
            lottieAssetName = "themes/default_cat.json",
            accentColorHex = DayStatus.APPROVED.colorHex,
        ),
        // First of the new cat set: bitmap poses (no Lottie file), see tools/mascot-pipeline.
        ThemePack(
            id = "moci",
            name = "Moci",
            description = "Kucing mochi yang manja dan maunya tidur terus, tapi selalu menunggu kamu absen.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#F29AB0",
        ),
        ThemePack(
            id = "chlowie",
            name = "Chlowie",
            description = "Kucing kaliko yang centil dan sok diva, tapi rajin dan tidak pernah lupa absen.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#9B7FE0",
        ),
        ThemePack(
            id = "mbul",
            name = "Mbul",
            description = "Kucing gembul yang santai dan suka menunda, tapi akhirnya selalu absen.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#6C8EAD",
        ),
        ThemePack(
            id = "cimol",
            name = "Cimol",
            description = "Kucing mungil yang ceria dan selalu lapar, tapi jajan baru setelah absen.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#F2A93B",
        ),
        ThemePack(
            id = "supri",
            name = "Supri",
            description = "Karyawan teladan yang rajin dan lugu, gampang panik kalau lupa absen.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#2F4B7C",
        ),
        ThemePack(
            id = "bejo",
            name = "Bejo",
            description = "Kucing hoki yang percaya diri dan suka melambai: tinggal klik absen!",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#E0A526",
        ),
        ThemePack(
            id = "bleki",
            name = "Bleki",
            description = "Kucing hitam yang sok misterius padahal penakut, jadi ayo absen cepat.",
            tier = SUPPORTER_TIER,
            isUnlocked = false,
            lottieAssetName = null,
            accentColorHex = "#4FB3A5",
        ),
    )

    fun findById(themeId: String): ThemePack? =
        allThemes.firstOrNull { it.id == themeId }

    /** Ids of every theme that needs a license. */
    val paidThemeIds: Set<String> =
        allThemes.filter { it.tier != ThemeTier.FREE }.map { it.id }.toSet()

    fun resolveWithUnlocked(unlockedThemeIds: Set<String>, isSupporter: Boolean = false): List<ThemePack> =
        allThemes.map { pack ->
            pack.copy(isUnlocked = pack.tier == ThemeTier.FREE || isSupporter || pack.id in unlockedThemeIds)
        }

    fun resolveWithUnlocked(preferences: ThemePreferences): List<ThemePack> =
        resolveWithUnlocked(preferences.unlockedThemeIds, preferences.isSupporter)
}

/** Order returned by POST /api/donate/create on the Mayar.id backend. */
@Serializable
data class DonationOrder(
    @SerialName("transaction_id") val transactionId: String,
    @SerialName("tier") val tier: String,
    @SerialName("amount") val amount: Int,
    @SerialName("currency") val currency: String = "IDR",
    @SerialName("status") val status: String = "PENDING",
    @SerialName("qris_payload") val qrisPayload: String? = null,
    @SerialName("qris_image_url") val qrisImageUrl: String? = null,
    @SerialName("payment_url") val paymentUrl: String? = null,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
enum class DonationPaymentStatus {
    PENDING,
    PAID,
    EXPIRED,
    FAILED,
}

/** Polling response returned by GET /api/donate/status?tx=<id>. */
@Serializable
data class DonationStatusResult(
    @SerialName("transaction_id") val transactionId: String,
    @SerialName("user_hash") val userHash: String? = null,
    @SerialName("tier") val tier: String,
    @SerialName("amount") val amount: Int,
    @SerialName("currency") val currency: String = "IDR",
    @SerialName("status") val status: DonationPaymentStatus,
    @SerialName("paid_at") val paidAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("unlocked_themes") val unlockedThemes: List<String>? = null,
    @SerialName("license_token") val licenseToken: String? = null,
)

/** Locally persisted theme selection and verified Ed25519 license state. */
@Serializable
data class ThemePreferences(
    val activeThemeId: String = ThemeCatalog.DEFAULT_THEME_ID,
    val unlockedThemeIds: Set<String> = setOf(ThemeCatalog.DEFAULT_THEME_ID),
    val licenseToken: String? = null,
    val licensedUserHash: String? = null,
    // The fields below belong to a version 2 license only. They are null on every license a donor already
    // holds, so the JSON written by earlier versions decodes without a migration.
    /**
     * Transaction the license was issued for. Every proof is signed over it, and it doubles as the
     * recovery code the donor quotes to move the license to another phone.
     */
    val licenseTransactionId: String? = null,
    /** Public point of the phone this license is bound to, as sent to the server. */
    val licenseDeviceKey: String? = null,
    val licenseExpiresAtEpochMillis: Long? = null,
    /** "moved" or "revoked" once the server said so; such a license is not renewed again. */
    val licenseServerState: String? = null,
    /** The latest time this license was seen in date. Kept so turning the clock back cannot stretch it. */
    val licenseLastSeenEpochMillis: Long = 0L,
    /**
     * Why the license on this phone does not count right now, or null while it does. Set on the copy the
     * repository hands out. Never stored: it is decided again on every read.
     */
    @Transient
    val licenseLapse: LicenseLapse? = null,
) {
    /** True for a version 2 license: bound to one phone and with an expiry. */
    val isDeviceBoundLicense: Boolean
        get() = licenseDeviceKey != null && licenseExpiresAtEpochMillis != null

    /**
     * True once a license passed Ed25519 verification (the token is only stored after that) and nothing
     * has lapsed it since. Derived, not persisted, so DataStore JSON written by earlier versions keeps
     * working and early donors (Rp5.000, Rp25.000) are covered without any migration.
     */
    val isSupporter: Boolean
        get() = !licenseToken.isNullOrBlank() &&
            !licensedUserHash.isNullOrBlank() &&
            licenseLapse == null

    fun isUnlocked(pack: ThemePack): Boolean =
        pack.tier == ThemeTier.FREE || isSupporter || pack.id in unlockedThemeIds
}

/** Remote Mayar.id donation API contract. */
interface DonationRepository {
    suspend fun createDonation(userHash: String, tier: ThemeTier): Result<DonationOrder>

    /**
     * As above, with the public point of the phone that pays. The server binds the license to that key.
     * A null key buys the version 1 license, which is bound to nothing.
     */
    suspend fun createDonation(userHash: String, tier: ThemeTier, deviceKey: String?): Result<DonationOrder> =
        createDonation(userHash, tier)

    suspend fun checkDonationStatus(transactionId: String): Result<DonationStatusResult>
}

/** A version 2 license as the server last wrote it. `expiresAt` is null only for a version 1 license. */
data class LicenseIssued(
    val licenseToken: String?,
    val expiresAt: String?,
)

/**
 * Remote routes that keep a version 2 license alive. Both take a fresh proof from this phone.
 * [LicenseApiClient.refreshLicense] sends `license_token`, `ts` and `sig`; `ts` is epoch milliseconds.
 */
interface LicenseApiClient {
    /** POST /api/license/refresh. [LicenseIssued.licenseToken] is null when the license turned out to be version 1. */
    suspend fun refreshLicense(
        licenseToken: String,
        proofTimestampMillis: Long,
        proofSignature: String,
    ): Result<LicenseIssued>

    /**
     * POST /api/license/restore: the paid license behind [reference] (the app's transaction id, or the
     * Mayar transaction id on the receipt), now bound to [deviceKey].
     */
    suspend fun restoreLicense(
        userHash: String,
        deviceKey: String,
        reference: String,
        proofTimestampMillis: Long,
        proofSignature: String,
    ): Result<LicenseIssued>
}

/** What came of a renewal attempt. */
sealed interface LicenseRenewalOutcome {
    /** Nothing to do: a version 1 license, or a version 2 one with plenty of time left. */
    data object NotNeeded : LicenseRenewalOutcome

    /** A fresh token is stored and the license is in date again. */
    data object Renewed : LicenseRenewalOutcome

    /** The server refused for good. [lapse] is what the license now is on this phone. */
    data class Refused(val lapse: LicenseLapse) : LicenseRenewalOutcome

    /**
     * The server could not be reached, or the phone's clock is too far off for it to check a proof.
     * [lapse] is what the license is meanwhile: null while it still counts.
     */
    data class Unchecked(val lapse: LicenseLapse?, val clockIsWrong: Boolean = false) : LicenseRenewalOutcome
}

/** Persistent store for active theme selection and Ed25519 license verification. */
interface ThemePreferenceRepository {
    /** The stored preferences with the license evaluated for this phone on every emission. */
    val preferencesFlow: Flow<ThemePreferences>

    suspend fun getPreferences(): ThemePreferences

    /** The public point of this phone's license key, or null when the phone cannot make one. */
    suspend fun devicePublicKey(): String? = null

    suspend fun selectTheme(themeId: String): Result<Unit>

    suspend fun verifyAndSaveLicense(
        licenseToken: String,
        expectedUserHash: String,
    ): Result<LicensePayload>

    /**
     * Renews the license when less than a week is left. Costs no network call while nothing is due.
     */
    suspend fun renewLicenseIfDue(): Result<LicenseRenewalOutcome> =
        Result.success(LicenseRenewalOutcome.NotNeeded)

    /** Moves a paid license to this phone. [reference] is the transaction id it was issued for. */
    suspend fun restoreLicense(reference: String, userHash: String): Result<LicensePayload> =
        Result.failure(UnsupportedOperationException("Pemulihan lisensi tidak tersedia."))

    suspend fun clearUnlockedThemes()
}
