package com.pixel.player.data.backup.history

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.preferences.orThrow
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupHistoryRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @BackupGson private val gson: Gson
) {
    companion object {
        private val BACKUP_HISTORY_KEY = stringPreferencesKey("backup_history_json")
        const val MAX_HISTORY_ENTRIES = 10
    }

    private val listType = TypeToken.getParameterized(List::class.java, BackupHistoryEntry::class.java).type

    val historyFlow: Flow<List<BackupHistoryEntry>> = dataStore.data
        .map { preferences -> preferences[BACKUP_HISTORY_KEY] }
        .distinctUntilChanged()
        .map { json ->
            if (json != null) {
                try {
                    gson.fromJson<List<BackupHistoryEntry>>(json, listType)
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
        }
        .distinctUntilChanged()

    /** Puts [entry] first, and returns the entries that no longer fit. */
    suspend fun addEntry(entry: BackupHistoryEntry): List<BackupHistoryEntry> {
        var dropped = emptyList<BackupHistoryEntry>()
        dataStore.orThrow.edit { preferences ->
            val updated = listOf(entry) + readHistory(preferences).filter { it.uri != entry.uri }
            preferences[BACKUP_HISTORY_KEY] = gson.toJson(updated.take(MAX_HISTORY_ENTRIES))
            dropped = updated.drop(MAX_HISTORY_ENTRIES)
        }
        return dropped
    }

    suspend fun removeEntry(uri: String) {
        dataStore.edit { preferences ->
            val current = readHistory(preferences)
            val updated = current.filter { it.uri != uri }
            preferences[BACKUP_HISTORY_KEY] = gson.toJson(updated)
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(BACKUP_HISTORY_KEY)
        }
    }

    private fun readHistory(preferences: Preferences): List<BackupHistoryEntry> {
        val json = preferences[BACKUP_HISTORY_KEY] ?: return emptyList()
        return try {
            gson.fromJson(json, listType)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
