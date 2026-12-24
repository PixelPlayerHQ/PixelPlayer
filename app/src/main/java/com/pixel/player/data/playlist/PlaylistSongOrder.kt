package com.pixel.player.data.playlist

import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.utils.foldedNameOrder

/** The stored order mode of a playlist that keeps the order its songs were put in. */
const val PLAYLIST_MANUAL_ORDER = "manual"

/** What a playlist with the order mode [storedMode] is sorted by, or null when it keeps its stored order. */
fun playlistSortOption(storedMode: String?): SortOption? =
    if (storedMode == null || storedMode == PLAYLIST_MANUAL_ORDER) {
        null
    } else {
        SortOption.fromStorageKey(storedMode, SortOption.SONGS, SortOption.SongTitleAZ)
    }

/** The order a playlist's page shows its songs in when they are sorted by [option]. */
fun List<Song>.sortedForPlaylist(option: SortOption): List<Song> {
    val nameOrder = foldedNameOrder()
    return when (option) {
        SortOption.SongTitleAZ -> sortedWith(
            compareBy<Song, String>(nameOrder) { it.title }
                .thenBy(nameOrder) { it.artist }
                .thenBy { it.id }
        )
        SortOption.SongTitleZA -> sortedWith(
            compareByDescending<Song, String>(nameOrder) { it.title }
                .thenBy(nameOrder) { it.artist }
                .thenBy { it.id }
        )
        SortOption.SongArtist -> sortedWith(
            compareBy<Song, String>(nameOrder) { it.artist }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongArtistDesc -> sortedWith(
            compareByDescending<Song, String>(nameOrder) { it.artist }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongAlbum -> sortedWith(
            compareBy<Song, String>(nameOrder) { it.album }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongAlbumDesc -> sortedWith(
            compareByDescending<Song, String>(nameOrder) { it.album }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDuration -> sortedWith(
            compareByDescending<Song> { it.duration }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDurationAsc -> sortedWith(
            compareBy<Song> { it.duration }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDateAdded -> sortedWith(
            compareByDescending<Song> { it.dateAdded }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDateAddedAsc -> sortedWith(
            compareBy<Song> { it.dateAdded }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDateModified -> sortedWith(
            compareByDescending<Song> { it.dateModified }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        SortOption.SongDateModifiedAsc -> sortedWith(
            compareBy<Song> { it.dateModified }
                .thenBy(nameOrder) { it.title }
                .thenBy { it.id }
        )
        else -> this
    }
}
