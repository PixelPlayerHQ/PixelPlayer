package com.pixel.player.data.offline

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.pixel.player.data.preferences.DownloadPreferencesRepository
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow

/** The preferences and volumes of a device; a volume in [volumes] is connected. */
internal class DownloadTestStorage(private val filesDir: () -> File) {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val store = MemoryStore()
    val volumes = mutableListOf<DownloadVolume>()
    val preferences = DownloadPreferencesRepository(store)
    val locations = DownloadLocations(
        internalDirectory = { File(filesDir(), "cloud_downloads") },
        connectedVolumes = { volumes.toList() },
        chosenVolumeId = preferences.volumeId,
        volumeChanges = emptyFlow()
    )
}
