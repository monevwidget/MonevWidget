package id.monev.widget.data.local

import android.content.Context
import android.content.SharedPreferences
import id.monev.widget.domain.model.AutoInputDraft
import id.monev.widget.domain.model.AutoSubmitSettings
import id.monev.widget.domain.repository.AutoSubmitStore
import kotlinx.serialization.json.Json

/**
 * [AutoSubmitStore] in plain app-private preferences (the draft is the user's own text, not a credential).
 * Writes use `commit()` so the "attempted today" marker is on disk before a request leaves the device.
 */
class AutoSubmitPrefsStore(
    context: Context,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
) : AutoSubmitStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    override fun getSettings(): AutoSubmitSettings = synchronized(lock) { readSettings() }

    override fun updateSettings(transform: (AutoSubmitSettings) -> AutoSubmitSettings): AutoSubmitSettings =
        synchronized(lock) {
            val updated = transform(readSettings())
            prefs.edit().putString(KEY_SETTINGS, json.encodeToString(AutoSubmitSettings.serializer(), updated)).commit()
            updated
        }

    override fun getDraft(): AutoInputDraft? = synchronized(lock) {
        prefs.getString(KEY_DRAFT, null)?.let { raw ->
            runCatching { json.decodeFromString(AutoInputDraft.serializer(), raw) }.getOrNull()
        }
    }

    override fun saveDraft(draft: AutoInputDraft?) {
        synchronized(lock) {
            val editor = prefs.edit()
            if (draft == null) {
                editor.remove(KEY_DRAFT)
            } else {
                editor.putString(KEY_DRAFT, json.encodeToString(AutoInputDraft.serializer(), draft))
            }
            editor.commit()
        }
    }

    private fun readSettings(): AutoSubmitSettings =
        prefs.getString(KEY_SETTINGS, null)?.let { raw ->
            runCatching { json.decodeFromString(AutoSubmitSettings.serializer(), raw) }.getOrNull()
        } ?: AutoSubmitSettings()

    companion object {
        const val PREFS_NAME = "monev_auto_submit"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_DRAFT = "draft_json"
    }
}
