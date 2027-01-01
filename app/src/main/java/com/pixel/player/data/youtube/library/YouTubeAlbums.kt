package com.pixel.player.data.youtube.library

import androidx.room.withTransaction
import com.pixel.player.data.database.LocalAlbumMatch
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.SavedYouTubeTrack
import com.pixel.player.data.database.toSong
import com.pixel.player.data.database.toTrack
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stream.CloudLibrary
import com.pixel.player.data.youtube.YouTubeIds
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Puts the saved songs of a YouTube Music album into the user's own album when the library has
 * files of it: one of the same edition (see [AlbumTitle]) by the same artist. Without such files
 * they have an album of their own.
 *
 * A song the user's album has a file of as well isn't put next to it. It leaves the library when
 * nothing names it, and otherwise has its place in its own album.
 *
 * All of this follows only from what the library holds and is never stored, so it comes out right
 * again after every scan, tag edit, removal or restore that [placeAll] runs after. Until then the
 * songs stay in the album they are in, which the database keeps for them.
 */
class YouTubeAlbums @Inject constructor(
    private val database: PixelPlayerDatabase,
    private val userPreferences: dagger.Lazy<UserPreferencesRepository>,
    private val mixPreferences: dagger.Lazy<MixPreferences>
) {
    private val musicDao = database.musicDao()
    private val trackDao = database.youTubeTrackDao()

    /** Stores [rows], the songs of the albums [browseIds] among them in the right album at once. */
    internal suspend fun add(rows: CloudLibrary?, browseIds: Collection<String>) = database.withTransaction {
        if (rows != null) {
            musicDao.incrementalSyncMusicData(
                songs = rows.songs,
                albums = rows.albums.toList(),
                artists = rows.artists.values.toList(),
                crossRefs = rows.crossRefs,
                deletedSongIds = emptyList()
            )
        }
        place(browseIds.distinct().chunked(IDS_PER_QUERY).flatMap { trackDao.getSavedTracksOfAlbums(it) })
    }

    /** Looks at every saved song again, after local songs were added, changed or removed. */
    suspend fun placeAll() = database.withTransaction { place(trackDao.getSavedTracksWithAlbum()) }

    private suspend fun place(saved: List<SavedYouTubeTrack>) {
        if (saved.isEmpty()) return
        val albums = saved.groupBy { checkNotNull(it.track.albumBrowseId) }
        val ownAlbums = findOwnAlbums(albums)
        val copies = findCopies(albums.filterKeys { it in ownAlbums }, ownAlbums)
        val unused = withoutUses(copies)

        // The albums that songs leave, each with the ones they go to.
        val newAlbumIds = HashMap<Long, MutableSet<Long>>()
        for ((browseId, tracks) in albums) {
            val own = ownAlbums[browseId]
            val (inOwnAlbum, apart) = tracks.filter { it.track.songId !in unused }
                .partition { own != null && it.track.songId !in copies }
            if (own != null) move(inOwnAlbum, own.id, own.title, newAlbumIds)
            if (apart.isNotEmpty()) {
                val song = apart.first().track.toTrack().toSong()
                if (apart.any { it.albumId != song.albumId }) addAlbumOf(song, apart.maxOf { it.dateAdded })
                move(apart, song.albumId, song.album, newAlbumIds)
            }
        }
        for ((songId, song) in unused) newAlbumIds.getOrPut(song.albumId) { HashSet() } += copies.getValue(songId).id
        if (unused.isNotEmpty()) musicDao.deleteSongsAndRelatedData(unused.keys.toList())
        if (newAlbumIds.isEmpty()) return

        (newAlbumIds.keys + newAlbumIds.values.flatten()).distinct().chunked(IDS_PER_QUERY)
            .forEach { musicDao.refreshAlbumSongCountsByIds(it) }
        musicDao.deleteOrphanedAlbums()
        followAlbums(newAlbumIds)
    }

    /** The user's album for each of [albums], by browse id. Albums without one are left out. */
    private suspend fun findOwnAlbums(albums: Map<String, List<SavedYouTubeTrack>>): Map<String, LocalAlbumMatch> {
        val titleKeys = albums.mapValues { (_, tracks) -> tracks.first().track.albumTitle?.let(AlbumTitle::keyOf) }
        val candidates = titleKeys.values.filterNotNull().distinct().chunked(IDS_PER_QUERY)
            .flatMap { musicDao.getLocalAlbumsByTitleKeys(it) }
            .groupBy { it.titleKey }
        val found = HashMap<String, LocalAlbumMatch>()
        for ((browseId, tracks) in albums) {
            candidates[titleKeys[browseId]].orEmpty()
                .filter { it.isBySameArtistAs(tracks) }
                .maxWithOrNull(compareBy<LocalAlbumMatch> { it.localSongCount }.thenByDescending { it.id })
                ?.let { found[browseId] = it }
        }
        return found
    }

    /** The songs of [albums] that the user's album has a file of, by id with that album. */
    private suspend fun findCopies(
        albums: Map<String, List<SavedYouTubeTrack>>,
        ownAlbums: Map<String, LocalAlbumMatch>
    ): Map<Long, LocalAlbumMatch> {
        val tracks = albums.mapValues { (_, saved) -> saved.map { it.track.toTrack() } }
        val files: Map<Long, List<Song>> = tracks.values.flatten()
            .flatMapTo(LinkedHashSet(), OwnCopies::titleKeysOf)
            .chunked(IDS_PER_QUERY)
            .flatMap { musicDao.getLocalSongsByTitleKeys(it) }
            .map { it.toSong() }
            .groupBy { it.albumId }
        val copies = HashMap<Long, LocalAlbumMatch>()
        for ((browseId, albumTracks) in tracks) {
            val own = ownAlbums.getValue(browseId)
            OwnCopies.find(albumTracks, files[own.id].orEmpty()).keys.associateTo(copies) { YouTubeIds.songId(it) to own }
        }
        return copies
    }

    /**
     * Those of [copies] that nothing names. A song that was just saved isn't among them: the like,
     * the playlist or the download it was saved for is only stored after it.
     */
    private suspend fun withoutUses(copies: Map<Long, LocalAlbumMatch>): Map<Long, SavedYouTubeTrack> {
        if (copies.isEmpty()) return emptyMap()
        val now = System.currentTimeMillis()
        val settled = copies.keys.chunked(IDS_PER_QUERY).flatMap { trackDao.getSavedTracks(it) }
            .filter { now - it.dateAdded !in 0 until JUST_SAVED_MS }
            .associateBy { it.track.songId }
        if (settled.isEmpty()) return emptyMap()
        val used = settled.keys.chunked(IDS_PER_QUERY).flatMapTo(HashSet()) { trackDao.getUsedIds(it) }
        val preferences = userPreferences.get()
        preferences.homePinsFlow.first().mapNotNullTo(used) { (it as? HomePin.Song)?.id?.toLongOrNull() }
        preferences.getLastPlaybackQueueSnapshotOnce()?.items?.mapNotNullTo(used) { it.mediaId.toLongOrNull() }
        mixPreferences.get().mixExclusions().songIds.mapNotNullTo(used) { it.toLongOrNull() }
        return settled - used
    }

    private suspend fun move(
        songs: List<SavedYouTubeTrack>,
        albumId: Long,
        title: String,
        newAlbumIds: MutableMap<Long, MutableSet<Long>>
    ) {
        val moving = songs.filter { it.albumId != albumId }
        moving.map { it.track.songId }.chunked(IDS_PER_QUERY).forEach { musicDao.moveSongsToAlbum(it, albumId, title) }
        moving.forEach { newAlbumIds.getOrPut(it.albumId) { HashSet() } += albumId }
    }

    /** The album [song] has on YouTube Music, unless it has a row already. */
    private suspend fun addAlbumOf(song: Song, dateAdded: Long) {
        if (musicDao.getAlbumsByIds(listOf(song.albumId)).isNotEmpty()) return
        musicDao.insertAlbums(listOf(albumRowOf(song.copy(dateAdded = dateAdded))))
    }

    /**
     * Lets what the user chose for an album follow its songs once none is left in it. This comes
     * before the transaction is complete: when the process dies in between, the songs are moved to
     * the same albums the next time, and the choices are there already.
     */
    private suspend fun followAlbums(newAlbumIds: Map<Long, Set<Long>>) {
        val remainingIds = newAlbumIds.keys.chunked(IDS_PER_QUERY)
            .flatMap { musicDao.getAlbumsByIds(it) }
            .mapTo(HashSet()) { it.id }
        val leftAlbums = newAlbumIds.filterKeys { it !in remainingIds }
        if (leftAlbums.isEmpty()) return
        mixPreferences.get().moveExcludedAlbums(leftAlbums)
        userPreferences.get().movePinnedAlbums(leftAlbums)
    }

    private fun LocalAlbumMatch.isBySameArtistAs(tracks: List<SavedYouTubeTrack>): Boolean = OwnCopies.isAlbumBy(
        names = listOfNotNull(artistName, albumArtist),
        albumArtist = tracks.firstNotNullOfOrNull { it.track.albumArtist },
        trackArtists = { tracks.flatMap { saved -> saved.track.toTrack().artists.map { it.name } } }
    )

    private companion object {
        /** Under SQLite's limit of 999 bound values. */
        const val IDS_PER_QUERY = 900
        val JUST_SAVED_MS = TimeUnit.MINUTES.toMillis(10)
    }
}
