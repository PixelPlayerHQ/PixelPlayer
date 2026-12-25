package com.pixel.player.data.radio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Favorite and recently played radio stations, kept as JSON in the app's settings DataStore, and
 * the country picked on the radio screen. Living there puts them in settings backups without a
 * database table.
 */
@Singleton
class RadioLibraryStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val favorites: Flow<List<RadioStation>> = stationsFlow(FAVORITES_KEY)
    val recents: Flow<List<RadioStation>> = stationsFlow(RECENTS_KEY)

    /** ISO 3166-1 code of the country the user picked, or null before the first pick. */
    val countryCode: Flow<String?> = dataStore.data.map { it[COUNTRY_KEY] }.distinctUntilChanged()

    suspend fun setCountryCode(code: String) {
        dataStore.edit { it[COUNTRY_KEY] = code }
    }

    suspend fun favoritesOnce(): List<RadioStation> = favorites.first()

    /** Favorites and recents by uuid, favorites winning, to rebuild a station from its id. */
    suspend fun knownStations(): Map<String, RadioStation> {
        val preferences = dataStore.data.first()
        return buildMap {
            decode(preferences[RECENTS_KEY]).forEach { put(it.uuid, it) }
            decode(preferences[FAVORITES_KEY]).forEach { put(it.uuid, it) }
        }
    }

    /** Adds or removes [station] from the favorites; returns whether it is a favorite now. */
    suspend fun toggleFavorite(station: RadioStation): Boolean {
        var isFavorite = false
        dataStore.edit { preferences ->
            val current = decode(preferences[FAVORITES_KEY])
            val updated = if (current.any { it.uuid == station.uuid }) {
                current.filterNot { it.uuid == station.uuid }
            } else {
                isFavorite = true
                current + station
            }
            preferences[FAVORITES_KEY] = encode(updated)
        }
        return isFavorite
    }

    /** Puts [station] first in the recents and refreshes the stored copy of a favorite. */
    suspend fun recordPlayed(station: RadioStation) {
        dataStore.edit { preferences ->
            preferences[RECENTS_KEY] = encode(withRecent(decode(preferences[RECENTS_KEY]), station))
            val favorites = decode(preferences[FAVORITES_KEY])
            if (favorites.any { it.uuid == station.uuid && it != station }) {
                preferences[FAVORITES_KEY] = encode(favorites.map { if (it.uuid == station.uuid) station else it })
            }
        }
    }

    suspend fun removeRecent(uuid: String) {
        dataStore.edit { preferences ->
            preferences[RECENTS_KEY] = encode(decode(preferences[RECENTS_KEY]).filterNot { it.uuid == uuid })
        }
    }

    private fun stationsFlow(key: Preferences.Key<String>): Flow<List<RadioStation>> =
        dataStore.data
            .map { it[key] }
            .distinctUntilChanged()
            .map(::decode)

    internal companion object {
        val FAVORITES_KEY = stringPreferencesKey("radio_favorite_stations")
        val RECENTS_KEY = stringPreferencesKey("radio_recent_stations")
        val COUNTRY_KEY = stringPreferencesKey("radio_country")
        const val MAX_RECENTS = 30

        private val serializer = ListSerializer(RadioStation.serializer())

        fun withRecent(recents: List<RadioStation>, station: RadioStation): List<RadioStation> =
            (listOf(station) + recents.filterNot { it.uuid == station.uuid }).take(MAX_RECENTS)

        fun encode(stations: List<RadioStation>): String =
            RadioBrowserParser.json.encodeToString(serializer, stations)

        fun decode(raw: String?): List<RadioStation> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching { RadioBrowserParser.json.decodeFromString(serializer, raw) }
                .onFailure { Timber.w(it, "Unreadable saved radio stations") }
                .getOrDefault(emptyList())
        }
    }
}
