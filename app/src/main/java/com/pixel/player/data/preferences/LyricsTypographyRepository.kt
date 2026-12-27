package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class LyricsTypographyRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val typographyFlow: Flow<LyricsTypography> = dataStore.data
        .map(LyricsTypography::from)
        .distinctUntilChanged()

    suspend fun update(transform: (LyricsTypography) -> LyricsTypography) {
        dataStore.edit { preferences -> transform(LyricsTypography.from(preferences)).writeTo(preferences) }
    }
}
