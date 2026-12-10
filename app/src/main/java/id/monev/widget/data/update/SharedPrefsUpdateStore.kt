package id.monev.widget.data.update

import android.content.Context
import android.content.SharedPreferences
import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.UpdateStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Update settings and the last release seen, in plain preferences (nothing in them is secret). */
class SharedPrefsUpdateStore(context: Context) : UpdateStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()

    override var lastCheckedAtMillis: Long
        get() = prefs.getLong(KEY_LAST_CHECKED, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECKED, value).apply()

    override var dismissedVersion: String?
        get() = prefs.getString(KEY_DISMISSED, null)
        set(value) = prefs.edit().putString(KEY_DISMISSED, value).apply()

    override var knownRelease: AppRelease?
        get() = prefs.getString(KEY_RELEASE, null)?.let { raw ->
            runCatching { json.decodeFromString(StoredRelease.serializer(), raw).toRelease() }.getOrNull()
        }
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_RELEASE) else putString(KEY_RELEASE, json.encodeToString(StoredRelease.serializer(), StoredRelease.of(value)))
        }.apply()

    @Serializable
    private data class StoredRelease(
        val tag: String,
        val versionName: String,
        val notes: String,
        val pageUrl: String,
        val apkName: String,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val apkSha256: String? = null,
    ) {
        fun toRelease() = AppRelease(tag, versionName, notes, pageUrl, apkName, apkUrl, apkSizeBytes, apkSha256)

        companion object {
            fun of(r: AppRelease) = StoredRelease(r.tag, r.versionName, r.notes, r.pageUrl, r.apkName, r.apkUrl, r.apkSizeBytes, r.apkSha256)
        }
    }

    private companion object {
        const val PREFS_NAME = "monev_update"
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_LAST_CHECKED = "last_checked"
        const val KEY_DISMISSED = "dismissed_version"
        const val KEY_RELEASE = "known_release"
    }
}
