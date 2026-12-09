package id.monev.widget.data.repository

import id.monev.widget.data.crypto.Ed25519LicenseVerifier
import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.domain.model.LicensePayload
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.repository.ThemePreferences
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * [ThemePreferenceRepository] storing theme selections in [OfflineSnapshotStore] and
 * enforcing offline Ed25519 signature verification via [Ed25519LicenseVerifier].
 */
class ThemePreferenceRepositoryImpl(
    private val snapshotStore: OfflineSnapshotStore,
    private val licenseVerifier: Ed25519LicenseVerifier,
) : ThemePreferenceRepository {

    override val preferencesFlow: Flow<ThemePreferences> = snapshotStore.themePreferencesFlow

    override suspend fun getPreferences(): ThemePreferences = snapshotStore.getThemePreferences()

    override suspend fun selectTheme(themeId: String): Result<Unit> {
        val pack = ThemeCatalog.findById(themeId)
            ?: return Result.failure(IllegalArgumentException("Tema tidak ditemukan: $themeId"))

        return try {
            snapshotStore.updateThemePreferences { current ->
                if (!current.isUnlocked(pack)) {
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
    ): Result<LicensePayload> {
        val verified = licenseVerifier.verify(
            licenseToken = licenseToken,
            expectedUserHash = expectedUserHash,
        )
        val payload = verified.getOrElse { return Result.failure(it) }

        // Single supporter bundle: any verified license (even a legacy Rp5.000 or Rp25.000 one whose payload
        // lists fewer themes) unlocks every paid theme.
        val knownThemes = payload.unlockedThemes
            .filter { ThemeCatalog.findById(it) != null }
            .toSet() + ThemeCatalog.paidThemeIds
        val normalizedHash = payload.userHash.trim().lowercase()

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
            )
        }

        return Result.success(payload)
    }

    override suspend fun clearUnlockedThemes() {
        snapshotStore.clearThemePreferences()
    }
}
