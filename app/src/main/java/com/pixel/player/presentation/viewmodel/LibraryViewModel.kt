package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryStateHolder: LibraryStateHolder
) : ViewModel() {

    // The paging flows turn database rows into models where they are cached: off the main thread.
    private val pagingScope = viewModelScope + Dispatchers.Default

    val songsPagingFlow = libraryStateHolder.songsPagingFlow.cachedIn(pagingScope)

    val albumsPagingFlow = libraryStateHolder.albumsPagingFlow.cachedIn(pagingScope)

    val artistsPagingFlow = libraryStateHolder.artistsPagingFlow.cachedIn(pagingScope)

    val favoritesPagingFlow = libraryStateHolder.favoritesPagingFlow.cachedIn(pagingScope)

    val favoriteSongCountFlow = libraryStateHolder.favoriteSongCountFlow

    val isLoadingLibrary = libraryStateHolder.isLoadingLibrary
}
