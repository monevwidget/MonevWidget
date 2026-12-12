package id.monev.widget.domain.usecase

import id.monev.widget.domain.model.LicenseLapse
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences

/**
 * Decides, with no network, whether the license stored on this phone still counts here.
 *
 * A version 1 license always does. A version 2 license counts only on the phone whose key it is bound to
 * and only until it expires; the phone is asked to renew once a week is left, so a donor who is online
 * at least that often never notices.
 */
object LicensePolicy {
    /** A renewal is attempted while less than this is left. */
    const val RENEW_AHEAD_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

    /**
     * How far the clock may sit behind the latest time already recorded before that counts as having been
     * turned back. A day, so a phone that drifts or changes time zone is never mistaken for one that was set back.
     */
    const val CLOCK_ROLLBACK_TOLERANCE_MILLIS: Long = 24L * 60 * 60 * 1000

    private const val STATE_MOVED = "moved"
    private const val STATE_REVOKED = "revoked"

    /**
     * The preferences every reader sees. A lapsed license loses the paid themes in this copy while what is
     * stored stays as it is, so a renewal brings the donor's own theme choice back.
     *
     * @param ownDeviceKey the public point of this phone, or null when the phone cannot read its key. A phone
     * that cannot read its key is trusted rather than punished: the check is against a copy on another phone,
     * and another phone has its own key, which is never null.
     */
    fun evaluate(stored: ThemePreferences, nowMillis: Long, ownDeviceKey: String?): ThemePreferences {
        if (!stored.isDeviceBoundLicense) return stored.copy(licenseLapse = null)
        val lapse = lapseOf(stored, nowMillis, ownDeviceKey) ?: return stored.copy(licenseLapse = null)
        val activeIsPaid = stored.activeThemeId in ThemeCatalog.paidThemeIds
        return stored.copy(
            licenseLapse = lapse,
            unlockedThemeIds = stored.unlockedThemeIds - ThemeCatalog.paidThemeIds + ThemeCatalog.DEFAULT_THEME_ID,
            activeThemeId = if (activeIsPaid) ThemeCatalog.DEFAULT_THEME_ID else stored.activeThemeId,
        )
    }

    /** True when a version 2 license should be renewed at the next chance to go online. */
    fun needsRenewal(stored: ThemePreferences, nowMillis: Long): Boolean {
        if (!stored.isDeviceBoundLicense || stored.licenseServerState != null) return false
        val effectiveNow = maxOf(nowMillis, stored.licenseLastSeenEpochMillis)
        val expiresAt = stored.licenseExpiresAtEpochMillis ?: return true
        return effectiveNow + RENEW_AHEAD_MILLIS >= expiresAt || clockWasTurnedBack(stored, nowMillis)
    }

    private fun lapseOf(stored: ThemePreferences, nowMillis: Long, ownDeviceKey: String?): LicenseLapse? {
        val serverLapse = when (stored.licenseServerState) {
            STATE_REVOKED -> LicenseLapse.REVOKED
            STATE_MOVED -> LicenseLapse.MOVED
            else -> null
        }
        if (serverLapse != null) return serverLapse
        if (ownDeviceKey != null && ownDeviceKey != stored.licenseDeviceKey) return LicenseLapse.OTHER_DEVICE
        // Offline there is no clock but the phone's own. The newest time ever seen is kept so that turning
        // the clock back cannot stretch a license, only shorten the wait until it must be renewed online.
        if (clockWasTurnedBack(stored, nowMillis)) return LicenseLapse.EXPIRED
        val expiresAt = stored.licenseExpiresAtEpochMillis ?: return LicenseLapse.EXPIRED
        return if (maxOf(nowMillis, stored.licenseLastSeenEpochMillis) >= expiresAt) LicenseLapse.EXPIRED else null
    }

    private fun clockWasTurnedBack(stored: ThemePreferences, nowMillis: Long): Boolean =
        nowMillis + CLOCK_ROLLBACK_TOLERANCE_MILLIS < stored.licenseLastSeenEpochMillis
}
