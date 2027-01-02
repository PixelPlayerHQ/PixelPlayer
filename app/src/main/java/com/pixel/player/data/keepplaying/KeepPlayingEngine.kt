package com.pixel.player.data.keepplaying

import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.playlist.NlpPlaylistGenerator
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.playlist.nlp.MixReasons
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.youtube.YouTubeRadio
import com.pixel.player.utils.GenreParser
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** A song Keep playing adds, with why it was picked. */
data class KeepPlayingPick(val song: Song, val reasons: List<MixReason>)

/**
 * Chooses the songs Keep playing and Start radio add: library songs similar to the end of a
 * queue, from the same source as the queue's last song.
 *
 * - Navidrome / Subsonic songs: the server's similar songs, then its top and random songs
 *   ([SubsonicRadioSource]), topped up offline from the synced library when the server has too
 *   few or cannot be reached.
 * - Local and Jellyfin songs: the offline Smart Mix engine ([NlpPlaylistGenerator.similarSongs]).
 * - YouTube Music songs: a station from YouTube Music ([youTubeContinuationFor]).
 *
 * Except for YouTube Music, only songs the library shows are used: excluded folders are left out by
 * [MusicRepository.getAllSongsOnce], and nothing is added when the storage filter hides the
 * source. Songs and albums excluded from mixes ([MixPreferences.mixExclusions]) are never
 * added, though they still seed the continuation. Songs played in the last few hours come last.
 */
@Singleton
class KeepPlayingEngine @Inject constructor(
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val navidromeAccounts: Lazy<NavidromeAccounts>,
    private val subsonicRadioSource: SubsonicRadioSource,
    private val nlpPlaylistGenerator: NlpPlaylistGenerator,
    private val dailyMixManager: DailyMixManager,
    private val mixPreferences: MixPreferences,
    private val youTubeRadio: Lazy<YouTubeRadio>,
) {
    /** A library song the server offered; see [SubsonicRadioPick.isSimilar]. */
    private class ServerPick(val song: Song, val isSimilar: Boolean)

    /**
     * Up to [count] songs to play after [tailIds] (the end of the queue, its last song last),
     * none of them in [excludedIds] or another copy of a recording there, each with why it was
     * picked.
     */
    suspend fun continuationFor(
        tailIds: List<String>,
        excludedIds: Set<String>,
        count: Int,
    ): List<KeepPlayingPick> = withContext(Dispatchers.IO) {
        if (tailIds.isEmpty() || count <= 0) return@withContext emptyList()
        val library = musicRepository.getAllSongsOnce()
        val tailSet = tailIds.toHashSet()
        val tailById = HashMap<String, Song>(tailSet.size)
        for (song in library) if (song.id in tailSet) tailById[song.id] = song
        val anchor = tailById[tailIds.last()] ?: return@withContext emptyList()
        val source = KeepPlayingSource.of(anchor)
        val storageFilter = currentStorageFilter()
        if (!source.isShownBy(storageFilter)) return@withContext emptyList()

        val engagements = loadEngagements()
        val recentlyPlayed = KeepPlayingPolicy.recentlyPlayedIds(engagements, System.currentTimeMillis())
        val mixExclusions = mixPreferences.mixExclusions()
        val downloadedIds = if (storageFilter == StorageFilter.DOWNLOADED) {
            musicRepository.getSongIdsSorted(SortOption.SongDefaultOrder, storageFilter)
                .mapTo(HashSet()) { it.toString() }
        } else {
            null
        }
        val blockedIds = if (mixExclusions.isEmpty && downloadedIds == null) {
            excludedIds
        } else {
            HashSet(excludedIds).apply {
                for (song in library) {
                    if (mixExclusions.excludes(song) || downloadedIds?.contains(song.id) == false) add(song.id)
                }
            }
        }
        val result = AppendableSongs(count, blockedIds, playedSongs = library.filter { it.id in excludedIds })
        val seedIds = tailIds.filter { it in tailById }

        val serverPicks = if (source == KeepPlayingSource.NAVIDROME) {
            fromSubsonic(anchor, library, result, recentlyPlayed, count)
        } else {
            emptyList()
        }
        val server = serverPicks.map { it.song }
        result.offer(server.filter { it.id !in recentlyPlayed })
        if (!result.isFull) {
            result.offer(similarFromLibrary(library, seedIds, source, result, engagements) { it !in recentlyPlayed })
        }
        if (!result.isFull) result.offer(server)
        if (!result.isFull) {
            result.offer(similarFromLibrary(library, seedIds, source, result, engagements) { it in recentlyPlayed })
        }
        val serverSimilarIds = HashSet<String>()
        for (pick in serverPicks) if (pick.isSimilar) serverSimilarIds += pick.song.id
        val seeds = seedIds.mapNotNull(tailById::get)
        result.toList().map { song ->
            val plays = engagements[song.id]?.playCount ?: 0
            val reasons = if (song.id in serverSimilarIds) {
                MixReasons.forServerPick(song, anchor, plays)
            } else {
                MixReasons.forContinuation(song, seeds, plays)
            }
            KeepPlayingPick(song, reasons)
        }
    }

    /** Whether the running YouTube Music station brought [songId], which can be a file of the user's own. */
    fun isFromYouTubeStation(songId: String): Boolean = youTubeRadio.get().hasOffered(songId)

    /** As [continuationFor], from YouTube Music after [tail]: a song from there, or one its station brought. */
    suspend fun youTubeContinuationFor(
        tail: Song,
        excludedIds: Set<String>,
        count: Int,
    ): List<KeepPlayingPick> = withContext(Dispatchers.IO) {
        val songs = youTubeRadio.get().continueAfter(tail, excludedIds, count)
        val result = AppendableSongs(count, excludedIds)
        result.offer(mixPreferences.mixExclusions().filter(songs))
        val engagements = loadEngagements()
        result.toList().map { song ->
            val plays = engagements[song.id]?.playCount ?: 0
            KeepPlayingPick(song, MixReasons.forContinuation(song, listOf(tail), plays))
        }
    }

    /** Library songs the server suggests after [anchor], in the server's order. Runs on the IO dispatcher. */
    private suspend fun fromSubsonic(
        anchor: Song,
        library: List<Song>,
        result: AppendableSongs,
        recentlyPlayed: Set<String>,
        count: Int,
    ): List<ServerPick> {
        val anchorRef = NavidromeSongUri.parse(anchor.contentUriString) ?: return emptyList()
        val navidromeId = anchorRef.songId
        // The server of the anchor's account suggests songs; only that account's songs can match.
        val accounts = navidromeAccounts.get()
        val repository = accounts.forSong(anchorRef) ?: return emptyList()
        // Songs outside the selected music folders are not in the library and are skipped.
        val byNavidromeId = HashMap<String, Song>()
        for (song in library) {
            val ref = NavidromeSongUri.parse(song.contentUriString) ?: continue
            if (accounts.accountIdOf(ref) == repository.accountId) byNavidromeId[ref.songId] = song
        }
        val entity = repository.cachedSong(navidromeId)
        val seed = SubsonicRadioSeed(
            songId = navidromeId,
            artistId = entity?.artistId?.takeIf { it.isNotBlank() },
            artistName = anchor.primaryArtist.name.takeIf { it.isNotBlank() },
            genre = (entity?.genre ?: anchor.genre)
                ?.takeIf { it.isNotBlank() && it !in GenreParser.SOURCE_PLACEHOLDERS },
        )
        val picks = subsonicRadioSource.similarTo(
            api = repository.api,
            seed = seed,
            accept = { song: NavidromeSong -> byNavidromeId[song.id]?.let(result::accepts) == true },
            isEnough = { soFar -> soFar.count { byNavidromeId[it.song.id]?.id !in recentlyPlayed } >= count },
        )
        return picks.mapNotNull { pick -> byNavidromeId[pick.song.id]?.let { ServerPick(it, pick.isSimilar) } }
    }

    private suspend fun similarFromLibrary(
        library: List<Song>,
        seedIds: List<String>,
        source: KeepPlayingSource,
        result: AppendableSongs,
        engagements: Map<String, DailyMixManager.SongEngagementStats>,
        idFilter: (String) -> Boolean,
    ): List<Song> = nlpPlaylistGenerator.similarSongs(
        songs = library,
        seedIds = seedIds,
        engagements = engagements,
        count = result.missing,
    ) { song -> KeepPlayingSource.of(song) == source && idFilter(song.id) && result.accepts(song) }

    private suspend fun currentStorageFilter(): StorageFilter {
        val selected = userPreferencesRepository.lastStorageFilterFlow.first()
        return if (userPreferencesRepository.hideLocalMediaFlow.first()) selected.withoutLocalMedia() else selected
    }

    private suspend fun loadEngagements(): Map<String, DailyMixManager.SongEngagementStats> = try {
        dailyMixManager.getAllEngagementStats()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Timber.tag(TAG).w(e, "Engagement stats unavailable")
        emptyMap()
    }

    private companion object {
        const val TAG = "KeepPlaying"
    }
}
