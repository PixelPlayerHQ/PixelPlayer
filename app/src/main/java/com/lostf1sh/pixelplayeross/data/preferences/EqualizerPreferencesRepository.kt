package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.lostf1sh.pixelplayeross.data.equalizer.CrossfeedLevel
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import com.lostf1sh.pixelplayeross.data.equalizer.HeadphoneCorrection
import com.lostf1sh.pixelplayeross.data.equalizer.NightModePreset
import com.lostf1sh.pixelplayeross.data.equalizer.ParametricEq
import com.lostf1sh.pixelplayeross.data.equalizer.PlaylistEqAssignments
import timber.log.Timber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EqualizerPreferencesRepository @Inject constructor(
    @EqualizerDataStore private val dataStore: DataStore<Preferences>,
    private val json: Json
) {
    private object Keys {
        val EQUALIZER_ENABLED = booleanPreferencesKey("equalizer_enabled")
        val EQUALIZER_PRESET = stringPreferencesKey("equalizer_preset")
        val EQUALIZER_CUSTOM_BANDS = stringPreferencesKey("equalizer_custom_bands")
        val BASS_BOOST_STRENGTH = intPreferencesKey("bass_boost_strength")
        val VIRTUALIZER_STRENGTH = intPreferencesKey("virtualizer_strength")
        val BASS_BOOST_ENABLED = booleanPreferencesKey("bass_boost_enabled")
        val VIRTUALIZER_ENABLED = booleanPreferencesKey("virtualizer_enabled")
        val LOUDNESS_ENHANCER_ENABLED = booleanPreferencesKey("loudness_enhancer_enabled")
        val LOUDNESS_ENHANCER_STRENGTH = intPreferencesKey("loudness_enhancer_strength")
        val BASS_BOOST_DISMISSED = booleanPreferencesKey("bass_boost_dismissed")
        val VIRTUALIZER_DISMISSED = booleanPreferencesKey("virtualizer_dismissed")
        val LOUDNESS_DISMISSED = booleanPreferencesKey("loudness_dismissed")
        val VIEW_MODE = stringPreferencesKey("equalizer_view_mode")
        val CUSTOM_PRESETS = stringPreferencesKey("custom_presets_json")
        val PINNED_PRESETS = stringPreferencesKey("pinned_presets_json")
        val PLAYLIST_EQ_PRESETS = stringPreferencesKey(PLAYLIST_EQ_PRESETS_KEY)
        val PARAMETRIC_EQ = stringPreferencesKey("parametric_eq_json")
        val HEADPHONE_CORRECTION = stringPreferencesKey("headphone_correction_json")
        val CROSSFEED_ENABLED = booleanPreferencesKey("crossfeed_enabled")
        val CROSSFEED_LEVEL = stringPreferencesKey("crossfeed_level")
        val NIGHT_MODE_ENABLED = booleanPreferencesKey("night_mode_enabled")
        val NIGHT_MODE_PRESET = stringPreferencesKey("night_mode_preset")
    }

    companion object {
        /** Playlist id to assigned preset id, as JSON. */
        const val PLAYLIST_EQ_PRESETS_KEY = "playlist_eq_presets_json"
    }

    val equalizerViewModeFlow: Flow<UserPreferencesRepository.EqualizerViewMode> = dataStore.data.map { preferences ->
        val modeString = preferences[Keys.VIEW_MODE]
        if (modeString != null) {
            try {
                UserPreferencesRepository.EqualizerViewMode.valueOf(modeString)
            } catch (_: Exception) {
                UserPreferencesRepository.EqualizerViewMode.SLIDERS
            }
        } else {
            val isGraph = preferences[booleanPreferencesKey("is_graph_view")] ?: false
            if (isGraph) UserPreferencesRepository.EqualizerViewMode.GRAPH else UserPreferencesRepository.EqualizerViewMode.SLIDERS
        }
    }.distinctUntilChanged()

    val equalizerEnabledFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.EQUALIZER_ENABLED] ?: false
    }.distinctUntilChanged()

    val equalizerPresetFlow: Flow<String> = dataStore.data.map { preferences ->
        preferences[Keys.EQUALIZER_PRESET] ?: "flat"
    }.distinctUntilChanged()

    val equalizerCustomBandsFlow: Flow<List<Int>> = dataStore.data
        .map { it[Keys.EQUALIZER_CUSTOM_BANDS] }
        .distinctUntilChanged()
        .map { stored ->
            if (stored != null) {
                try {
                    val decoded = json.decodeFromString<List<Int>>(stored)
                    when {
                        decoded.size >= 10 -> decoded.take(10)
                        decoded.isEmpty() -> List(10) { 0 }
                        else -> decoded + List(10 - decoded.size) { 0 }
                    }
                } catch (_: Exception) {
                    List(10) { 0 }
                }
            } else {
                List(10) { 0 }
            }
        }
        .distinctUntilChanged()

    val bassBoostStrengthFlow: Flow<Int> = dataStore.data.map { preferences ->
        preferences[Keys.BASS_BOOST_STRENGTH] ?: 0
    }.distinctUntilChanged()

    val virtualizerStrengthFlow: Flow<Int> = dataStore.data.map { preferences ->
        preferences[Keys.VIRTUALIZER_STRENGTH] ?: 0
    }.distinctUntilChanged()

    val bassBoostEnabledFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.BASS_BOOST_ENABLED] ?: false
    }.distinctUntilChanged()

    val virtualizerEnabledFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.VIRTUALIZER_ENABLED] ?: false
    }.distinctUntilChanged()

    val loudnessEnhancerEnabledFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.LOUDNESS_ENHANCER_ENABLED] ?: false
    }.distinctUntilChanged()

    val loudnessEnhancerStrengthFlow: Flow<Int> = dataStore.data.map { preferences ->
        (preferences[Keys.LOUDNESS_ENHANCER_STRENGTH] ?: 0).coerceIn(0, 1000)
    }.distinctUntilChanged()

    val bassBoostDismissedFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.BASS_BOOST_DISMISSED] ?: false
    }.distinctUntilChanged()

    val virtualizerDismissedFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.VIRTUALIZER_DISMISSED] ?: false
    }.distinctUntilChanged()

    val loudnessDismissedFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[Keys.LOUDNESS_DISMISSED] ?: false
    }.distinctUntilChanged()

    val customPresetsFlow: Flow<List<EqualizerPreset>> = dataStore.data
        .map { it[Keys.CUSTOM_PRESETS] }
        .distinctUntilChanged()
        .map(::decodeCustomPresetsRaw)
        .distinctUntilChanged()

    /** Playlist preset assignments with the saved presets they resolve against, from one revision. */
    val playlistEqAssignmentsFlow: Flow<PlaylistEqAssignments> = dataStore.data
        .map { preferences -> preferences[Keys.PLAYLIST_EQ_PRESETS] to preferences[Keys.CUSTOM_PRESETS] }
        .distinctUntilChanged()
        .map { (playlistRaw, customRaw) ->
            PlaylistEqAssignments(decodePlaylistEqPresetsRaw(playlistRaw), decodeCustomPresetsRaw(customRaw))
        }
        .distinctUntilChanged()

    val parametricEqFlow: Flow<ParametricEq> = dataStore.data
        .map { it[Keys.PARAMETRIC_EQ] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { decodeOrNull<ParametricEq>(it, "parametric EQ") }?.sanitized()
                ?: ParametricEq()
        }
        .distinctUntilChanged()

    val headphoneCorrectionFlow: Flow<HeadphoneCorrection> = dataStore.data
        .map { it[Keys.HEADPHONE_CORRECTION] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { decodeOrNull<HeadphoneCorrection>(it, "headphone correction") }
                ?.sanitized()
                ?: HeadphoneCorrection()
        }
        .distinctUntilChanged()

    val crossfeedEnabledFlow: Flow<Boolean> = dataStore.data
        .map { it[Keys.CROSSFEED_ENABLED] ?: false }
        .distinctUntilChanged()

    val crossfeedLevelFlow: Flow<CrossfeedLevel> = dataStore.data
        .map { CrossfeedLevel.fromStorageKey(it[Keys.CROSSFEED_LEVEL]) }
        .distinctUntilChanged()

    val nightModeEnabledFlow: Flow<Boolean> = dataStore.data
        .map { it[Keys.NIGHT_MODE_ENABLED] ?: false }
        .distinctUntilChanged()

    val nightModePresetFlow: Flow<NightModePreset> = dataStore.data
        .map { NightModePreset.fromStorageKey(it[Keys.NIGHT_MODE_PRESET]) }
        .distinctUntilChanged()

    suspend fun setParametricEq(eq: ParametricEq) =
        dataStore.edit { it[Keys.PARAMETRIC_EQ] = json.encodeToString(eq.sanitized()) }

    suspend fun setHeadphoneCorrection(correction: HeadphoneCorrection) =
        dataStore.edit { it[Keys.HEADPHONE_CORRECTION] = json.encodeToString(correction.sanitized()) }

    suspend fun setCrossfeed(enabled: Boolean, level: CrossfeedLevel) =
        dataStore.edit {
            it[Keys.CROSSFEED_ENABLED] = enabled
            it[Keys.CROSSFEED_LEVEL] = level.storageKey
        }

    suspend fun setNightMode(enabled: Boolean, preset: NightModePreset) =
        dataStore.edit {
            it[Keys.NIGHT_MODE_ENABLED] = enabled
            it[Keys.NIGHT_MODE_PRESET] = preset.storageKey
        }

    private inline fun <reified T> decodeOrNull(stored: String, what: String): T? =
        runCatching { json.decodeFromString<T>(stored) }
            .onFailure { Timber.w(it, "Ignoring unreadable stored $what") }
            .getOrNull()

    private fun decodeCustomPresets(preferences: Preferences): List<EqualizerPreset> =
        decodeCustomPresetsRaw(preferences[Keys.CUSTOM_PRESETS])

    private fun decodeCustomPresetsRaw(jsonString: String?): List<EqualizerPreset> {
        if (jsonString == null) return emptyList()
        return try {
            json.decodeFromString<List<EqualizerPreset>>(jsonString)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun decodePlaylistEqPresets(preferences: Preferences): Map<String, String> =
        decodePlaylistEqPresetsRaw(preferences[Keys.PLAYLIST_EQ_PRESETS])

    private fun decodePlaylistEqPresetsRaw(jsonString: String?): Map<String, String> {
        if (jsonString == null) return emptyMap()
        return try {
            json.decodeFromString<Map<String, String>>(jsonString)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    // Read-modify-write inside the caller's edit so concurrent updates cannot drop each other.
    private fun MutablePreferences.editPlaylistEqPresets(
        transform: (Map<String, String>) -> Map<String, String>
    ) {
        val current = decodePlaylistEqPresets(this)
        val updated = transform(current)
        if (updated == current) return
        if (updated.isEmpty()) {
            remove(Keys.PLAYLIST_EQ_PRESETS)
        } else {
            this[Keys.PLAYLIST_EQ_PRESETS] = json.encodeToString(updated)
        }
    }

    /** Sets (or with null clears) the preset that plays instead of the user's curve in [playlistId]. */
    suspend fun setPlaylistEqPreset(playlistId: String, presetName: String?) {
        dataStore.edit { preferences ->
            preferences.editPlaylistEqPresets { presets ->
                if (presetName == null) presets - playlistId else presets + (playlistId to presetName)
            }
        }
    }

    val pinnedPresetsFlow: Flow<List<String>> = dataStore.data
        .map { it[Keys.PINNED_PRESETS] }
        .distinctUntilChanged()
        .map { jsonString ->
            decodePinnedPresetsRaw(jsonString) ?: EqualizerPreset.ALL_PRESETS.map { it.name }
        }
        .distinctUntilChanged()

    /** Stored pinned preset ids; null when unset or unreadable, which means the built-in defaults. */
    private fun decodePinnedPresets(preferences: Preferences): List<String>? =
        decodePinnedPresetsRaw(preferences[Keys.PINNED_PRESETS])

    private fun decodePinnedPresetsRaw(jsonString: String?): List<String>? {
        if (jsonString == null) return null
        return try {
            json.decodeFromString<List<String>>(jsonString)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Older versions used a saved preset's label as its id. Gives those presets a stable
     * [EqualizerPreset.SAVED_ID_PREFIX] id and rewrites the active preset, pinned presets and
     * playlist assignments in the same transaction. Migrated presets are left alone, so this is
     * safe on every start and after restoring a backup made by an older version.
     */
    suspend fun migratePresetIdentifiers() {
        dataStore.edit { preferences ->
            val presets = decodeCustomPresets(preferences)
            val ids = presets
                .filterNot { it.name.startsWith(EqualizerPreset.SAVED_ID_PREFIX) }
                .associate { it.name to EqualizerPreset.legacySavedId(it.name) }
            if (ids.isEmpty()) return@edit

            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(
                presets.map { it.copy(name = ids[it.name] ?: it.name) }.distinctBy { it.name }
            )
            // An active "custom" is the unsaved curve, never a saved preset with that label.
            preferences[Keys.EQUALIZER_PRESET]
                ?.takeIf { it != "custom" }
                ?.let(ids::get)
                ?.let { preferences[Keys.EQUALIZER_PRESET] = it }
            decodePinnedPresets(preferences)?.let { pinned ->
                preferences[Keys.PINNED_PRESETS] = json.encodeToString(pinned.map { ids[it] ?: it }.distinct())
            }
            preferences.editPlaylistEqPresets { assignments ->
                assignments.mapValues { (_, presetId) -> ids[presetId] ?: presetId }
            }
        }
    }

    suspend fun setEqualizerViewMode(mode: UserPreferencesRepository.EqualizerViewMode) =
        dataStore.edit { preferences ->
            preferences[Keys.VIEW_MODE] = mode.name
        }

    suspend fun setEqualizerEnabled(enabled: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.EQUALIZER_ENABLED] = enabled
        }

    suspend fun setEqualizerPreset(preset: String) =
        dataStore.edit { preferences ->
            preferences[Keys.EQUALIZER_PRESET] = preset
        }

    suspend fun setEqualizerCustomBands(bands: List<Int>) =
        dataStore.edit { preferences ->
            val normalized = when {
                bands.size >= 10 -> bands.take(10)
                bands.isEmpty() -> List(10) { 0 }
                else -> bands + List(10 - bands.size) { 0 }
            }
            preferences[Keys.EQUALIZER_CUSTOM_BANDS] = json.encodeToString(normalized)
        }

    suspend fun setBassBoostStrength(strength: Int) =
        dataStore.edit { preferences ->
            preferences[Keys.BASS_BOOST_STRENGTH] = strength.coerceIn(0, 1000)
        }

    suspend fun setVirtualizerStrength(strength: Int) =
        dataStore.edit { preferences ->
            preferences[Keys.VIRTUALIZER_STRENGTH] = strength.coerceIn(0, 1000)
        }

    suspend fun setBassBoostEnabled(enabled: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.BASS_BOOST_ENABLED] = enabled
        }

    suspend fun setVirtualizerEnabled(enabled: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.VIRTUALIZER_ENABLED] = enabled
        }

    suspend fun setLoudnessEnhancerEnabled(enabled: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.LOUDNESS_ENHANCER_ENABLED] = enabled
        }

    suspend fun setLoudnessEnhancerStrength(strength: Int) =
        dataStore.edit { preferences ->
            preferences[Keys.LOUDNESS_ENHANCER_STRENGTH] = strength.coerceIn(0, 1000)
        }

    suspend fun setBassBoostDismissed(dismissed: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.BASS_BOOST_DISMISSED] = dismissed
        }

    suspend fun setVirtualizerDismissed(dismissed: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.VIRTUALIZER_DISMISSED] = dismissed
        }

    suspend fun setLoudnessDismissed(dismissed: Boolean) =
        dataStore.edit { preferences ->
            preferences[Keys.LOUDNESS_DISMISSED] = dismissed
        }

    suspend fun setPinnedPresets(presetNames: List<String>) =
        dataStore.edit { preferences ->
            preferences[Keys.PINNED_PRESETS] = json.encodeToString(presetNames)
        }

    /**
     * Adds [preset] without replacing another one.
     *
     * @throws IllegalArgumentException when its label is blank or another saved preset already
     * uses its id or label (ignoring case).
     */
    suspend fun saveCustomPreset(preset: EqualizerPreset) {
        dataStore.edit { preferences ->
            val current = decodeCustomPresets(preferences)
            val label = preset.displayName.trim()
            require(label.isNotEmpty()) { "Preset name is blank" }
            require(current.none { it.name == preset.name }) { "Preset id ${preset.name} already exists" }
            require(!EqualizerPreset.isLabelTaken(current, label)) { "A preset named $label already exists" }
            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(current + preset.copy(displayName = label))
        }
    }

    /**
     * Atomically saves [preset], pins it, optionally flushes [customDraft], and activates it in a
     * single DataStore edit so observers never see a half-applied intermediate state.
     *
     * @throws IllegalArgumentException when its label is blank or another saved preset already
     * uses its id or label (ignoring case).
     */
    suspend fun savePinAndActivateCustomPreset(
        preset: EqualizerPreset,
        customDraft: List<Int>? = null
    ) {
        dataStore.edit { preferences ->
            val current = decodeCustomPresets(preferences)
            val label = preset.displayName.trim()
            require(label.isNotEmpty()) { "Preset name is blank" }
            require(current.none { it.name == preset.name }) { "Preset id ${preset.name} already exists" }
            require(!EqualizerPreset.isLabelTaken(current, label)) { "A preset named $label already exists" }
            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(current + preset.copy(displayName = label))
            val pinned = decodePinnedPresets(preferences) ?: EqualizerPreset.ALL_PRESETS.map { it.name }
            if (preset.name !in pinned) {
                preferences[Keys.PINNED_PRESETS] = json.encodeToString(pinned + preset.name)
            }
            customDraft?.let { bands ->
                val normalized = when {
                    bands.size >= 10 -> bands.take(10)
                    bands.isEmpty() -> List(10) { 0 }
                    else -> bands + List(10 - bands.size) { 0 }
                }
                preferences[Keys.EQUALIZER_CUSTOM_BANDS] = json.encodeToString(normalized)
            }
            preferences[Keys.EQUALIZER_PRESET] = preset.name
        }
    }

    /** Deletes a saved preset with its pins and playlist assignments. */
    suspend fun deleteCustomPreset(presetId: String) {
        dataStore.edit { preferences ->
            val current = decodeCustomPresets(preferences).filter { it.name != presetId }
            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(current)
            preferences.editPlaylistEqPresets { presets -> presets.filterValues { it != presetId } }
            decodePinnedPresets(preferences)?.takeIf { presetId in it }?.let { pinned ->
                preferences[Keys.PINNED_PRESETS] = json.encodeToString(pinned - presetId)
            }
        }
    }

    /**
     * Changes only the label: the id, and so every reference to the preset, stays the same.
     *
     * @throws IllegalArgumentException when [newLabel] is blank or another saved preset uses it.
     */
    suspend fun renameCustomPreset(presetId: String, newLabel: String) {
        dataStore.edit { preferences ->
            val current = decodeCustomPresets(preferences)
            val label = newLabel.trim()
            require(label.isNotEmpty()) { "Preset name is blank" }
            require(!EqualizerPreset.isLabelTaken(current, label, exceptId = presetId)) {
                "A preset named $label already exists"
            }
            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(
                current.map { if (it.name == presetId) it.copy(displayName = label) else it }
            )
        }
    }

    suspend fun updateCustomPresetBands(presetId: String, bandLevels: List<Int>) {
        dataStore.edit { preferences ->
            val current = decodeCustomPresets(preferences)
            if (current.none { it.name == presetId }) return@edit
            preferences[Keys.CUSTOM_PRESETS] = json.encodeToString(
                current.map { if (it.name == presetId) it.copy(bandLevels = bandLevels) else it }
            )
        }
    }

    suspend fun exportPreferencesForBackup(keyNames: Set<String>? = null): List<PreferenceBackupEntry> {
        val snapshot = dataStore.data.first().asMap()
        return snapshot.mapNotNull { (key, value) ->
            val keyName = key.name
            if (keyName == EQUALIZER_MIGRATED_FLAG.name) return@mapNotNull null
            if (keyNames != null && keyName !in keyNames) return@mapNotNull null
            when (value) {
                is String -> PreferenceBackupEntry(key = keyName, type = "string", stringValue = value)
                is Int -> PreferenceBackupEntry(key = keyName, type = "int", intValue = value)
                is Long -> PreferenceBackupEntry(key = keyName, type = "long", longValue = value)
                is Boolean -> PreferenceBackupEntry(key = keyName, type = "boolean", booleanValue = value)
                is Float -> PreferenceBackupEntry(key = keyName, type = "float", floatValue = value)
                is Double -> PreferenceBackupEntry(key = keyName, type = "double", doubleValue = value)
                is Set<*> -> PreferenceBackupEntry(
                    key = keyName,
                    type = "string_set",
                    stringSetValue = value.filterIsInstance<String>().toSet()
                )
                else -> null
            }
        }
    }

    suspend fun clearPreferencesByKeys(keyNames: Set<String>) {
        if (keyNames.isEmpty()) return
        dataStore.edit { preferences ->
            preferences.asMap().keys
                .filter { it.name in keyNames }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    preferences.remove(key as Preferences.Key<Any>)
                }
        }
    }

    suspend fun importPreferencesFromBackup(entries: List<PreferenceBackupEntry>) {
        if (entries.isEmpty()) return
        dataStore.edit { preferences ->
            entries.forEach { entry ->
                if (entry.key == EQUALIZER_MIGRATED_FLAG.name) return@forEach
                when (entry.type) {
                    "string" -> entry.stringValue?.let { preferences[stringPreferencesKey(entry.key)] = it }
                    "int" -> (entry.intValue ?: entry.doubleValue?.toInt() ?: entry.longValue?.toInt())
                        ?.let { preferences[intPreferencesKey(entry.key)] = it }
                    "long" -> (entry.longValue ?: entry.doubleValue?.toLong() ?: entry.intValue?.toLong())
                        ?.let { preferences[longPreferencesKey(entry.key)] = it }
                    "boolean" -> entry.booleanValue?.let { preferences[booleanPreferencesKey(entry.key)] = it }
                    "float" -> (entry.floatValue ?: entry.doubleValue?.toFloat())
                        ?.let { preferences[floatPreferencesKey(entry.key)] = it }
                    "double" -> (entry.doubleValue ?: entry.floatValue?.toDouble())
                        ?.let { preferences[doublePreferencesKey(entry.key)] = it }
                    "string_set" -> entry.stringSetValue?.let { preferences[stringSetPreferencesKey(entry.key)] = it }
                }
            }
        }
    }
}
