package com.pixel.player.data.worker

import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.serializeArtistRefs
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.preferences.LocalAlbumGroupingSettings

/**
 * Turns scanned songs into the song, album, artist and cross-reference rows of the local library.
 *
 * One instance serves one scan, whose songs may come in several batches. The rows of a batch have
 * to be stored before the next one is indexed: an album is built from all of its tracks, and those
 * outside the batch are read from the database.
 */
internal class LocalScanIndexer private constructor(
    private val musicDao: MusicDao,
    private val artistDelimiters: List<String>,
    private val wordDelimiters: List<String>,
    private val extractFromTitle: Boolean,
    private val groupByAlbumArtist: Boolean,
    private val groupAlbumsByTitle: Boolean,
    private val rebuild: Boolean,
    storedAlbums: List<AlbumEntity>,
    storedArtistIds: List<Long>
) {
    private val storedAlbumsByTitle =
        storedAlbums.groupByTo(HashMap<String, MutableList<AlbumEntity>>()) { normalizedAlbumTitle(it.title) }
    private val albumIndex = LocalAlbumIndex(groupAlbumsByTitle, storedAlbums.map { it.id })
    private val knownArtistIds = storedArtistIds.toHashSet()
    private val rescannedSongIds = HashSet<Long>()

    suspend fun index(scannedSongs: List<ScannedSong>): IndexedSongs {
        addStoredAlbums(scannedSongs)

        val artistNames = LinkedHashMap<Long, String>()
        val crossRefs = ArrayList<SongArtistCrossRef>(scannedSongs.size)
        val songs = scannedSongs.map { indexSong(it, artistNames, crossRefs) }
        knownArtistIds += artistNames.keys

        val albums = mergeAlbumTracks(
            updated = songs,
            stored = if (rebuild) emptyList() else storedTracksOfAffectedAlbums(scannedSongs, songs),
            rescannedIds = rescannedSongIds
        ).groupBy(SongEntity::albumId).map { (albumId, tracks) -> buildAlbum(albumId, tracks) }
        scannedSongs.forEach { if (it.previousAlbumId != null) rescannedSongIds += it.entity.id }

        return IndexedSongs(
            songs = songs,
            albums = albums,
            // Storing them keeps the images and refreshes the counts of artists that exist already.
            artists = artistNames.map { (id, name) -> ArtistEntity(id = id, name = name, trackCount = 0) },
            crossRefs = crossRefs
        )
    }

    /** Lets the batch's songs join the stored albums that carry the same title. */
    private suspend fun addStoredAlbums(scannedSongs: List<ScannedSong>) {
        val albums = scannedSongs
            .mapTo(HashSet()) { normalizedAlbumTitle(it.entity.albumName) }
            .flatMap { title -> storedAlbumsByTitle.remove(title).orEmpty() }
        if (albums.isEmpty()) return
        val groupedByTrack = if (groupAlbumsByTitle) {
            albums.filter { buildTitleOnlyAlbumKey(it.title) == null }
        } else {
            albums
        }
        val sources = groupedByTrack.map { it.id }.chunked(ALBUM_ID_BATCH_SIZE)
            .flatMap { musicDao.getLocalAlbumGroupingSources(it) }
        albumIndex.addStored(albums, sources)
    }

    private fun indexSong(
        scannedSong: ScannedSong,
        artistNames: MutableMap<Long, String>,
        crossRefs: MutableList<SongArtistCrossRef>
    ): SongEntity {
        val song = scannedSong.entity
        fun artistId(name: String): Long = ArtistIds.forName(name).also { artistNames.putIfAbsent(it, name) }

        val artists = collectArtistNames(
            rawArtistNames = scannedSong.artistValues.ifEmpty { listOf(song.artistName) },
            title = song.title,
            artistDelimiters = artistDelimiters,
            wordDelimiters = wordDelimiters,
            extractFromTitle = extractFromTitle
        )
            .map(String::trim)
            .filter(String::isNotEmpty)
            .ifEmpty { listOf(song.artistName.trim().ifEmpty { "Unknown Artist" }) }
            .mapIndexed { index, name -> ArtistRef(id = artistId(name), name = name, isPrimary = index == 0) }
            .distinctBy { it.id }
        artists.mapTo(crossRefs) { SongArtistCrossRef(song.id, it.id, it.isPrimary) }

        return song.copy(
            artistId = artists.first().id,
            albumArtistId = primaryAlbumArtistName(song.albumArtist, artistDelimiters, wordDelimiters)
                ?.let(::artistId)
                ?: artists.first().id,
            albumId = albumIndex.idFor(song, scannedSong.mediaStoreAlbum),
            artistsJson = serializeArtistRefs(artists)
        )
    }

    /** The stored tracks of every album a song of this batch belongs to now or belonged to before. */
    private suspend fun storedTracksOfAffectedAlbums(
        scannedSongs: List<ScannedSong>,
        songs: List<SongEntity>
    ): List<SongEntity> {
        val albumIds = songs.mapTo(HashSet()) { it.albumId }
        scannedSongs.mapNotNullTo(albumIds) { it.previousAlbumId }
        return albumIds.chunked(ALBUM_ID_BATCH_SIZE)
            .flatMap { musicDao.getLocalSongsByAlbumIdsForSync(it) }
    }

    private fun buildAlbum(albumId: Long, tracks: List<SongEntity>): AlbumEntity {
        val songs = if (groupAlbumsByTitle) tracks.sortedBy(SongEntity::id) else tracks
        val firstSong = songs.first()
        val displayArtist = chooseAlbumDisplayArtist(songs, preferAlbumArtist = groupByAlbumArtist)
        return AlbumEntity(
            id = albumId,
            title = firstSong.albumName,
            artistName = displayArtist,
            artistId = resolveAlbumDisplayArtistId(
                displayArtist = displayArtist,
                songs = songs,
                knownArtistIds = knownArtistIds,
                artistDelimiters = artistDelimiters,
                wordDelimiters = wordDelimiters
            ),
            albumArtUriString = songs.firstNotNullOfOrNull { it.albumArtUriString },
            songCount = songs.size,
            dateAdded = firstSong.dateAdded,
            year = firstSong.year,
            albumArtist = songs
                .mapNotNull { song -> song.albumArtist?.takeIf { it.isNotBlank() } }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
        )
    }

    companion object {
        private const val ALBUM_ID_BATCH_SIZE = 500

        suspend fun create(
            musicDao: MusicDao,
            artistDelimiters: List<String>,
            wordDelimiters: List<String>,
            extractFromTitle: Boolean,
            groupByAlbumArtist: Boolean,
            albumGrouping: LocalAlbumGroupingSettings,
            rebuild: Boolean
        ): LocalScanIndexer {
            // Albums merged by title have to be split again when that grouping is switched off.
            val splitsAlbums = albumGrouping.requiresReindex && !albumGrouping.byTitle
            return LocalScanIndexer(
                musicDao = musicDao,
                artistDelimiters = artistDelimiters,
                wordDelimiters = wordDelimiters,
                extractFromTitle = extractFromTitle,
                groupByAlbumArtist = groupByAlbumArtist,
                groupAlbumsByTitle = albumGrouping.byTitle,
                rebuild = rebuild,
                storedAlbums = if (rebuild || splitsAlbums) emptyList() else musicDao.getLocalAlbumsForSync(),
                storedArtistIds = if (rebuild) emptyList() else musicDao.getAllArtistIds()
            )
        }
    }
}
