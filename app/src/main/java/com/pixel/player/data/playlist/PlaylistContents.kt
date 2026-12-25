package com.pixel.player.data.playlist

import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.fromPlaylistSource
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A stored playlist with the songs of it the library has, in the order its page shows them. */
data class PlaylistSongs(val playlist: Playlist, val songs: List<Song>)

/**
 * Which songs a playlist holds right now, and in which order: a smart playlist is rebuilt from its
 * rule, and a sorted one is stored unsorted next to its sort option. Whatever shows or plays a
 * playlist reads it here, so the car, a tile or an automation app gets what its page shows.
 */
@Singleton
class PlaylistContents @Inject constructor(
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val dailyMixManager: DailyMixManager,
) {
    /** When each smart playlist was last rebuilt, in wall clock milliseconds. */
    private val smartRefreshTimes = ConcurrentHashMap<String, Long>()

    /** The songs [rule] picks from the library now, best first. */
    suspend fun smartPlaylistSongIds(rule: SmartPlaylistRule): List<String> {
        val allSongs = musicRepository.getAllSongsOnce()
        if (allSongs.isEmpty()) return emptyList()
        val engagements = dailyMixManager.getAllEngagementStats()
        val favoriteIds = musicRepository.getFavoriteSongIdsOnce()
        return withContext(Dispatchers.Default) {
            SmartPlaylistBuilder.buildSongIds(
                rule = rule,
                allSongs = allSongs,
                engagements = engagements,
                favoriteIds = favoriteIds,
                now = System.currentTimeMillis(),
                limit = SMART_PLAYLIST_MAX_ITEMS,
            )
        }
    }

    /** [playlist] with the songs its rule picks now, saved when they changed. Others are returned as is. */
    suspend fun refreshSmartPlaylist(playlist: Playlist): Playlist {
        val rule = SmartPlaylistRule.fromPlaylistSource(playlist.source) ?: return playlist
        val songIds = smartPlaylistSongIds(rule)
        smartRefreshTimes[playlist.id] = System.currentTimeMillis()
        if (songIds == playlist.songIds) return playlist
        return playlistPreferencesRepository
            .editPlaylist(playlist.id, keepDate = true) { it.copy(songIds = songIds) }
            ?.after
            ?: playlist.copy(songIds = songIds)
    }

    /**
     * The playlist [playlistId] as its page would show it, or null when there is none.
     *
     * @param refresh Rebuilds a smart playlist that is older than [SMART_REFRESH_INTERVAL_MS],
     *   which reads the whole library. Pass false to get the songs that were shown last, e.g. to
     *   play the one the user picked from them.
     */
    suspend fun songsOf(playlistId: String, refresh: Boolean = true): PlaylistSongs? {
        val stored = playlistPreferencesRepository.getPlaylistOnce(playlistId) ?: return null
        val playlist = if (refresh && isSmartRefreshDue(stored.id)) refreshSmartPlaylist(stored) else stored
        val songsById = if (playlist.songIds.isEmpty()) {
            emptyMap()
        } else {
            musicRepository.getSongsByIdsOnce(playlist.songIds).associateBy { it.id }
        }
        val songs = playlist.songIds.mapNotNull(songsById::get)
        val sortOption = sortOptionOf(playlist.id) ?: return PlaylistSongs(playlist, songs)
        return PlaylistSongs(playlist, withContext(Dispatchers.Default) { songs.sortedForPlaylist(sortOption) })
    }

    private suspend fun sortOptionOf(playlistId: String) =
        playlistSortOption(playlistPreferencesRepository.playlistSongOrderModesFlow.first()[playlistId])

    private fun isSmartRefreshDue(playlistId: String): Boolean {
        val refreshedAt = smartRefreshTimes[playlistId] ?: return true
        // A clock that was set back makes the age negative.
        return System.currentTimeMillis() - refreshedAt !in 0 until SMART_REFRESH_INTERVAL_MS
    }

    private companion object {
        const val SMART_PLAYLIST_MAX_ITEMS = 100
        const val SMART_REFRESH_INTERVAL_MS = 15 * 60_000L
    }
}
