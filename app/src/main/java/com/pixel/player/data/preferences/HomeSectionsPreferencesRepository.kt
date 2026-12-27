package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Which sections Home shows, and in which order. */
class HomeSectionsPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val homeSectionsFlow: Flow<HomeSections> = dataStore.data
        .map { preferences -> preferences[HOME_SECTIONS] }
        .distinctUntilChanged()
        .map { stored -> HomeSections.decode(stored) }

    suspend fun setHomeSections(sections: HomeSections) {
        dataStore.edit { preferences ->
            if (sections == HomeSections.DEFAULT) {
                preferences.remove(HOME_SECTIONS)
            } else {
                preferences[HOME_SECTIONS] = sections.encode()
            }
        }
    }

    private companion object {
        val HOME_SECTIONS = stringPreferencesKey("home_sections")
    }
}
