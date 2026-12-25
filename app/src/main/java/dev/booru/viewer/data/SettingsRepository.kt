package dev.booru.viewer.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.PRESET_SOURCES
import dev.booru.viewer.domain.Quality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException

data class Settings(
    val nsfwEnabled: Boolean = false,
    val sourceId: String = PRESET_SOURCES.first().id,
    val quality: Quality = Quality.MEDIUM,
    val memoryCacheMb: Int = 96,
    val diskCacheMb: Int = 256,
    val originalsCacheMb: Int = 512,
    val customSources: List<BooruSource> = emptyList(),
    /** API keys entered for preset sites, by source id. */
    val sourceParams: Map<String, String> = emptyMap(),
) {
    val sources: List<BooruSource>
        get() = PRESET_SOURCES.map { it.copy(extraParams = sourceParams[it.id].orEmpty()) } + customSources

    /** An adult-only choice falls back to the default while NSFW is off, and returns when it is on. */
    val source: BooruSource
        get() = sources.firstOrNull { it.id == sourceId && (nsfwEnabled || !it.nsfwOnly) } ?: sources.first()
}

private val Context.dataStore by preferencesDataStore("settings")

private val NSFW = booleanPreferencesKey("nsfw_enabled")
private val SOURCE = stringPreferencesKey("source_id")
private val QUALITY = stringPreferencesKey("quality")
private val MEMORY = intPreferencesKey("memory_cache_mb")
private val DISK = intPreferencesKey("disk_cache_mb")
private val ORIGINALS = intPreferencesKey("originals_cache_mb")
private val CUSTOM = stringPreferencesKey("custom_sources")
private val PARAMS = stringPreferencesKey("source_params")

class SettingsRepository(private val context: Context) {
    /** An unreadable file falls back to the defaults, which are SFW. */
    val settings: Flow<Settings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)

    suspend fun update(change: (Settings) -> Settings) {
        context.dataStore.edit { prefs ->
            val next = change(read(prefs))
            prefs[NSFW] = next.nsfwEnabled
            prefs[SOURCE] = next.sourceId
            prefs[QUALITY] = next.quality.name
            prefs[MEMORY] = next.memoryCacheMb
            prefs[DISK] = next.diskCacheMb
            prefs[ORIGINALS] = next.originalsCacheMb
            prefs[CUSTOM] = Json.encodeToString(next.customSources)
            prefs[PARAMS] = Json.encodeToString(next.sourceParams)
        }
    }

    private fun read(prefs: Preferences): Settings {
        val defaults = Settings()
        return Settings(
            nsfwEnabled = prefs[NSFW] ?: false,
            sourceId = prefs[SOURCE] ?: defaults.sourceId,
            quality = Quality.entries.firstOrNull { it.name == prefs[QUALITY] } ?: defaults.quality,
            memoryCacheMb = prefs[MEMORY] ?: defaults.memoryCacheMb,
            diskCacheMb = prefs[DISK] ?: defaults.diskCacheMb,
            originalsCacheMb = prefs[ORIGINALS] ?: defaults.originalsCacheMb,
            customSources = prefs[CUSTOM]
                ?.let { runCatching { Json.decodeFromString<List<BooruSource>>(it) }.getOrNull() }.orEmpty(),
            sourceParams = prefs[PARAMS]
                ?.let { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty(),
        )
    }
}
