package com.pixel.player.data.youtube

import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.youtube.library.AlbumTitle
import com.pixel.player.data.youtube.library.OwnCopies
import com.pixel.player.data.youtube.library.YouTubeAlbums
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Finds the page on YouTube Music of an album in the library. */
class YouTubeAlbumFinder @Inject constructor(
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
) {
    /**
     * The browse id of the page for [album], whose songs in the library are [songs], or null when
     * YouTube Music doesn't have it. When one of them was saved from there its page is known, and
     * nothing is asked. Otherwise the album has to have one of the user's files on it. One whose
     * songs would stand in [album] comes before any other edition, then the one with the most files.
     *
     * @throws YouTubeException when YouTube Music doesn't answer.
     */
    suspend fun find(album: Album, songs: List<Song>): String? {
        library.get().albumPageOf(songs)?.let { return it }
        val files = songs.filter { SongSource.of(it) == SongSource.LOCAL }
        if (files.isEmpty()) return null
        val albumKey = AlbumTitle.albumKeyOf(album.title) ?: return null

        val artistKeys = OwnCopies.artistKeysOf(listOfNotNull(album.artist, album.albumArtist))
        val artist = album.albumArtist?.takeIf { it.isNotBlank() } ?: album.artist
        val query = if (artistKeys.isEmpty()) album.title else "$artist ${album.title}"
        val candidates = catalog.get().search(query, YouTubeSearchFilter.ALBUMS).items
            .filterIsInstance<YouTubeAlbum>()
            .filter { candidate ->
                AlbumTitle.albumKeyOf(candidate.title) == albumKey && candidate.isByOneOf(artistKeys)
            }
            .distinctBy { it.browseId }
            .take(MAX_CANDIDATES)
        return bestOf(load(candidates), album, files)
    }

    /** A compilation in the library can be by anyone, then its songs alone decide. */
    private fun YouTubeAlbum.isByOneOf(artistKeys: Set<String>): Boolean =
        artistKeys.isEmpty() || artists.isEmpty() ||
            OwnCopies.artistKeysOf(artists.map { it.name }).any { it in artistKeys }

    /** A page that can't be loaded only matters when no other one is there. */
    private suspend fun load(candidates: List<YouTubeAlbum>): List<YouTubeCollectionPage> = coroutineScope {
        val pages = candidates.map { candidate ->
            async {
                try {
                    Result.success(catalog.get().wholeCollection(candidate.browseId))
                } catch (e: YouTubeException) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        val loaded = pages.mapNotNull { it.getOrNull() }
        if (loaded.isEmpty()) pages.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        loaded
    }

    private suspend fun bestOf(pages: List<YouTubeCollectionPage>, album: Album, files: List<Song>): String? =
        withContext(Dispatchers.Default) {
            // The last track the user has tells more about the length of the album than how many there are.
            val trackCount = maxOf(files.size, files.maxOf { it.trackNumber })
            pages.map { page -> page to OwnCopies.find(page.tracks, files).values.distinctBy { it.id }.size }
                .filter { (_, ownCount) -> ownCount > 0 }
                .maxWithOrNull(
                    compareBy<Pair<YouTubeCollectionPage, Int>> { (page, _) -> page.belongsTo(album) }
                        .thenBy { (_, ownCount) -> ownCount }
                        .thenByDescending { (page, _) -> abs(page.tracks.size - trackCount) }
                )
                ?.first?.header?.id
        }

    /** Whether songs saved from this page are put into [album], as [YouTubeAlbums] decides it. */
    private fun YouTubeCollectionPage.belongsTo(album: Album): Boolean =
        AlbumTitle.keyOf(header.title) == AlbumTitle.keyOf(album.title) && OwnCopies.isAlbumBy(
            names = listOfNotNull(album.artist, album.albumArtist),
            albumArtist = albumRef()?.artist,
            trackArtists = { tracks.flatMap { track -> track.artists.map { it.name } } }
        )

    private companion object {
        /** Further results are rarely the album, and every one is a page to load. */
        const val MAX_CANDIDATES = 5
    }
}
