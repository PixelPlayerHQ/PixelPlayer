package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** The font of the large titles. [DEFAULT] keeps the font each title was designed with. */
enum class TitleFont(val storageKey: String) {
    DEFAULT("default"),
    ROUNDED("rounded"),
    WIDE("wide"),
    CONDENSED("condensed"),
    SLANTED("slanted"),
    LIGHT("light"),
    GEOMETRIC("geometric"),
    SERIF("serif");

    companion object {
        fun fromStorageKey(key: String?): TitleFont = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

class TitleFontPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val titleFontFlow: Flow<TitleFont> = dataStore.data
        .map { preferences -> TitleFont.fromStorageKey(preferences[TITLE_FONT]) }
        .distinctUntilChanged()

    suspend fun setTitleFont(font: TitleFont) {
        dataStore.edit { preferences -> preferences[TITLE_FONT] = font.storageKey }
    }

    private companion object {
        val TITLE_FONT = stringPreferencesKey("title_font")
    }
}
