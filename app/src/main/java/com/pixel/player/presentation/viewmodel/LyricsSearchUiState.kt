package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.repository.LyricsSearchResult
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

sealed interface LyricsSearchUiState {
    object Idle : LyricsSearchUiState
    object Loading : LyricsSearchUiState
    data class PickResult(val query: String, val results: ImmutableList<LyricsSearchResult>) : LyricsSearchUiState
    data class Success(val lyrics: Lyrics) : LyricsSearchUiState
    data class NotFound(
        val message: String,
        val allowManualSearch: Boolean = true,
        /** Names from the song's composer tag, to search for instead of its artist. */
        val composers: ImmutableList<String> = persistentListOf()
    ) : LyricsSearchUiState
    data class Error(val message: String, val query: String? = null) : LyricsSearchUiState
}
