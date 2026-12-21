package com.theveloper.pixelplay.presentation.viewmodel

import android.os.Environment
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import dagger.hilt.android.scopes.ViewModelScoped
import java.io.File
import java.util.ArrayDeque
import javax.inject.Inject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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

    fun navigateToFolder(
        path: String,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
        onFolderChanged: (String) -> Unit
    ) {
        val storageRootPath = getUiState().folderSourceRootPath.ifBlank {
            Environment.getExternalStorageDirectory().path
        }
        if (path == storageRootPath) {
            updateUiState {
                it.copy(
                    currentFolderPath = null,
                    currentFolder = null
                )
            }
            return
        }

        val folder = findFolder(path, getUiState().musicFolders)
        if (folder != null) {
            updateUiState {
                it.copy(
                    currentFolderPath = path,
                    currentFolder = folder
                )
            }
            onFolderChanged(path)
        }
    }

    fun navigateBackFolder(
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
        onFolderChanged: (String) -> Unit
    ) {
        val state = getUiState()
        val currentFolder = state.currentFolder ?: return
        val parentPath = File(currentFolder.path).parent
        val sourceRoot = state.folderSourceRootPath.ifBlank {
            Environment.getExternalStorageDirectory().path
        }
        if (parentPath == null || parentPath == sourceRoot) {
            updateUiState {
                it.copy(
                    currentFolderPath = null,
                    currentFolder = null
                )
            }
            return
        }

        val parentFolder = findFolder(parentPath, state.musicFolders)
        updateUiState {
            it.copy(
                currentFolderPath = parentPath,
                currentFolder = parentFolder
            )
        }
        onFolderChanged(parentPath)
    }

    fun hydrateCurrentFolderSongsIfNeeded(
        scope: CoroutineScope,
        folderPath: String,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
        requiresHydration: (Song) -> Boolean,
        hydrateSongs: suspend (List<Song>) -> List<Song>
    ) {
        scope.launch {
            val currentFolder = getUiState().currentFolder ?: return@launch
            if (currentFolder.path != folderPath || currentFolder.songs.isEmpty()) return@launch
            val currentSongs = currentFolder.songs
            if (currentSongs.none(requiresHydration)) return@launch
            val hydratedSongs = hydrateSongs(currentSongs)
            if (hydratedSongs.isEmpty()) return@launch
            updateUiState { state ->
                if (state.currentFolder?.path != folderPath) return@updateUiState state
                state.copy(
                    currentFolder = state.currentFolder.copy(songs = hydratedSongs.toImmutableList())
                )
            }
        }
    }

    fun resolveUpdatedCurrentFolder(
        currentFolderPath: String?,
        existingCurrentFolder: MusicFolder?,
        updatedFolders: List<MusicFolder>
    ): MusicFolder? {
        if (currentFolderPath == null) return null

        val updatedFolder = findFolder(currentFolderPath, updatedFolders)
        if (updatedFolder == null) {
            return if (existingCurrentFolder != null && existingCurrentFolder.path == currentFolderPath) {
                existingCurrentFolder.copy(
                    songs = persistentListOf(),
                    subFolders = persistentListOf()
                )
            } else {
                null
            }
        }

        val existingHydratedById = existingCurrentFolder
            ?.takeIf { it.path == currentFolderPath }
            ?.songs
            ?.filter { it.contentUriString.isNotBlank() }
            ?.associateBy { it.id }
            .orEmpty()

        if (existingHydratedById.isEmpty() || updatedFolder.songs.none { it.contentUriString.isBlank() }) {
            return updatedFolder
        }

        val mergedSongs = updatedFolder.songs.map { updatedSong ->
            val existingHydrated = existingHydratedById[updatedSong.id]
            if (
                updatedSong.contentUriString.isBlank() &&
                existingHydrated != null &&
                existingHydrated.title == updatedSong.title &&
                existingHydrated.artist == updatedSong.artist &&
                existingHydrated.duration == updatedSong.duration &&
                existingHydrated.path == updatedSong.path
            ) {
                existingHydrated
            } else {
                updatedSong
            }
        }.toImmutableList()

        return updatedFolder.copy(songs = mergedSongs)
    }

    fun findFolder(path: String?, folders: List<MusicFolder>): MusicFolder? {
        if (path == null) return null
        val queue = ArrayDeque(folders)
        while (queue.isNotEmpty()) {
            val folder = queue.remove()
            if (folder.path == path) return folder
            queue.addAll(folder.subFolders)
        }
        return null
    }
}

internal fun sortSongsForFolderView(songs: List<Song>, sortOption: SortOption): List<Song> {
    return when (sortOption) {
        SortOption.FolderNameZA -> songs.sortedWith(
            compareByDescending<Song> { it.title.lowercase() }
                .thenBy { it.artist.lowercase() }
                .thenBy { it.id }
        )
        else -> songs.sortedWith(
            compareBy<Song> { it.title.lowercase() }
                .thenBy { it.artist.lowercase() }
                .thenBy { it.id }
        )
    }
}

internal fun MusicFolder.collectAllFolderSongs(): List<Song> {
    return songs + subFolders.flatMap { it.collectAllFolderSongs() }
}
