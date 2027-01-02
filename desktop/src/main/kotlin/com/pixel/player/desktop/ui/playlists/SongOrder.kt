package com.pixel.player.desktop.ui.playlists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.library.PlaylistEntry
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.SongSort
import com.pixel.player.utils.foldedNameOrder

/** A click on a column sorts upwards, the next one downwards. The number brings back the order of the list itself. */
internal fun SongSort.next(column: SongColumn) = when {
    column == SongColumn.Added -> SongSort()
    column == this.column -> copy(isDescending = !isDescending)
    else -> SongSort(column, isDescending = false)
}

/** How a list that has an order of its own is sorted for now. It comes back with its screen and is not a setting. */
@Composable
internal fun rememberListSort() = rememberSaveable(
    saver = listSaver(
        save = { listOf(it.value.column.ordinal, if (it.value.isDescending) 1 else 0) },
        restore = { (column, descending) -> mutableStateOf(SongSort(SongColumn.entries[column], descending == 1)) },
    ),
) { mutableStateOf(SongSort()) }

/** Equal songs stay in the order of the list. */
internal fun List<PlaylistEntry>.sortedFor(sort: SongSort, favorites: Set<Long>): List<PlaylistEntry> {
    val names = foldedNameOrder()
    val order: Comparator<Track> = when (sort.column) {
        SongColumn.Added -> return this
        SongColumn.Title -> compareBy(names) { it.title }
        SongColumn.Artist -> compareBy(names) { it.artist }
        SongColumn.Album -> compareBy<Track, String>(names) { it.album }.thenBy { it.albumId }
        SongColumn.Year -> compareBy { it.year }
        SongColumn.Format -> compareBy({ it.format.codec }, { it.format.bitDepth }, { it.format.sampleRate })
        // Ascending puts the favorites first: that is what a click on the heart is for.
        SongColumn.Favorite -> compareBy { it.id !in favorites }
        SongColumn.Duration -> compareBy { it.durationMs }
    }
    val direction = if (sort.isDescending) order.reversed() else order
    return sortedWith { a, b -> direction.compare(a.track, b.track) }
}
