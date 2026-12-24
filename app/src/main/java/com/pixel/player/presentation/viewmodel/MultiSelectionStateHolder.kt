package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * State holder for multi-selection functionality in LibraryScreen tabs.
 *
 * Selection order is maintained - the first selected song is at index 0,
 * subsequent selections are appended in the order they were selected.
 */
@Singleton
class MultiSelectionStateHolder @Inject constructor() {

    private val _selectedSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    
    /**
     * Immutable flow of selected songs, preserving selection order.
     */
    val selectedSongs: StateFlow<ImmutableList<Song>> = _selectedSongs.asStateFlow()
    
    /**
     * Set of selected song IDs for efficient lookup.
     */
    private val _selectedSongIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedSongIds: StateFlow<Set<String>> = _selectedSongIds.asStateFlow()
    
    /**
     * Whether selection mode is currently active (at least one song selected).
     */
    private val _isSelectionMode = MutableStateFlow(false)
    val isSelectionMode: StateFlow<Boolean> = _isSelectionMode.asStateFlow()
    
    /**
     * Current count of selected songs.
     */
    private val _selectedCount = MutableStateFlow(0)
    val selectedCount: StateFlow<Int> = _selectedCount.asStateFlow()

    /** Position of every selected song, by its id: rows ask for theirs while the list scrolls. */
    private var positions: Map<String, Int> = emptyMap()

    /**
     * The selection as it was before the current drag-to-select gesture changed it, so songs the
     * drag deselects and then gives back keep their place in the order. Every drag starts with the
     * long press that toggles its first song, and any change other than a drag step resets this.
     */
    private var dragSelectionOrigin: Selection? = null

    /**
     * Toggles the selection state of a song.
     * If already selected, removes it. If not selected, adds it to the end.
     *
     * @param song The song to toggle
     */
    fun toggleSelection(song: Song) {
        val current = _selectedSongs.value
        updateState(if (isSelected(song.id)) current.filter { it.id != song.id } else current + song)
    }

    /**
     * Selects all songs from the provided list.
     * Previously selected songs that are in the new list maintain their position.
     * New songs are appended in their list order.
     *
     * @param songs The complete list of songs to select
     */
    fun selectAll(songs: List<Song>) {
        updateState(_selectedSongs.value + songs)
    }

    /**
     * [selectAll] for as many songs as a library has: puts the new selection together off the main
     * thread. Does nothing when the selection was cleared in the meantime.
     */
    suspend fun selectAllLoaded(songs: List<Song>) {
        while (true) {
            val current = _selectedSongs.value
            if (current.isEmpty()) return
            val selection = withContext(Dispatchers.Default) { selectionOf(current + songs) }
            if (_selectedSongs.value === current) return updateState(selection)
        }
    }

    /**
     * Replaces any previous selection with a resolved album/artist song set.
     * Duplicate IDs are removed while the first occurrence and its order are retained.
     */
    fun replaceSelection(songs: List<Song>) {
        updateState(songs.distinctBy { it.id })
    }

    /**
     * Applies one step of a drag-to-select gesture as a single state update.
     * Songs in [deselect] are removed first. Songs in [select] that were selected before the drag
     * started (a deselecting drag that is dragged back) return to their old place in the order;
     * the others are appended in the given order, so selection badges follow the finger.
     *
     * @param select Songs the drag has just selected
     * @param deselect Songs the drag has just deselected
     */
    fun applyDragSelection(select: List<Song>, deselect: List<Song>) {
        if (select.isEmpty() && deselect.isEmpty()) return
        val current = _selectedSongs.value
        val origin = dragSelectionOrigin ?: Selection(current, positions)
        val removedIds = deselect.mapTo(hashSetOf()) { it.id }
        val addedIds = select.mapTo(hashSetOf()) { it.id }
        fun isKept(song: Song) = song.id in positions && song.id !in removedIds

        // Songs selected before the drag keep their relative order; songs the drag added follow.
        val songs = origin.songs.filterTo(ArrayList(current.size + select.size)) { isKept(it) || it.id in addedIds }
        current.filterTo(songs) { it.id !in origin.positions && isKept(it) }
        select.filterTo(songs) { it.id !in origin.positions && (it.id !in positions || it.id in removedIds) }

        val selection = selectionOf(songs)
        if (selection.positions.keys != positions.keys) updateState(selection)
        dragSelectionOrigin = origin
    }

    /**
     * Clears all selected songs, exiting selection mode.
     */
    fun clearSelection() {
        updateState(emptyList())
    }

    /**
     * Checks if a song is currently selected.
     *
     * @param songId The ID of the song to check
     * @return True if the song is selected, false otherwise
     */
    fun isSelected(songId: String): Boolean {
        return songId in positions
    }

    /**
     * Gets the selection index (1-based) of a song for display purposes.
     * Returns null if the song is not selected.
     *
     * @param songId The ID of the song
     * @return 1-based selection index, or null if not selected
     */
    fun getSelectionIndex(songId: String): Int? {
        return positions[songId]?.plus(1)
    }

    private class Selection(val songs: ImmutableList<Song>, val positions: Map<String, Int>)

    /** [songs] without repeated ones. */
    private fun selectionOf(songs: List<Song>): Selection {
        val positions = LinkedHashMap<String, Int>(songs.size * 2)
        val unique = songs.filter { positions.putIfAbsent(it.id, positions.size) == null }
        return Selection(unique.toImmutableList(), positions)
    }

    private fun updateState(songs: List<Song>) = updateState(selectionOf(songs))

    /**
     * Updates all state flows atomically.
     */
    private fun updateState(selection: Selection) {
        dragSelectionOrigin = null
        positions = selection.positions
        _selectedSongs.value = selection.songs
        _selectedSongIds.value = selection.positions.keys
        _selectedCount.value = selection.songs.size
        _isSelectionMode.value = selection.songs.isNotEmpty()
    }
}
