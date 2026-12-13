package id.monev.widget.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import id.monev.widget.data.remote.BuddyCredentials
import id.monev.widget.domain.repository.BuddyState
import id.monev.widget.domain.repository.FriendStatus
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.usecase.BuddyStatusPayload
import kotlinx.serialization.json.Json

/** Local persistence for Tracking Grup: credentials, last status & theme sent, cached state, and alert opt-ins. */
interface BuddyLocalStore {
    fun getCredentials(): BuddyCredentials?

    fun saveCredentials(credentials: BuddyCredentials)

    fun getLastPushed(): BuddyStatusPayload?

    fun saveLastPushed(payload: BuddyStatusPayload?)

    fun getCachedState(): BuddyState?

    fun saveCachedState(state: BuddyState)

    fun getNotifyGroupIds(): Set<String>

    fun saveNotifyGroupIds(groupIds: Set<String>)

    fun getLastGroupAlertSlot(): String?

    fun saveLastGroupAlertSlot(slot: String?)

    /** Forgets everything, used when the feature is switched off or the server no longer knows this device. */
    fun clear()
}

/** [BuddyLocalStore] backed by Keystore-encrypted preferences (the secret authenticates this device). */
class EncryptedBuddyStore(
    context: Context,
    private val prefsFileName: String = DEFAULT_PREFS_NAME,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : BuddyLocalStore {
    private val appContext: Context = context.applicationContext
    private val lock = Any()
    private val prefs: SharedPreferences by lazy { openPrefs() }

    /** Reads treat any Keystore or storage failure as "nothing stored", so this feature can never break the app. */
    private inline fun <T> readSafely(block: () -> T?): T? = try {
        synchronized(lock) { block() }
    } catch (_: Exception) {
        null
    }

    override fun getCredentials(): BuddyCredentials? = readSafely {
        val handle = prefs.getString(KEY_HANDLE, null)?.takeIf { it.isNotBlank() }
        val secret = prefs.getString(KEY_SECRET, null)?.takeIf { it.isNotBlank() }
        if (handle == null || secret == null) null else BuddyCredentials(handle = handle, secret = secret)
    }

    override fun saveCredentials(credentials: BuddyCredentials) {
        synchronized(lock) {
            prefs.edit()
                .putString(KEY_HANDLE, credentials.handle)
                .putString(KEY_SECRET, credentials.secret)
                .commit()
        }
    }

    override fun getLastPushed(): BuddyStatusPayload? = readSafely {
        val parts = prefs.getString(KEY_LAST_PUSHED, null)?.split('|')
        val status = parts?.getOrNull(1)?.let { runCatching { FriendStatus.valueOf(it) }.getOrNull() }
        val streak = parts?.getOrNull(2)?.toIntOrNull()
        val themeId = parts?.getOrNull(3)?.takeIf { it.isNotBlank() } ?: ThemeCatalog.DEFAULT_THEME_ID
        if (parts == null || parts.size !in 3..4 || status == null || streak == null) {
            null
        } else {
            BuddyStatusPayload(date = parts[0], status = status, streak = streak, themeId = themeId)
        }
    }

    override fun saveLastPushed(payload: BuddyStatusPayload?) {
        synchronized(lock) {
            val editor = prefs.edit()
            if (payload == null) {
                editor.remove(KEY_LAST_PUSHED)
            } else {
                editor.putString(
                    KEY_LAST_PUSHED,
                    "${payload.date}|${payload.status.name}|${payload.streak}|${payload.themeId}",
                )
            }
            editor.commit()
        }
    }

    override fun getCachedState(): BuddyState? = readSafely {
        prefs.getString(KEY_STATE, null)?.let { raw ->
            runCatching { json.decodeFromString(BuddyState.serializer(), raw) }.getOrNull()
        }
    }

    override fun saveCachedState(state: BuddyState) {
        synchronized(lock) {
            prefs.edit().putString(KEY_STATE, json.encodeToString(BuddyState.serializer(), state)).commit()
        }
    }

    override fun getNotifyGroupIds(): Set<String> = readSafely {
        prefs.getStringSet(KEY_NOTIFY_GROUPS, null)?.toSet()
    } ?: emptySet()

    override fun saveNotifyGroupIds(groupIds: Set<String>) {
        synchronized(lock) {
            prefs.edit().putStringSet(KEY_NOTIFY_GROUPS, groupIds.toSet()).commit()
        }
    }

    override fun getLastGroupAlertSlot(): String? = readSafely {
        prefs.getString(KEY_LAST_GROUP_ALERT_SLOT, null)?.takeIf { it.isNotBlank() }
    }

    override fun saveLastGroupAlertSlot(slot: String?) {
        synchronized(lock) {
            val editor = prefs.edit()
            if (slot.isNullOrBlank()) {
                editor.remove(KEY_LAST_GROUP_ALERT_SLOT)
            } else {
                editor.putString(KEY_LAST_GROUP_ALERT_SLOT, slot)
            }
            editor.commit()
        }
    }

    override fun clear() {
        try {
            synchronized(lock) {
                prefs.edit().clear().commit()
            }
        } catch (_: Exception) {
            // Nothing readable is left to clear when the Keystore is broken.
        }
    }

    @Suppress("DEPRECATION")
    private fun openPrefs(): SharedPreferences =
        // The master key alias is shared with the session store, so it must never be deleted from here.
        EncryptedSessionStore.createEncryptedPrefsWithRecovery(
            openPrefs = {
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext,
                    prefsFileName,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            },
            deletePrefsFile = { appContext.deleteSharedPreferences(prefsFileName) },
            deleteMasterKeyAlias = {},
        )

    companion object {
        const val DEFAULT_PREFS_NAME = "monev_buddy_store"
        private const val KEY_HANDLE = "handle"
        private const val KEY_SECRET = "secret"
        private const val KEY_LAST_PUSHED = "last_pushed"
        private const val KEY_STATE = "state_json"
        private const val KEY_NOTIFY_GROUPS = "notify_group_ids"
        private const val KEY_LAST_GROUP_ALERT_SLOT = "last_group_alert_slot"
    }
}
