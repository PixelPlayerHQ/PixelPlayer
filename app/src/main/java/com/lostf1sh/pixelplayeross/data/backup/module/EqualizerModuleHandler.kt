package com.lostf1sh.pixelplayeross.data.backup.module

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.preferences.EQUALIZER_DATASTORE_KEY_NAMES
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.PreferenceBackupEntry
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EqualizerModuleHandler @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.EQUALIZER

    override suspend fun export(): String = withContext(Dispatchers.IO) {
        val entries = equalizerPreferencesRepository.exportPreferencesForBackup(EQUALIZER_KEYS)
        gson.toJson(entries)
    }

    override suspend fun countEntries(): Int = withContext(Dispatchers.IO) {
        equalizerPreferencesRepository.exportPreferencesForBackup(EQUALIZER_KEYS).size
    }

    override suspend fun snapshot(): String = export()

    override suspend fun restore(payload: String) = withContext(Dispatchers.IO) {
        val entries = parse(payload)
        // Older backups hold only the presets here and the rest under global settings; what this
        // section does not know about must not be reset by restoring it.
        val holdsAllKeys = entries.any { it.key in SOUND_KEYS }
        replace(entries, if (holdsAllKeys) EQUALIZER_KEYS else PRESET_KEYS)
    }

    override suspend fun rollback(snapshot: String) = withContext(Dispatchers.IO) {
        replace(parse(snapshot), EQUALIZER_KEYS)
    }

    private fun parse(payload: String): List<PreferenceBackupEntry> {
        val type = TypeToken.getParameterized(List::class.java, PreferenceBackupEntry::class.java).type
        return gson.fromJson(payload, type)
    }

    private suspend fun replace(entries: List<PreferenceBackupEntry>, keysToClear: Set<String>) {
        equalizerPreferencesRepository.clearPreferencesByKeys(keysToClear)
        if (entries.isNotEmpty()) {
            equalizerPreferencesRepository.importPreferencesFromBackup(
                entries.filter { it.key in EQUALIZER_KEYS }
            )
            // Backups from older versions refer to saved presets by label.
            equalizerPreferencesRepository.migratePresetIdentifiers()
        }
    }

    companion object {
        /** Everything in the equalizer store; none of it is in the shared settings any more. */
        val EQUALIZER_KEYS = EQUALIZER_DATASTORE_KEY_NAMES

        private val PRESET_KEYS = setOf(
            "custom_presets_json",
            "pinned_presets_json",
            EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY
        )

        /** Keys that backups made before the equalizer had its own store keep in global settings. */
        val SOUND_KEYS = EQUALIZER_KEYS - PRESET_KEYS
    }
}
