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
class GlobalSettingsModuleHandler @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.GLOBAL_SETTINGS

    override suspend fun export(): String = withContext(Dispatchers.IO) {
        val entries = userPreferencesRepository.exportPreferencesForBackup()
            .filter { it.key !in EXCLUDED_KEYS }
        gson.toJson(entries)
    }

    override suspend fun countEntries(): Int = withContext(Dispatchers.IO) {
        userPreferencesRepository.exportPreferencesForBackup()
            .count { it.key !in EXCLUDED_KEYS }
    }

    /** Also holds the equalizer settings, which restoring an older backup can overwrite. */
    override suspend fun snapshot(): String = withContext(Dispatchers.IO) {
        val entries = userPreferencesRepository.exportPreferencesForBackup()
            .filter { it.key !in EXCLUDED_KEYS }
        gson.toJson(entries + equalizerPreferencesRepository.exportPreferencesForBackup(EqualizerModuleHandler.SOUND_KEYS))
    }

    override suspend fun restore(payload: String) = restore(payload, resetEqualizer = false)

    private suspend fun restore(payload: String, resetEqualizer: Boolean) = withContext(Dispatchers.IO) {
        val type = TypeToken.getParameterized(List::class.java, PreferenceBackupEntry::class.java).type
        val entries: List<PreferenceBackupEntry> = gson.fromJson(payload, type)
        val safeEntries = entries.filter { it.key !in EXCLUDED_KEYS }
        userPreferencesRepository.clearPreferencesExceptKeys(
            PlaylistsModuleHandler.PLAYLIST_KEYS +
            QuickFillModuleHandler.QUICK_FILL_KEYS +
            EqualizerModuleHandler.EQUALIZER_KEYS
        )
        if (safeEntries.isNotEmpty()) {
            userPreferencesRepository.importPreferencesFromBackup(safeEntries, clearExisting = false)
        }

        // Backups from before the equalizer had its own store keep its settings in this section.
        val equalizerEntries = entries.filter { it.key in EqualizerModuleHandler.SOUND_KEYS }
        if (equalizerEntries.isNotEmpty() || resetEqualizer) {
            equalizerPreferencesRepository.clearPreferencesByKeys(EqualizerModuleHandler.SOUND_KEYS)
            equalizerPreferencesRepository.importPreferencesFromBackup(equalizerEntries)
        }
    }

    override suspend fun rollback(snapshot: String) = restore(snapshot, resetEqualizer = true)

    companion object {
        /** Keys managed by dedicated module handlers, excluded from global settings. */
        val EXCLUDED_KEYS = PlaylistsModuleHandler.PLAYLIST_KEYS +
            QuickFillModuleHandler.QUICK_FILL_KEYS +
            EqualizerModuleHandler.EQUALIZER_KEYS
    }
}
