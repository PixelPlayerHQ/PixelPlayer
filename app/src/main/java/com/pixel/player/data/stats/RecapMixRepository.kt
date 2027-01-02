package com.pixel.player.data.stats

import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Makes and saves recap mixes ([RecapMix]) from the on-device listening history only. */
@Singleton
class RecapMixRepository @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val mixPreferences: MixPreferences
) {

    /** The mix of [period]; empty when the period has no listening left in the library. */
    suspend fun mixFor(period: RecapPeriod): List<Song> {
        val playedSongIds = playbackStatsRepository.loadRecapSongIds(period)
        if (playedSongIds.isEmpty()) return emptyList()
        val songs = withContext(Dispatchers.IO) { musicRepository.getSongsByIdsOnce(playedSongIds) }
        if (songs.isEmpty()) return emptyList()
        val recap = playbackStatsRepository.loadRecap(period, songs) ?: return emptyList()
        return withContext(Dispatchers.Default) { mixFrom(recap.summary.songs, songs.associateBy { it.id }) }
    }

    /**
     * The recap mix ([RecapMix.build]) of [played] from [library] (songs by id), leaving out the
     * songs and albums excluded from mixes, and songs of YouTube Music that aren't saved.
     */
    suspend fun mixFrom(
        played: List<PlaybackStatsRepository.SongPlaybackSummary>,
        library: Map<String, Song>
    ): List<Song> {
        val exclusions = mixPreferences.mixExclusions()
        val eligible = library.filterValues { it.isInLibrary && !exclusions.excludes(it) }
        return RecapMix.build(played, eligible)
    }

    /**
     * Saves [songs] as a new playlist called [name], numbered when that name is taken.
     * Returns the name it was saved under.
     */
    suspend fun saveAsPlaylist(name: String, songs: List<Song>): String {
        val existing = playlistPreferencesRepository.getPlaylistRowsOnce()
            .mapTo(HashSet()) { it.name.trim().lowercase(Locale.ROOT) }
        val resolved = generateSequence(1) { it + 1 }
            .map { number -> if (number == 1) name else "$name $number" }
            .first { it.lowercase(Locale.ROOT) !in existing }
        playlistPreferencesRepository.createPlaylist(name = resolved, songIds = songs.map { it.id })
        return resolved
    }
}
