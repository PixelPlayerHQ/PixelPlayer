package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the user set for downloads of server songs. It belongs to this device and is not backed up. */
class DownloadPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    /** The queue stands still until the user resumes it. */
    val isPaused: Flow<Boolean> = dataStore.data.map { it[PAUSED] ?: false }.distinctUntilChanged()

    /** Id of the removable volume that new downloads are saved to, null for the internal storage. */
    val volumeId: Flow<String?> = dataStore.data.map { it[VOLUME_ID] }.distinctUntilChanged()

    suspend fun setPaused(paused: Boolean) {
        dataStore.edit { it[PAUSED] = paused }
    }

    suspend fun setVolumeId(volumeId: String?) {
        dataStore.edit { if (volumeId == null) it.remove(VOLUME_ID) else it[VOLUME_ID] = volumeId }
    }

    internal companion object {
        val PAUSED = booleanPreferencesKey("cloud_downloads_paused")
        val VOLUME_ID = stringPreferencesKey("cloud_downloads_volume_id")
    }
}
