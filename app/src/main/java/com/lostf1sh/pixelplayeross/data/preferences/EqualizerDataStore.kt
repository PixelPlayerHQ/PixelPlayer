package com.lostf1sh.pixelplayeross.data.preferences

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class EqualizerDataStore

internal val EQUALIZER_MIGRATED_FLAG = booleanPreferencesKey("_eq_store_migrated_v1")

/**
 * Keys owned by [EqualizerPreferencesRepository] that previously lived in the shared
 * `"settings"` DataStore. Keeping them in a dedicated `"equalizer_settings"` file prevents
 * frequent EQ slider/band writes from invalidating ~130 unrelated UI preference collectors
 * and vice versa.
 */
internal val EQUALIZER_DATASTORE_KEY_NAMES: Set<String> = setOf(
    "equalizer_enabled",
    "equalizer_preset",
    "equalizer_custom_bands",
    "bass_boost_strength",
    "virtualizer_strength",
    "bass_boost_enabled",
    "virtualizer_enabled",
    "loudness_enhancer_enabled",
    "loudness_enhancer_strength",
    "bass_boost_dismissed",
    "virtualizer_dismissed",
    "loudness_dismissed",
    "equalizer_view_mode",
    "is_graph_view",
    "custom_presets_json",
    "pinned_presets_json",
    EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY,
    "parametric_eq_json",
    "headphone_correction_json",
    "crossfeed_enabled",
    "crossfeed_level",
    "night_mode_enabled",
    "night_mode_preset"
)

/**
 * One-time atomic migration copying all equalizer keys from the legacy shared `"settings"`
 * DataStore into `"equalizer_settings"` and pruning them from `"settings"` once persisted.
 */
internal class EqualizerPreferencesMigration internal constructor(
    private val legacyDataStore: DataStore<Preferences>
) : DataMigration<Preferences> {

    constructor(context: Context) : this(context.applicationContext.dataStore)

    override suspend fun shouldMigrate(currentData: Preferences): Boolean {
        return currentData[EQUALIZER_MIGRATED_FLAG] != true
    }

    override suspend fun migrate(currentData: Preferences): Preferences {
        // Let read failures propagate so DataStore aborts and retries the migration rather than
        // marking it complete and letting cleanUp() delete uncopied legacy equalizer settings.
        val legacyPrefs = legacyDataStore.data.first()

        val mutable = currentData.toMutablePreferences()
        for ((key, value) in legacyPrefs.asMap()) {
            if (key.name in EQUALIZER_DATASTORE_KEY_NAMES && !mutable.contains(key)) {
                @Suppress("UNCHECKED_CAST")
                mutable[key as Preferences.Key<Any>] = value
            }
        }
        mutable[EQUALIZER_MIGRATED_FLAG] = true
        return mutable.toPreferences()
    }

    override suspend fun cleanUp() {
        runCatching {
            legacyDataStore.edit { legacy ->
                val keysToRemove = legacy.asMap().keys.filter { it.name in EQUALIZER_DATASTORE_KEY_NAMES }
                keysToRemove.forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    legacy.remove(key as Preferences.Key<Any>)
                }
            }
        }.onFailure { Timber.w(it, "Failed to prune migrated EQ keys from legacy settings DataStore") }
    }
}

val Context.equalizerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "equalizer_settings",
    produceMigrations = { context -> listOf(EqualizerPreferencesMigration(context.applicationContext)) }
)
