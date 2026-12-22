package com.lostf1sh.pixelplayeross.data.keepplaying

import com.lostf1sh.pixelplayeross.data.DailyMixManager
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.StorageFilter
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.playlist.NlpPlaylistGenerator
import com.lostf1sh.pixelplayeross.data.playlist.nlp.MixReason
import com.lostf1sh.pixelplayeross.data.playlist.nlp.MixReasons
import com.lostf1sh.pixelplayeross.data.preferences.MixPreferences
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.utils.GenreParser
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
 *
 * Only songs the library shows are used: excluded folders are left out by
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
) {

    /**
     * Up to [count] songs to play after [tailIds] (the end of the queue, its last song last),
     * none of them in [excludedIds], each with why it was picked.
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
        if (!source.isShownBy(currentStorageFilter())) return@withContext emptyList()

        val engagements = loadEngagements()
        val recentlyPlayed = KeepPlayingPolicy.recentlyPlayedIds(engagements, System.currentTimeMillis())
        val mixExclusions = mixPreferences.mixExclusions()
        val blockedIds = if (mixExclusions.isEmpty) {
            excludedIds
        } else {
            HashSet(excludedIds).apply { for (song in library) if (mixExclusions.excludes(song)) add(song.id) }
        }
        val result = AppendableSongs(count, blockedIds)
        val seedIds = tailIds.filter { it in tailById }

        val server = if (source == KeepPlayingSource.NAVIDROME) {
            fromSubsonic(anchor, library, result, recentlyPlayed, count)
        } else {
            emptyList()
        }
        result.offer(server.filter { it.id !in recentlyPlayed })
        if (!result.isFull) {
            result.offer(similarFromLibrary(library, seedIds, source, result, engagements) { it !in recentlyPlayed })
        }
        if (!result.isFull) result.offer(server)
        if (!result.isFull) {
            result.offer(similarFromLibrary(library, seedIds, source, result, engagements) { it in recentlyPlayed })
        }
        val serverIds = server.mapTo(HashSet()) { it.id }
        val seeds = seedIds.mapNotNull(tailById::get)
        result.toList().map { song ->
            val plays = engagements[song.id]?.playCount ?: 0
            val reasons = if (song.id in serverIds) {
                MixReasons.forServerPick(song, anchor, plays)
            } else {
                MixReasons.forContinuation(song, seeds, plays)
            }
            KeepPlayingPick(song, reasons)
        }
    }

    /** Library songs the server suggests after [anchor], in the server's order. Runs on the IO dispatcher. */
    private suspend fun fromSubsonic(
        anchor: Song,
        library: List<Song>,
        result: AppendableSongs,
        recentlyPlayed: Set<String>,
        count: Int,
    ): List<Song> {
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
        val songs = subsonicRadioSource.similarTo(
            api = repository.api,
            seed = seed,
            accept = { song: NavidromeSong -> byNavidromeId[song.id]?.let { result.accepts(it.id) } == true },
            isEnough = { songs -> songs.count { byNavidromeId[it.id]?.id !in recentlyPlayed } >= count },
        )
        return songs.mapNotNull { byNavidromeId[it.id] }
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
    ) { song -> KeepPlayingSource.of(song) == source && result.accepts(song.id) && idFilter(song.id) }

    private suspend fun currentStorageFilter(): StorageFilter =
        if (userPreferencesRepository.hideLocalMediaFlow.first()) {
            StorageFilter.ONLINE
        } else {
            userPreferencesRepository.lastStorageFilterFlow.first()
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
