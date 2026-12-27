package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** How the full player is arranged on a phone held upright. */
enum class PlayerLayout(val storageKey: String) {
    DEFAULT("default"),

    /** The cover runs to the edges of the screen, above large song details and controls. */
    EXPRESSIVE("expressive");

    companion object {
        fun fromStorageKey(key: String?): PlayerLayout = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/** @property squareCover whether [PlayerLayout.EXPRESSIVE] shows the cover inset with rounded corners. */
@Immutable
data class PlayerLayoutPreferences(
    val layout: PlayerLayout = PlayerLayout.DEFAULT,
    val squareCover: Boolean = false
) {
    companion object {
        internal val LAYOUT = stringPreferencesKey("player_layout")
        internal val SQUARE_COVER = booleanPreferencesKey("player_layout_square_cover")

        fun from(preferences: Preferences): PlayerLayoutPreferences = PlayerLayoutPreferences(
            layout = PlayerLayout.fromStorageKey(preferences[LAYOUT]),
            squareCover = preferences[SQUARE_COVER] ?: false
        )
    }
}

class PlayerLayoutPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val preferencesFlow: Flow<PlayerLayoutPreferences> =
        dataStore.data.map(PlayerLayoutPreferences::from).distinctUntilChanged()

    suspend fun setLayout(layout: PlayerLayout) {
        dataStore.edit { it[PlayerLayoutPreferences.LAYOUT] = layout.storageKey }
    }

    suspend fun setSquareCover(enabled: Boolean) {
        dataStore.edit { it[PlayerLayoutPreferences.SQUARE_COVER] = enabled }
    }
}
