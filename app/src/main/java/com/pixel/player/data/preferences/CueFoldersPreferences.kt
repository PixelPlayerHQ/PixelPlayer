package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Folders the user picked (Storage Access Framework tree URIs) where PixelPlayer looks for `.cue`
 * sheets next to audio images. CUE files are not media, so Android does not let the library scan
 * see them through MediaStore; the user has to link the folders once.
 */
@Singleton
class CueFoldersPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val foldersFlow: Flow<List<String>> = dataStore.data.map { preferences ->
        preferences[KEY].orEmpty().sorted()
    }.distinctUntilChanged()

    suspend fun folders(): List<String> = foldersFlow.first()

    suspend fun addFolder(treeUri: String) {
        dataStore.orThrow.edit { preferences ->
            preferences[KEY] = preferences[KEY].orEmpty() + treeUri
        }
    }

    suspend fun removeFolder(treeUri: String) {
        dataStore.orThrow.edit { preferences ->
            preferences[KEY] = preferences[KEY].orEmpty() - treeUri
        }
    }

    suspend fun clear() {
        dataStore.orThrow.edit { preferences ->
            preferences.remove(KEY)
        }
    }

    private companion object {
        val KEY = stringSetPreferencesKey("cue_sheet_tree_uris_v1")
    }
}
