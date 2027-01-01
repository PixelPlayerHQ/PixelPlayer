package com.pixel.player.data.youtube

import androidx.compose.runtime.Immutable
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.artistNameKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Endless music around an artist the user listens to. */
@Immutable
data class YouTubeStation(
    val artistId: Long,
    val artistName: String,
    val artworkUri: String?,
    /** The song of the artist the user plays most. The station starts with it. */
    val seed: Song,
)

/**
 * Stations made from the listening history, and from the library while that is short. Choosing them
 * happens on the device and asks nobody; YouTube Music hears of an artist only when the user starts
 * a station.
 */
@Singleton
class YouTubeStations @Inject constructor(
    private val engagementDao: EngagementDao,
    private val musicRepository: MusicRepository,
    private val preferences: YouTubeMusicPreferences,
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val radio: dagger.Lazy<YouTubeRadio>,
    private val dispatchers: DispatcherProvider,
) {
    /** Favourite artists first. Empty while the beta is off or the user does not want stations. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val stations: Flow<ImmutableList<YouTubeStation>> =
        combine(preferences.enabled, preferences.stationsFromHistory) { enabled, wanted -> enabled && wanted }
            .distinctUntilChanged()
            .flatMapLatest { shown ->
                if (!shown) {
                    flowOf(persistentListOf())
                } else {
                    engagementDao.observeLastPlayedTimestamp().distinctUntilChanged().map { choose() }
                }
            }
            .distinctUntilChanged()
            .flowOn(dispatchers.io)

    private suspend fun choose(): ImmutableList<YouTubeStation> {
        val plays = engagementDao.getTopPlayedSongs(HISTORY_SONGS).associateBy { it.songId }
        val songs = musicRepository.getSongsByIdsOnce(plays.keys)
        val played = stationsFrom(songs, plays, System.currentTimeMillis(), MAX_STATIONS)
        val stations = if (played.size < ENOUGH_STATIONS) played + libraryStations(played) else played
        val artists = musicRepository.getArtistsByIds(stations.map { it.artistId }).first().associateBy { it.id }
        return stations
            .map { it.copy(artworkUri = artists[it.artistId]?.effectiveImageUrl ?: it.artworkUri) }
            .toImmutableList()
    }

    /** Until there is a history to go by: the artists with the most songs in the library. */
    private suspend fun libraryStations(played: List<YouTubeStation>): List<YouTubeStation> {
        val taken = played.mapTo(HashSet()) { artistNameKey(it.artistName) }
        return musicRepository.getArtistsPage(ENOUGH_STATIONS * 2, 0, SortOption.ArtistNumSongsDesc)
            .filter { it.songCount >= MIN_LIBRARY_SONGS && isKnown(it.name) && artistNameKey(it.name) !in taken }
            .take(ENOUGH_STATIONS - played.size)
            .mapNotNull { artist ->
                val seed = musicRepository.getSongsForArtist(artist.id).first()
                    .firstOrNull { it.primaryArtist.id == artist.id } ?: return@mapNotNull null
                YouTubeStation(artist.id, artist.name, seed.albumArtUriString, seed)
            }
    }

    /** The first songs of [station], the user's own files among them. */
    suspend fun songsOf(station: YouTubeStation): List<Song> {
        val seed = station.seed
        val query = "${station.artistName} ${seed.title}"
        val found = catalog.get().search(query, YouTubeSearchFilter.SONGS).items.filterIsInstance<YouTubeTrack>()
        val artistKey = artistNameKey(station.artistName)
        val track = found.firstOrNull { track -> track.artists.any { artistNameKey(it.name) == artistKey } }
            ?: found.firstOrNull()
            ?: throw YouTubeException(YouTubeProblem.UNAVAILABLE, "Nothing found for a station")
        val songs = radio.get().start(track)
        // The song the user knows opens the station, as their own file when they have one.
        return listOf(seed) + songs.drop(1).filter { it.id != seed.id }
    }

    internal companion object {
        const val MAX_STATIONS = 10
        private const val ENOUGH_STATIONS = 6
        private const val MIN_LIBRARY_SONGS = 3
        private const val HISTORY_SONGS = 400
        private const val MIN_PLAYS = 2
        private const val HALF_FADED_DAYS = 45.0
        private const val DAY_MS = 86_400_000.0
        private val UNKNOWN_ARTISTS = setOf("", "<unknown>", "unknown artist", "various artists")

        private fun isKnown(artistName: String): Boolean = artistName.trim().lowercase() !in UNKNOWN_ARTISTS

        /** Artists by their plays, of which older ones count less. */
        fun stationsFrom(
            songs: List<Song>,
            plays: Map<String, SongEngagementEntity>,
            nowMs: Long,
            limit: Int,
        ): List<YouTubeStation> {
            fun weight(song: Song): Double {
                val play = plays[song.id] ?: return 0.0
                val ageDays = (nowMs - play.lastPlayedTimestamp).coerceAtLeast(0L) / DAY_MS
                return play.playCount * exp(-ageDays / HALF_FADED_DAYS)
            }
            return songs
                .filter { isKnown(it.primaryArtist.name) }
                .groupBy { artistNameKey(it.primaryArtist.name) }
                .values
                .filter { ofArtist -> ofArtist.sumOf { plays[it.id]?.playCount ?: 0 } >= MIN_PLAYS }
                .sortedByDescending { ofArtist -> ofArtist.sumOf(::weight) }
                .take(limit)
                .map { ofArtist ->
                    val seed = ofArtist.maxBy(::weight)
                    YouTubeStation(
                        artistId = seed.primaryArtist.id,
                        artistName = seed.primaryArtist.name,
                        artworkUri = seed.albumArtUriString ?: ofArtist.firstNotNullOfOrNull { it.albumArtUriString },
                        seed = seed,
                    )
                }
        }
    }
}
