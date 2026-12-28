package id.monev.widget.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException

/** Encrypted session credentials needed for authenticated Monev API and WAF requests. */
data class AuthSession(
    val accessToken: String,
    val cookieHeader: String,
    val userAgent: String,
    val userHash: String? = null,
)

/** Abstraction over persistent session storage so repository logic is unit-testable. */
interface SessionStore {
    fun saveSession(accessToken: String, cookieHeader: String, userAgent: String)

    fun updateAccessToken(accessToken: String)

    /**
     * Updates session token/cookie/user-agent fields without clearing [AuthSession.userHash].
     * Passing `null` leaves the corresponding field unchanged.
     */
    fun updateSessionTokens(
        accessToken: String? = null,
        cookieHeader: String? = null,
        userAgent: String? = null,
    ) {
        if (accessToken != null) {
            updateAccessToken(accessToken)
        }
    }

    fun getSession(): AuthSession?

    fun saveUserHash(userHash: String)

    fun getUserHash(): String?

    fun clear()
}

/**
 * Stores Monev access token, WAF/refresh cookies, WebView User-Agent, and participant hash
 * using Android Keystore AES256-GCM backed [EncryptedSharedPreferences].
 */
class EncryptedSessionStore(
    context: Context,
    private val prefsFileName: String = DEFAULT_PREFS_NAME,
) : SessionStore {

    private val appContext: Context = context.applicationContext
    private val lock = Any()

    private val prefs: SharedPreferences by lazy { createEncryptedPrefs() }

    override fun saveSession(accessToken: String, cookieHeader: String, userAgent: String) {
        synchronized(lock) {
            prefs.edit()
                .putString(KEY_ACCESS_TOKEN, accessToken.trim())
                .putString(KEY_COOKIE_HEADER, cookieHeader.trim())
                .putString(KEY_USER_AGENT, userAgent.trim())
                .remove(KEY_USER_HASH)
                .commit()
        }
    }

    override fun updateAccessToken(accessToken: String) {
        synchronized(lock) {
            prefs.edit()
                .putString(KEY_ACCESS_TOKEN, accessToken.trim())
                .commit()
        }
    }

    override fun updateSessionTokens(
        accessToken: String?,
        cookieHeader: String?,
        userAgent: String?,
    ) {
        synchronized(lock) {
            val editor = prefs.edit()
            var changed = false
            if (accessToken != null) {
                editor.putString(KEY_ACCESS_TOKEN, accessToken.trim())
                changed = true
            }
            if (cookieHeader != null) {
                editor.putString(KEY_COOKIE_HEADER, cookieHeader.trim())
                changed = true
            }
            if (userAgent != null) {
                editor.putString(KEY_USER_AGENT, userAgent.trim())
                changed = true
            }
            if (changed) {
                editor.commit()
            }
        }
    }

    override fun getSession(): AuthSession? {
        synchronized(lock) {
            val token = prefs.getString(KEY_ACCESS_TOKEN, null)?.trim().orEmpty()
            if (token.isEmpty()) {
                return null
            }
            val cookieHeader = prefs.getString(KEY_COOKIE_HEADER, null).orEmpty()
            val userAgent = prefs.getString(KEY_USER_AGENT, null).orEmpty()
            val userHash = prefs.getString(KEY_USER_HASH, null)?.takeIf { it.isNotBlank() }
            return AuthSession(
                accessToken = token,
                cookieHeader = cookieHeader,
                userAgent = userAgent,
                userHash = userHash,
            )
        }
    }

    override fun saveUserHash(userHash: String) {
        val normalized = userHash.trim().lowercase()
        if (normalized.isEmpty()) return
        synchronized(lock) {
            prefs.edit()
                .putString(KEY_USER_HASH, normalized)
                .commit()
        }
    }

    override fun getUserHash(): String? {
        synchronized(lock) {
            return prefs.getString(KEY_USER_HASH, null)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    override fun clear() {
        synchronized(lock) {
            prefs.edit()
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_COOKIE_HEADER)
                .remove(KEY_USER_AGENT)
                .remove(KEY_USER_HASH)
                .commit()
        }
    }

    @Suppress("DEPRECATION")
    private fun createEncryptedPrefs(): SharedPreferences {
        return createEncryptedPrefsWithRecovery(
            openPrefs = ::openEncryptedPrefs,
            deletePrefsFile = { appContext.deleteSharedPreferences(prefsFileName) },
            deleteMasterKeyAlias = ::deleteMasterKeyAlias,
        )
    }

    @Suppress("DEPRECATION")
    private fun deleteMasterKeyAlias() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER)
            keyStore.load(null)
            if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            appContext,
            prefsFileName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "monev_encrypted_session"
        private const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_COOKIE_HEADER = "cookie_header"
        private const val KEY_USER_AGENT = "user_agent"
        private const val KEY_USER_HASH = "user_hash"

        internal fun createEncryptedPrefsWithRecovery(
            openPrefs: () -> SharedPreferences,
            deletePrefsFile: () -> Unit,
            deleteMasterKeyAlias: () -> Unit,
        ): SharedPreferences {
            return try {
                openPrefs()
            } catch (firstError: Throwable) {
                if (!isRecoverableKeystoreOrPrefsError(firstError)) throw firstError
                deletePrefsFile()
                try {
                    openPrefs()
                } catch (secondError: Throwable) {
                    if (!isRecoverableKeystoreOrPrefsError(secondError)) throw secondError
                    deleteMasterKeyAlias()
                    deletePrefsFile()
                    openPrefs()
                }
            }
        }

        private fun isRecoverableKeystoreOrPrefsError(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 8) {
                if (current is GeneralSecurityException ||
                    current is IOException ||
                    current is ProviderException
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }
    }
}
