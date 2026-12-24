package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Song
import dagger.hilt.android.scopes.ViewModelScoped
import java.util.ArrayDeque
import javax.inject.Inject
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Moves through the folder tree of [PlayerUiState.musicFolders] and keeps the open folder current. */
@ViewModelScoped
class FolderNavigationStateHolder @Inject constructor() {
    fun setFoldersPlaylistViewState(
        isPlaylistView: Boolean,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit)
    ) {
        updateUiState { currentState ->
            if (currentState.isFoldersPlaylistView == isPlaylistView) {
                return@updateUiState currentState
            }
            currentState.copy(
                isFoldersPlaylistView = isPlaylistView,
                currentFolderPath = null,
                currentFolder = null
            )
        }
    }

    /** Opens the folder at [path], if the tree has it. [cachedSongs] are the songs known by id. */
    fun open(state: PlayerUiState, path: String, cachedSongs: Map<String, Song>): PlayerUiState {
        val folder = findFolder(path, state.musicFolders) ?: return state
        return state.showing(folder.withSongs(cachedSongs))
    }

    fun openRoot(state: PlayerUiState): PlayerUiState = state.showing(null)

    /** Opens the folder that lists the open one, or the root. */
    fun goBack(state: PlayerUiState, cachedSongs: Map<String, Song>): PlayerUiState {
        val path = state.currentFolderPath ?: return state
        return state.showing(closestParent(path, state.musicFolders)?.withSongs(cachedSongs))
    }

    /**
     * Takes the open folder from the current tree, for a tree that was loaded or changed. A folder
     * that is gone gives way to the closest parent that is left. The songs already loaded stay
     * until [openFolderSongs] has the new ones.
     */
    fun followTree(state: PlayerUiState): PlayerUiState {
        val path = state.currentFolderPath ?: return state
        val folder = findFolder(path, state.musicFolders) ?: closestParent(path, state.musicFolders)
        val loadedSongs = state.currentFolder?.songs.orEmpty().associateBy { it.id }
        return state.showing(folder?.withSongs(loadedSongs))
    }

    /** The songs of the open folder, again whenever one of them changes or is removed. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun openFolderSongs(
        uiState: Flow<PlayerUiState>,
        loadSongs: (songIds: List<String>) -> Flow<List<Song>>
    ): Flow<LoadedFolderSongs> = uiState
        .map { it.currentFolder }
        .distinctUntilChanged { old, new -> old === new }
        .map { folder -> folder?.let { LoadedFolderSongs(it.path, it.songIds(), emptyList()) } }
        .distinctUntilChanged()
        .flatMapLatest { request ->
            if (request == null || request.requestedIds.isEmpty()) return@flatMapLatest flowOf(null)
            loadSongs(request.requestedIds)
                .distinctUntilChanged()
                .conflate()
                .map { songs -> request.copy(songs = songs) }
        }
        .filterNotNull()

    fun withLoadedSongs(state: PlayerUiState, loaded: LoadedFolderSongs): PlayerUiState {
        val folder = state.currentFolder ?: return state
        if (folder.path != loaded.path || folder.songIds() != loaded.requestedIds) return state
        return state.copy(currentFolder = folder.copy(songs = loaded.songs.toImmutableList()))
    }

    private fun PlayerUiState.showing(folder: MusicFolder?): PlayerUiState =
        copy(currentFolderPath = folder?.path, currentFolder = folder)

    private fun MusicFolder.songIds(): List<String> = songs.map { it.id }

    // The folder tree only holds title-only stubs. Swapping in the full songs that are already
    // known lets a metadata sort show its final order from the first frame.
    private fun MusicFolder.withSongs(songsById: Map<String, Song>): MusicFolder {
        if (songs.isEmpty() || songsById.isEmpty()) return this
        return copy(songs = songs.map { stub -> songsById[stub.id] ?: stub }.toImmutableList())
    }

    private fun findFolder(path: String, folders: List<MusicFolder>): MusicFolder? {
        val queue = ArrayDeque(folders)
        while (queue.isNotEmpty()) {
            val folder = queue.remove()
            if (folder.path == path) return folder
            queue.addAll(folder.subFolders)
        }
        return null
    }

    // Goes by the tree rather than the path alone: the entry for songs directly in the storage
    // root has the root's path but doesn't list the folders in it.
    private fun closestParent(path: String, folders: List<MusicFolder>): MusicFolder? {
        var parent: MusicFolder? = null
        var level = folders
        while (true) {
            parent = level.firstOrNull { it.subFolders.isNotEmpty() && path.startsWith("${it.path}/") } ?: return parent
            level = parent.subFolders
        }
    }
}

/** The [songs] found for the [requestedIds] of the folder at [path]. */
data class LoadedFolderSongs(
    val path: String,
    val requestedIds: List<String>,
    val songs: List<Song>
)
