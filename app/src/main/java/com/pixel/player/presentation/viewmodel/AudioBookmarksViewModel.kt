package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.database.AudioBookmarkEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.AudioBookmarkRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.components.player.BookmarkDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class AudioBookmarksViewModel @Inject constructor(
    private val bookmarkRepository: AudioBookmarkRepository,
    private val musicRepository: MusicRepository
) : ViewModel() {

    val allBookmarks: StateFlow<List<AudioBookmarkEntity>> = bookmarkRepository.getAllBookmarksFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun observeSongs(songIds: List<String>): Flow<List<Song>> =
        musicRepository.getSongsByIds(songIds)

    fun addBookmark(draft: BookmarkDraft, title: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val bookmark = AudioBookmarkEntity(
                songId = draft.songId,
                songTitle = draft.songTitle,
                artistName = draft.artistName,
                albumArtUri = draft.albumArtUri,
                title = title,
                timestampMs = draft.timestampMs
            )
            bookmarkRepository.insertBookmark(bookmark)
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            bookmarkRepository.deleteBookmark(id)
        }
    }

    fun deleteBookmarks(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            bookmarkRepository.deleteBookmarks(ids)
        }
    }

    private var relinkedBookmarks = false

    /**
     * Re-attaches bookmarks whose song id changed (rescan, or a restore before the library was
     * scanned) to the song's current id. Reads the library for each bookmark without a song, so
     * it runs once per visit and not on every return from a folder.
     */
    fun relinkOrphanedBookmarks() {
        if (relinkedBookmarks) return
        relinkedBookmarks = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { bookmarkRepository.relinkOrphanedBookmarks() }
                .onFailure { Timber.w(it, "Failed to relink orphaned bookmarks") }
        }
    }

    fun renameBookmark(id: Long, title: String) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val bookmark = bookmarkRepository.getBookmarkById(id) ?: return@launch
            bookmarkRepository.insertBookmark(bookmark.copy(title = trimmedTitle))
        }
    }
}
