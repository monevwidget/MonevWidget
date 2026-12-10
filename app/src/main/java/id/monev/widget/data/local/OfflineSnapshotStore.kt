package id.monev.widget.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.repository.ThemeCatalog
import id.monev.widget.domain.repository.ThemePreferences
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.monevPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "monev_widget_preferences",
)

/**
 * Persists serialized [DashboardSnapshot] and [ThemePreferences] in Jetpack DataStore Preferences
 * so offline mode, widgets, and theme unlocks survive app restarts.
 */
class OfflineSnapshotStore(
    private val dataStore: DataStore<Preferences>,
    private val json: Json = DEFAULT_JSON,
) {
    constructor(context: Context) : this(context.applicationContext.monevPreferencesDataStore)

    private val safeDataFlow: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val snapshotFlow: Flow<DashboardSnapshot?> = safeDataFlow.map { prefs ->
        prefs[KEY_DASHBOARD_SNAPSHOT]?.let(::decodeSnapshot)
    }

    val themePreferencesFlow: Flow<ThemePreferences> = safeDataFlow.map { prefs ->
        val decoded = prefs[KEY_THEME_PREFERENCES]?.let(::decodeThemePreferences)
            ?: ThemePreferences()
        normalizeThemePreferences(decoded)
    }

    suspend fun getSnapshot(): DashboardSnapshot? = snapshotFlow.first()

    suspend fun saveSnapshot(snapshot: DashboardSnapshot) {
        val encoded = json.encodeToString(DashboardSnapshot.serializer(), snapshot)
        dataStore.edit { prefs ->
            prefs[KEY_DASHBOARD_SNAPSHOT] = encoded
        }
    }

    suspend fun clearSnapshot() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_DASHBOARD_SNAPSHOT)
        }
    }

    suspend fun getThemePreferences(): ThemePreferences = themePreferencesFlow.first()

    suspend fun updateThemePreferences(
        transform: suspend (ThemePreferences) -> ThemePreferences,
    ): ThemePreferences {
        var updated = ThemePreferences()
        dataStore.edit { prefs ->
            val current = prefs[KEY_THEME_PREFERENCES]?.let(::decodeThemePreferences)
                ?: ThemePreferences()
            val normalizedCurrent = normalizeThemePreferences(current)
            updated = normalizeThemePreferences(transform(normalizedCurrent))
            prefs[KEY_THEME_PREFERENCES] = json.encodeToString(ThemePreferences.serializer(), updated)
        }
        return updated
    }

    suspend fun clearThemePreferences() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_THEME_PREFERENCES)
        }
    }

    private fun decodeSnapshot(raw: String): DashboardSnapshot? =
        runCatching { json.decodeFromString(DashboardSnapshot.serializer(), raw) }.getOrNull()

    private fun decodeThemePreferences(raw: String): ThemePreferences? =
        runCatching { json.decodeFromString(ThemePreferences.serializer(), raw) }.getOrNull()

    private fun normalizeThemePreferences(prefs: ThemePreferences): ThemePreferences {
        // A verified license grants the whole bundle, including for preferences saved by older versions
        // that only listed the themes of the donor's original tier.
        val licensedThemes = if (prefs.isSupporter) ThemeCatalog.paidThemeIds else emptySet()
        // Ids of themes that were dropped from the app (Pixel Cat and the other three) are forgotten here.
        val stillOffered = prefs.unlockedThemeIds.filter { ThemeCatalog.findById(it) != null }
        val unlocked = stillOffered.toSet() + ThemeCatalog.DEFAULT_THEME_ID + licensedThemes
        val activeThemeId = if (prefs.activeThemeId in unlocked && ThemeCatalog.findById(prefs.activeThemeId) != null) {
            prefs.activeThemeId
        } else {
            ThemeCatalog.DEFAULT_THEME_ID
        }
        return prefs.copy(
            activeThemeId = activeThemeId,
            unlockedThemeIds = unlocked,
        )
    }

    companion object {
        private val KEY_DASHBOARD_SNAPSHOT = stringPreferencesKey("dashboard_snapshot_json")
        private val KEY_THEME_PREFERENCES = stringPreferencesKey("theme_preferences_json")

        val DEFAULT_JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
