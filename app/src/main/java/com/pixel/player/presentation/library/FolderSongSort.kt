package com.pixel.player.presentation.library

import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.Song
import com.pixel.player.utils.foldedNameOrder

/**
 * Orders the songs listed inside a folder by one of [SortOption.FOLDER_SONGS].
 *
 * Only the primary key follows the option's direction; equal keys always fall back to the same
 * ascending order, so a direction flip never shuffles ties. Album based sorts keep every album in
 * disc and track order. Track number sorts keep songs without a track number last in both
 * directions. Any option outside [SortOption.FOLDER_SONGS] sorts by title (A-Z).
 */
internal fun sortFolderSongs(songs: List<Song>, option: SortOption): List<Song> {
    if (songs.size < 2) return songs
    return songs.sortedWith(FolderSongOrders().forOption(option))
}

/** The orders of one sort, which share the folded names. */
private class FolderSongOrders {
    private val names = foldedNameOrder()

    private val title: Comparator<Song> = compareBy<Song, String>(names) { it.title }.thenByArtistAndId()

    // Albums that share a name stay apart; each one keeps the disc and track order of Album detail.
    private val albumTracks: Comparator<Song> = compareBy<Song, String>(names) { it.album }
        .thenBy { it.albumId }
        .thenBy { it.discNumber ?: 1 }
        .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
        .then(title)

    // Songs without a track number stay last whichever way the numbered ones run, and same-named
    // albums stay apart by albumId.
    private val numberedFirst: Comparator<Song> = compareBy { if (it.trackNumber > 0) 0 else 1 }
    private val albumThenTitle: Comparator<Song> = compareBy<Song, String>(names) { it.album }
        .thenBy { it.albumId }
        .then(title)

    fun forOption(option: SortOption): Comparator<Song> = when (option) {
        SortOption.FolderSongTitleZA ->
            compareByDescending<Song, String>(names) { it.title }.thenByArtistAndId()
        SortOption.FolderSongFilenameAZ -> compareBy<Song, String>(names) { it.fileName() }.then(title)
        SortOption.FolderSongFilenameZA -> compareByDescending<Song, String>(names) { it.fileName() }.then(title)
        SortOption.FolderSongArtist -> compareBy<Song, String>(names) { it.artist }.then(albumTracks)
        SortOption.FolderSongArtistDesc -> compareByDescending<Song, String>(names) { it.artist }.then(albumTracks)
        SortOption.FolderSongAlbum -> albumTracks
        SortOption.FolderSongAlbumDesc -> compareByDescending<Song, String>(names) { it.album }.then(albumTracks)
        SortOption.FolderSongAlbumArtist -> compareBy<Song, String>(names) { it.shownAlbumArtist() }.then(albumTracks)
        SortOption.FolderSongAlbumArtistDesc ->
            compareByDescending<Song, String>(names) { it.shownAlbumArtist() }.then(albumTracks)
        // Disc before track keeps a multi-disc album in playback order instead of interleaving discs.
        SortOption.FolderSongTrackNumber -> numberedFirst
            .thenBy { if (it.trackNumber > 0) it.discNumber ?: 1 else 0 }
            .thenBy { it.trackNumber.coerceAtLeast(0) }
            .then(albumThenTitle)
        SortOption.FolderSongTrackNumberDesc -> numberedFirst
            .thenByDescending { if (it.trackNumber > 0) it.discNumber ?: 1 else 0 }
            .thenByDescending { it.trackNumber.coerceAtLeast(0) }
            .then(albumThenTitle)
        SortOption.FolderSongDateAdded -> compareByDescending<Song> { it.dateAdded }.then(title)
        SortOption.FolderSongDateAddedAsc -> compareBy<Song> { it.dateAdded }.then(title)
        SortOption.FolderSongDateModified -> compareByDescending<Song> { it.dateModified }.then(title)
        SortOption.FolderSongDateModifiedAsc -> compareBy<Song> { it.dateModified }.then(title)
        SortOption.FolderSongDuration -> compareByDescending<Song> { it.duration }.then(title)
        SortOption.FolderSongDurationAsc -> compareBy<Song> { it.duration }.then(title)
        else -> title
    }

    private fun Comparator<Song>.thenByArtistAndId(): Comparator<Song> =
        thenBy(names) { it.artist }.thenBy { it.id }

    private fun Song.fileName(): String =
        path.substringAfterLast('/').substringAfterLast('\\').ifBlank { title }

    // Songs without an album artist tag sort under their track artist.
    private fun Song.shownAlbumArtist(): String = albumArtist?.takeIf { it.isNotBlank() } ?: artist
}
