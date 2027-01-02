package com.pixel.player.data.youtube

import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.YouTubeTrackDao
import com.pixel.player.data.database.YouTubeTrackEntity
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.database.toSong
import com.pixel.player.data.database.toTrack
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.youtube.library.OwnCopies
import com.pixel.player.data.youtube.library.YouTubeAlbums
import com.pixel.player.data.youtube.library.completedBy
import com.pixel.player.data.youtube.library.libraryRowsOf
import com.pixel.player.data.youtube.library.toSong
import com.pixel.player.data.youtube.library.toYouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrack
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Songs of YouTube Music as songs of this app. Nothing here uses the network.
 *
 * A song is in one of three states: shown by a page (known in memory), remembered because it was
 * queued or played (table `youtube_tracks`), or saved, which makes it a library song like any other
 * (table `songs` too), in the album [YouTubeAlbums] finds for it. Its id is the same in all of them.
 * Every function may be called from the main thread.
 */
@Singleton
class YouTubeLibrary @Inject constructor(
    private val musicDao: MusicDao,
    private val trackDao: YouTubeTrackDao,
    private val preferences: YouTubeMusicPreferences,
    private val userPreferences: dagger.Lazy<UserPreferencesRepository>,
    private val albums: YouTubeAlbums,
) {
    /** The tracks shown last, by song id, for callers that only pass the song or its id on. */
    private val shownTracks = object : LinkedHashMap<Long, YouTubeTrack>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, YouTubeTrack>): Boolean =
            size > MAX_SHOWN_TRACKS
    }

    /** The songs of the queue that was remembered last. */
    @Volatile
    private var rememberedQueue: Set<Long> = emptySet()

    /** The song that streams [track]. What an earlier page said about the track is added to it. */
    fun toSong(track: YouTubeTrack): Song {
        val songId = YouTubeIds.songId(track.videoId)
        val completed = synchronized(shownTracks) {
            track.completedBy(shownTracks[songId]).also { shownTracks[songId] = it }
        }
        return completed.toSong()
    }

    /** What to play for [tracks], in their order: the user's own file where there is one, else the stream. */
    suspend fun playable(tracks: List<YouTubeTrack>): List<Song> = withContext(Dispatchers.Default) {
        if (tracks.isEmpty()) return@withContext emptyList()
        val ownCopies = if (preferences.preferOwnFiles.first()) ownCopies(tracks) else emptyMap()
        tracks.map { ownCopies[it.videoId] ?: toSong(it) }
    }

    /** The files on this device that are the same recordings as [tracks], by video id. See [OwnCopies]. */
    suspend fun ownCopies(tracks: List<YouTubeTrack>): Map<String, Song> = withContext(Dispatchers.Default) {
        val titleKeys = tracks.flatMapTo(LinkedHashSet(), OwnCopies::titleKeysOf)
        val songs = titleKeys.chunked(IDS_PER_QUERY)
            .flatMap { musicDao.getLocalSongsByTitleKeys(it) }
            .map { it.toSong() }
        OwnCopies.find(tracks, songs)
    }

    /**
     * The video ids of those [tracks] that the user has, as a file of their own or saved, whatever
     * [YouTubeMusicPreferences.preferOwnFiles] says. Again whenever that changes.
     */
    fun observeOwned(tracks: List<YouTubeTrack>): Flow<Set<String>> {
        val titleKeys = tracks.flatMapTo(LinkedHashSet(), OwnCopies::titleKeysOf)
        if (titleKeys.isEmpty()) return flowOf(emptySet())
        val files = combine(titleKeys.chunked(IDS_PER_QUERY).map(musicDao::observeLocalSongsByTitleKeys)) { found ->
            OwnCopies.find(tracks, found.flatMap { songs -> songs.map { it.toSong() } }).keys
        }
        return combine(files, observeSavedIds()) { ownFiles, savedIds ->
            tracks.mapNotNullTo(HashSet<String>()) { track ->
                track.videoId.takeIf { it in ownFiles || YouTubeIds.songId(it).toString() in savedIds }
            }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    /** Keeps what is known about a played [song], so that the history can show it. Ignores other songs. */
    suspend fun remember(song: Song) = remember(listOf(song))

    suspend fun remember(songs: Collection<Song>) = withContext(Dispatchers.Default) {
        rememberTracks(tracksOf(songs))
        makeRoom()
    }

    /**
     * [remember] for the queue that was just saved as [items]: after a restart it is all there is
     * to like a song of it or to put one in a playlist by. Costs next to nothing for a queue that
     * gained no songs.
     */
    suspend fun rememberQueue(items: List<PlaybackQueueItemSnapshot>) = withContext(Dispatchers.Default) {
        val queue = items.mapNotNull { item -> item.toYouTubeTrack()?.let { YouTubeIds.songId(it.videoId) to it } }.toMap()
        val added = queue - rememberedQueue
        if (added.isNotEmpty()) {
            rememberTracks(completed(added.values))
            makeRoom()
        }
        rememberedQueue = queue.keys
    }

    private suspend fun makeRoom() {
        val excess = trackDao.count() - MAX_REMEMBERED_TRACKS
        if (excess > 0) {
            // Some more than needed, or every further song would have to make room again.
            trackDao.deleteUnreferenced(queuedIds(), keepPlayed = false, limit = excess + SPARE_TRACKS)
        }
    }

    /**
     * Deletes what is known about songs that nothing names any more: not the library, a playlist, a
     * like, a bookmark, a download, the saved queue or what is left of the history. Has to follow
     * everything that clears or replaces the listening history, which these rows would still tell.
     */
    suspend fun forgetUnreferenced() = trackDao.deleteUnreferenced(queuedIds(), keepPlayed = true)

    private suspend fun queuedIds(): Set<Long> =
        userPreferences.get().getLastPlaybackQueueSnapshotOnce()?.items.orEmpty()
            .mapNotNullTo(HashSet()) { it.mediaId.toLongOrNull() }

    /** The songs among [ids] that were shown, played or saved, in the order of [ids]. */
    suspend fun rememberedSongs(ids: Collection<Long>): List<Song> = withContext(Dispatchers.Default) {
        val tracks = knownTracks(ids)
        ids.mapNotNull { tracks[it]?.toSong() }
    }

    /** [rememberedSongs], again whenever one of them is remembered or its details change. */
    fun observeRememberedSongs(ids: Collection<Long>): Flow<List<Song>> {
        val batches = ids.filter { YouTubeIds.isSongId(it) }.distinct().chunked(IDS_PER_QUERY)
        if (batches.isEmpty()) return flowOf(emptyList())
        return combine(batches.map(trackDao::observeTracks)) { stored ->
            val songs = HashMap<Long, Song>()
            stored.forEach { rows -> rows.associateTo(songs) { it.songId to it.toTrack().toSong() } }
            batches.flatten().mapNotNull { id -> songs[id] ?: shownTrack(id)?.toSong() }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    /** The track behind [song] with the pages of its album and artists, or null for other songs. */
    suspend fun trackOf(song: Song): YouTubeTrack? {
        val videoId = YouTubeIds.videoIdOf(song.contentUriString) ?: return null
        val songId = YouTubeIds.songId(videoId)
        return knownTracks(listOf(songId))[songId]
    }

    /** The browse id of the album most of the [songs] from YouTube Music are on. Null for none. */
    suspend fun albumPageOf(songs: List<Song>): String? = withContext(Dispatchers.Default) {
        val songIds = songs.mapNotNull { song -> YouTubeIds.videoIdOf(song.contentUriString)?.let(YouTubeIds::songId) }
        knownTracks(songIds).values.mapNotNull { it.album?.browseId }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key
    }

    /** Takes [songs] into the library. Songs that are in it stay as they are; other songs are ignored. */
    suspend fun save(songs: Collection<Song>) = withContext(Dispatchers.Default) {
        saveTracks(tracksOf(songs))
    }

    /**
     * [save] for callers that only have ids. Returns the ones nothing is known about: those aren't
     * in the library, and neither a playlist nor a like may name them.
     */
    suspend fun saveByIds(songIds: Collection<String>): Set<String> = withContext(Dispatchers.Default) {
        val ids = youTubeIdsIn(songIds)
        val missing = ids - savedAmong(ids)
        val tracks = knownTracks(missing)
        saveTracks(tracks.values)
        missing.filter { it !in tracks }.mapTo(HashSet()) { it.toString() }
    }

    /** Takes the songs out of the library, with their likes. The history and playlists still know them. */
    suspend fun remove(songIds: Collection<String>) = musicDao.deleteSongsAndRelatedData(youTubeIdsIn(songIds))

    /** The ids of the songs of YouTube Music that are in the library. */
    fun observeSavedIds(): Flow<Set<String>> = musicDao.observeYouTubeSongIds()
        .distinctUntilChanged()
        .map { ids -> ids.mapTo(HashSet()) { it.toString() } }
        .flowOn(Dispatchers.Default)

    internal suspend fun rememberTracks(tracks: Collection<YouTubeTrack>) {
        val now = System.currentTimeMillis()
        tracks.chunked(IDS_PER_QUERY).forEach { batch ->
            val stored = trackDao.getTracks(batch.map { YouTubeIds.songId(it.videoId) }).associateBy { it.songId }
            val changed = LinkedHashMap<Long, YouTubeTrackEntity>()
            batch.forEach { track ->
                val before = stored[YouTubeIds.songId(track.videoId)]
                // Not exact, so that playing a song again and again writes its row once a day.
                val rememberedAt = before?.rememberedAt?.takeIf { now - it in 0 until DAY_MS } ?: now
                val row = track.completedBy(before?.toTrack()).toEntity(rememberedAt)
                if (row != before) changed[row.songId] = row
            }
            if (changed.isNotEmpty()) trackDao.upsertAll(changed.values.toList())
            changed.values
                .filter { it.duration > 0L && stored[it.songId]?.duration == 0L }
                .forEach { musicDao.fillYouTubeSongDuration(it.songId, it.duration) }
        }
    }

    internal suspend fun saveTracks(tracks: Collection<YouTubeTrack>) {
        if (tracks.isEmpty()) return
        rememberTracks(tracks)
        val ids = tracks.mapTo(LinkedHashSet()) { YouTubeIds.songId(it.videoId) }
        val newIds = (ids - savedAmong(ids)).toList()
        // The page of an album also tells where songs of it belong that were saved without one.
        val albumPages = tracks.mapNotNull { it.album?.browseId }
        if (newIds.isEmpty()) {
            albums.add(rows = null, albumPages)
            return
        }
        val known = newIds.chunked(IDS_PER_QUERY).flatMap { trackDao.getTracks(it) }.associateBy { it.songId }
        val newTracks = newIds.mapNotNull { known[it]?.toTrack() }
        val albumIds = newTracks.mapTo(LinkedHashSet()) { it.toSong().albumId }
        val storedAlbums = albumIds.chunked(IDS_PER_QUERY).flatMap { musicDao.getAlbumsByIds(it) }.associateBy { it.id }
        val rows = libraryRowsOf(newTracks, storedAlbums, System.currentTimeMillis())
        albums.add(rows, albumPages + newTracks.mapNotNull { it.album?.browseId })
    }

    /** The tracks behind [songs]. One nothing is known about any more is made from its song. */
    private suspend fun tracksOf(songs: Collection<Song>): List<YouTubeTrack> =
        completed(songs.mapNotNull { it.toYouTubeTrack() }.distinctBy { it.videoId })

    /** What is known about [tracks], which a song or a queue only told a part of. */
    private suspend fun completed(tracks: Collection<YouTubeTrack>): List<YouTubeTrack> {
        if (tracks.isEmpty()) return emptyList()
        val known = knownTracks(tracks.map { YouTubeIds.songId(it.videoId) })
        return tracks.map { told ->
            val track = known[YouTubeIds.songId(told.videoId)] ?: return@map told
            // The player finds out the length of a song whose page didn't tell.
            if (track.durationMs > 0L) track else track.copy(durationMs = told.durationMs)
        }
    }

    private suspend fun knownTracks(ids: Collection<Long>): Map<Long, YouTubeTrack> {
        val tracks = LinkedHashMap<Long, YouTubeTrack>()
        val unknown = ArrayList<Long>()
        ids.forEach { id ->
            if (!YouTubeIds.isSongId(id)) return@forEach
            val shown = shownTrack(id)
            if (shown != null) tracks[id] = shown else unknown += id
        }
        unknown.chunked(IDS_PER_QUERY).forEach { batch ->
            trackDao.getTracks(batch).associateTo(tracks) { it.songId to it.toTrack() }
        }
        return tracks
    }

    private fun shownTrack(songId: Long): YouTubeTrack? = synchronized(shownTracks) { shownTracks[songId] }

    private suspend fun savedAmong(ids: Collection<Long>): Set<Long> =
        ids.chunked(IDS_PER_QUERY).flatMapTo(HashSet()) { musicDao.getStoredSongIds(it) }

    private fun youTubeIdsIn(songIds: Collection<String>): List<Long> =
        songIds.mapNotNull { id -> id.toLongOrNull()?.takeIf { YouTubeIds.isSongId(it) } }.distinct()

    private companion object {
        /** A few hours of browsing and radio. */
        const val MAX_SHOWN_TRACKS = 3_000

        /** Saved songs and others that something names count too, but are never deleted. */
        const val MAX_REMEMBERED_TRACKS = 5_000
        const val SPARE_TRACKS = 250

        val DAY_MS = TimeUnit.DAYS.toMillis(1)

        /** Under SQLite's limit of 999 bound values. */
        const val IDS_PER_QUERY = 900
    }
}
