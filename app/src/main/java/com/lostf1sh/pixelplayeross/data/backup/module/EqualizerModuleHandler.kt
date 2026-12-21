package com.lostf1sh.pixelplayeross.data.backup.module

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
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
        val type = TypeToken.getParameterized(List::class.java, PreferenceBackupEntry::class.java).type
        val entries: List<PreferenceBackupEntry> = gson.fromJson(payload, type)
        equalizerPreferencesRepository.clearPreferencesByKeys(EQUALIZER_KEYS)
        if (entries.isNotEmpty()) {
            equalizerPreferencesRepository.importPreferencesFromBackup(
                entries.filter { it.key in EQUALIZER_KEYS }
            )
            // Backups from older versions refer to saved presets by label.
            equalizerPreferencesRepository.migratePresetIdentifiers()
        }
    }

    override suspend fun rollback(snapshot: String) = restore(snapshot)

    companion object {
        val EQUALIZER_KEYS = setOf(
            "custom_presets_json",
            "pinned_presets_json",
            EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY
        )
    }
}
