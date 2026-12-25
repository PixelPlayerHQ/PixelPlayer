package com.pixel.player.data.radio

import android.content.Context
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.AppLocaleManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Internet radio: station lists from the Radio Browser directory, plus the favorite and
 * recently played stations kept on the device.
 *
 * Directory lists are cached in memory for [LIST_CACHE_MS] so moving around the radio screen
 * does not hit the API again.
 */
@Singleton
class RadioRepository @Inject constructor(
    private val client: RadioBrowserClient,
    private val library: RadioLibraryStore,
    @AppScope private val appScope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    @ApplicationContext private val context: Context,
) {
    private data class CachedList<T>(val value: T, val loadedAtMs: Long)

    private val cache = ConcurrentHashMap<String, CachedList<Any>>()

    val favorites: Flow<List<RadioStation>> get() = library.favorites.flowOn(dispatchers.default)
    val recents: Flow<List<RadioStation>> get() = library.recents.flowOn(dispatchers.default)

    /** ISO 3166-1 code of the country the user picked; the device's region until then. */
    val countryCode: Flow<String>
        get() = library.countryCode
            .map { it ?: AppLocaleManager.deviceRegion(context) ?: FALLBACK_COUNTRY }
            .flowOn(dispatchers.io)

    suspend fun setCountryCode(code: String) = library.setCountryCode(code)

    suspend fun topStations(limit: Int = 30): List<RadioStation> =
        stations("top:$limit", "json/stations/search", baseQuery(limit, order = "clickcount"))

    /** Stations whose click count grew most over the last day. */
    suspend fun trendingStations(limit: Int = 15): List<RadioStation> =
        stations("trend:$limit", "json/stations/search", baseQuery(limit, order = "clicktrend"))

    suspend fun stationsInCountry(countryCode: String, limit: Int = 30): List<RadioStation> =
        stations(
            "country:$countryCode:$limit",
            "json/stations/search",
            baseQuery(limit, order = "clickcount") + ("countrycode" to countryCode),
        )

    suspend fun stationsWithTag(tag: String, limit: Int = 40): List<RadioStation> =
        stations(
            "tag:$tag:$limit",
            "json/stations/search",
            baseQuery(limit, order = "clickcount") + mapOf("tag" to tag, "tagExact" to "true"),
        )

    /** Stations whose name contains [query], most listened first. Not cached. */
    suspend fun search(query: String, limit: Int = 60): List<RadioStation> = withContext(dispatchers.default) {
        RadioBrowserParser.stations(
            client.get("json/stations/search", baseQuery(limit, order = "clickcount") + ("name" to query.trim()))
        )
    }

    suspend fun popularTags(limit: Int = 24): List<RadioTag> = cached("tags:$limit") {
        RadioBrowserParser.tags(
            client.get(
                "json/tags",
                mapOf(
                    "order" to "stationcount",
                    "reverse" to "true",
                    "hidebroken" to "true",
                    // Ask for more than shown: only known genres become chips.
                    "limit" to (limit * 6).toString(),
                )
            )
        ).take(limit)
    }

    /** In no particular order: the names are English and the picker shows translated ones. */
    suspend fun countries(): List<RadioCountry> = cached("countries") {
        RadioBrowserParser.countries(
            client.get("json/countries", mapOf("order" to "name", "hidebroken" to "true"))
        ).filter { it.stationCount > 0 }
    }

    suspend fun toggleFavorite(station: RadioStation): Boolean = library.toggleFavorite(station)

    suspend fun removeRecent(uuid: String) = library.removeRecent(uuid)

    /**
     * A station started playing: remember it as recently played and count the click with Radio
     * Browser (`/json/url/{uuid}`), which the API asks clients to do on every start. The click
     * is best effort and never delays playback.
     */
    fun onStationStarted(station: RadioStation) {
        appScope.launch {
            runCatching { library.recordPlayed(station) }
                .onFailure { Timber.tag(TAG).w(it, "Could not save recent station") }
            if (RadioUrlValidator.isValidStationUuid(station.uuid)) {
                runCatching { RadioBrowserParser.clickUrl(client.get(listOf("json", "url", station.uuid))) }
                    .onFailure { Timber.tag(TAG).d(it, "Click count failed for %s", station.uuid) }
            }
        }
    }

    private suspend fun stations(key: String, path: String, query: Map<String, String>): List<RadioStation> =
        cached(key) { RadioBrowserParser.stations(client.get(path, query)) }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, load: suspend () -> T): T {
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.loadedAtMs < LIST_CACHE_MS }?.let { return it.value as T }
        return withContext(dispatchers.default) { load() }.also { cache[key] = CachedList(it, now) }
    }

    private fun baseQuery(limit: Int, order: String): Map<String, String> = mapOf(
        "order" to order,
        "reverse" to "true",
        "hidebroken" to "true",
        "limit" to limit.toString(),
    )

    private companion object {
        const val TAG = "RadioRepository"
        const val LIST_CACHE_MS = 15 * 60 * 1000L
        const val FALLBACK_COUNTRY = "US"
    }
}
