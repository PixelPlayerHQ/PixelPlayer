package com.pixel.player.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.playlist.nlp.MixReason
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** Songs/albums the user asked to keep out of every generated mix. */
data class MixExclusions(
    val songIds: Set<String> = emptySet(),
    val albumIds: Set<Long> = emptySet(),
) {
    val isEmpty: Boolean get() = songIds.isEmpty() && albumIds.isEmpty()

    fun excludes(song: Song): Boolean = song.id in songIds || song.albumId in albumIds

    /** [songs] without the excluded ones; the same list when nothing is excluded. */
    fun filter(songs: List<Song>): List<Song> = if (isEmpty) songs else songs.filterNot(::excludes)
}

private val Context.smartMixDataStore: DataStore<Preferences> by crashSafePreferencesDataStore(name = "smart_mix")

/**
 * Smart Mix memory: requests that produced a mix (for the composer's suggestions), the songs of
 * the last few mixes (so a new mix does not repeat them), and which saved playlists came from
 * Smart Mix (generated playlists are exposure, never evidence of taste).
 *
 * Also holds the songs and albums the user excluded from mixes ([MixExclusions]) and, while a
 * Smart Mix is the Daily Mix, why its songs are in it; clearing the Smart Mix history keeps both.
 *
 * Kept in its own store, not the shared settings store, because it is device-local listening
 * history: song ids from a backup would not match another library.
 */
@Singleton
class MixPreferences internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.smartMixDataStore)

    private object Keys {
        val MIX_IDS = (0 until GENERATIONS).map { stringSetPreferencesKey("offline_mix_ids_v1_$it") }
        val MIX_TIMES = (0 until GENERATIONS).map { longPreferencesKey("offline_mix_time_v1_$it") }
        /** JSON array, newest first. */
        val RECENT_REQUESTS = stringPreferencesKey("smart_mix_recent_requests_v1")
        val SAVED_PLAYLIST_IDS = stringSetPreferencesKey("smart_mix_saved_playlist_ids_v1")
        /** JSON object: song id to its reasons. */
        val DAILY_MIX_REASONS = stringPreferencesKey("daily_mix_reasons_v1")
        val EXCLUDED_SONG_IDS = stringSetPreferencesKey("excluded_song_ids")
        val EXCLUDED_ALBUM_IDS = stringSetPreferencesKey("excluded_album_ids")
        /** Keys of the [SongIdMoveBatch]es the song ids here already follow. */
        val APPLIED_SONG_ID_MOVES = stringSetPreferencesKey("applied_song_id_moves")
    }

    /** Songs of the last [GENERATIONS] mixes made within [FRESHNESS_WINDOW_MS]. Missing keys are neutral. */
    suspend fun recentSmartMixIds(nowMs: Long): Set<String> {
        val prefs = dataStore.data.first()
        return buildSet {
            for (i in Keys.MIX_IDS.indices) {
                val time = prefs[Keys.MIX_TIMES[i]] ?: continue
                if (time > 0 && time <= nowMs && nowMs - time < FRESHNESS_WINDOW_MS) {
                    addAll(prefs[Keys.MIX_IDS[i]].orEmpty().take(MAX_IDS_PER_MIX))
                }
            }
        }
    }

    suspend fun recordSmartMix(ids: List<String>, nowMs: Long) {
        if (ids.isEmpty()) return
        dataStore.edit { prefs ->
            for (i in GENERATIONS - 1 downTo 1) {
                prefs[Keys.MIX_IDS[i]] = prefs[Keys.MIX_IDS[i - 1]].orEmpty()
                prefs[Keys.MIX_TIMES[i]] = prefs[Keys.MIX_TIMES[i - 1]] ?: 0L
            }
            prefs[Keys.MIX_IDS[0]] = ids.take(MAX_IDS_PER_MIX).toSet()
            prefs[Keys.MIX_TIMES[0]] = nowMs
        }
    }

    /** Requests that produced a mix, newest first, for the composer's suggestions. */
    suspend fun recentMixRequests(): List<String> =
        decodeRequests(dataStore.data.first()[Keys.RECENT_REQUESTS])

    suspend fun recordMixRequest(request: String) {
        val text = request.replace(WHITESPACE, " ").trim().take(MAX_REQUEST_LENGTH)
        if (text.isEmpty()) return
        dataStore.edit { prefs ->
            val kept = decodeRequests(prefs[Keys.RECENT_REQUESTS]).filterNot { it.equals(text, ignoreCase = true) }
            prefs[Keys.RECENT_REQUESTS] = Json.encodeToString((listOf(text) + kept).take(MAX_RECENT_REQUESTS))
        }
    }

    /** Ids of playlists saved from a Smart Mix preview. */
    suspend fun smartMixPlaylistIds(): Set<String> =
        dataStore.data.first()[Keys.SAVED_PLAYLIST_IDS].orEmpty()

    suspend fun markSmartMixPlaylist(playlistId: String) {
        dataStore.edit { prefs ->
            prefs[Keys.SAVED_PLAYLIST_IDS] = prefs[Keys.SAVED_PLAYLIST_IDS].orEmpty() + playlistId
        }
    }

    /** Why each song of a Daily Mix made with Smart Mix is in it, by song id; empty for any other Daily Mix. */
    suspend fun dailyMixReasons(): Map<String, List<MixReason>> =
        dataStore.data.first()[Keys.DAILY_MIX_REASONS]
            ?.let { runCatching { Json.decodeFromString<Map<String, List<MixReason>>>(it) }.getOrNull() }
            .orEmpty()

    suspend fun saveDailyMixReasons(reasons: Map<String, List<MixReason>>) {
        dataStore.edit { prefs ->
            if (reasons.isEmpty()) {
                prefs.remove(Keys.DAILY_MIX_REASONS)
            } else {
                prefs[Keys.DAILY_MIX_REASONS] = Json.encodeToString(reasons)
            }
        }
    }

    val mixExclusionsFlow: Flow<MixExclusions> =
        dataStore.data.map { prefs -> prefs.toMixExclusions() }.distinctUntilChanged()

    val excludedSongIdsFlow: Flow<Set<String>> = mixExclusionsFlow.map { it.songIds }.distinctUntilChanged()

    val excludedAlbumIdsFlow: Flow<Set<Long>> = mixExclusionsFlow.map { it.albumIds }.distinctUntilChanged()

    suspend fun mixExclusions(): MixExclusions = dataStore.data.first().toMixExclusions()

    /** Flips whether [songId] is kept out of mixes; returns the new state. */
    suspend fun toggleSongExcludedFromMix(songId: String): Boolean = toggle(Keys.EXCLUDED_SONG_IDS, songId)

    /** Flips whether the album [albumId] is kept out of mixes; returns the new state. */
    suspend fun toggleAlbumExcludedFromMix(albumId: Long): Boolean =
        toggle(Keys.EXCLUDED_ALBUM_IDS, albumId.toString())

    /**
     * Gives the excluded songs and those of earlier mixes their new ids. [batches] are all moves
     * that are still noted; those that were applied here before are skipped.
     */
    suspend fun moveSongIds(batches: List<SongIdMoveBatch>) {
        dataStore.orThrow.edit { prefs ->
            val applied = prefs[Keys.APPLIED_SONG_ID_MOVES].orEmpty()
            batches.filter { it.key !in applied }.forEach { batch ->
                (Keys.MIX_IDS + Keys.EXCLUDED_SONG_IDS).forEach { key ->
                    prefs[key]?.let { ids -> prefs[key] = ids.mapTo(HashSet()) { batch.newIdOf(it) } }
                }
                prefs[Keys.DAILY_MIX_REASONS]
                    ?.let { runCatching { Json.decodeFromString<Map<String, List<MixReason>>>(it) }.getOrNull() }
                    ?.let { reasons ->
                        prefs[Keys.DAILY_MIX_REASONS] = Json.encodeToString(reasons.mapKeys { batch.newIdOf(it.key) })
                    }
            }
            prefs[Keys.APPLIED_SONG_ID_MOVES] = batches.mapTo(HashSet()) { it.key }
        }
    }

    /** Keeps the songs of excluded albums excluded that are in other albums now, by old album id. */
    suspend fun moveExcludedAlbums(newIds: Map<Long, Set<Long>>) {
        if (mixExclusions().albumIds.none(newIds::containsKey)) return
        dataStore.edit { prefs ->
            prefs[Keys.EXCLUDED_ALBUM_IDS] = prefs[Keys.EXCLUDED_ALBUM_IDS].orEmpty().flatMapTo(HashSet()) { id ->
                id.toLongOrNull()?.let(newIds::get)?.map { it.toString() } ?: listOf(id)
            }
        }
    }

    private suspend fun toggle(key: Preferences.Key<Set<String>>, id: String): Boolean {
        val saved = dataStore.edit { prefs ->
            val current = prefs[key].orEmpty()
            prefs[key] = if (id in current) current - id else current + id
        }
        return id in saved[key].orEmpty()
    }

    private fun Preferences.toMixExclusions() = MixExclusions(
        songIds = this[Keys.EXCLUDED_SONG_IDS].orEmpty(),
        albumIds = this[Keys.EXCLUDED_ALBUM_IDS].orEmpty().mapNotNullTo(HashSet(), String::toLongOrNull),
    )

    /** Forgets recent requests and the freshness memory that keeps new mixes from repeating old ones. */
    suspend fun clearSmartMixHistory() {
        dataStore.edit { prefs ->
            Keys.MIX_IDS.forEach { prefs.remove(it) }
            Keys.MIX_TIMES.forEach { prefs.remove(it) }
            prefs.remove(Keys.RECENT_REQUESTS)
        }
    }

    private fun decodeRequests(raw: String?): List<String> =
        raw?.let { runCatching { Json.decodeFromString<List<String>>(it) }.getOrNull() }.orEmpty()

    private companion object {
        const val GENERATIONS = 3
        const val MAX_IDS_PER_MIX = 200
        const val FRESHNESS_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_RECENT_REQUESTS = 6
        const val MAX_REQUEST_LENGTH = 80
        val WHITESPACE = Regex("\\s+")
    }
}
