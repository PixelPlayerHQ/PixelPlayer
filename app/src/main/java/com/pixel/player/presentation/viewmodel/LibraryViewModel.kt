package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.lifecycle.ViewModel
import com.pixel.player.data.model.Artist
import com.pixel.player.data.repository.ArtistImageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryStateHolder: LibraryStateHolder,
    private val artistImageRepository: ArtistImageRepository
) : ViewModel() {

    // The paging flows turn database rows into models where they are cached: off the main thread.
    private val pagingScope = viewModelScope + Dispatchers.Default

    val songsPagingFlow = libraryStateHolder.songsPagingFlow.cachedIn(pagingScope)

    val albumsPagingFlow = libraryStateHolder.albumsPagingFlow.cachedIn(pagingScope)

    val artistsPagingFlow = libraryStateHolder.artistsPagingFlow.cachedIn(pagingScope)

    /** Looks up the images the artists on screen are missing, until it is cancelled. */
    suspend fun findArtistImages(visibleArtists: Flow<List<Artist>>) =
        artistImageRepository.findImagesOf(visibleArtists)

    val favoritesPagingFlow = libraryStateHolder.favoritesPagingFlow.cachedIn(pagingScope)

    val favoriteSongCountFlow = libraryStateHolder.favoriteSongCountFlow

    val isLoadingLibrary = libraryStateHolder.isLoadingLibrary
}
