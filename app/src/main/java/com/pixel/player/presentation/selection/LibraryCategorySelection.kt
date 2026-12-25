package com.pixel.player.presentation.selection

import androidx.compose.runtime.mutableStateOf
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.LibraryTabId
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** What is selected in the library's Albums, Artists and Genres tabs, in the order of selection. */
internal class LibraryCategorySelection {
    val albums = mutableStateOf<ImmutableList<Album>>(persistentListOf())
    val artists = mutableStateOf<ImmutableList<Artist>>(persistentListOf())
    val genres = mutableStateOf<ImmutableList<Genre>>(persistentListOf())

    /** The tab that songs, playlists or the above are selected in, or null before one is shown. */
    var tab: LibraryTabId? = null
}
