package com.pixel.player.data.model

import androidx.compose.runtime.Immutable

@Immutable
enum class SearchFilterType(
    /** The most songs a search with this filter lists. */
    val songLimit: Int = 0
) {
    ALL(songLimit = 100),
    SONGS(songLimit = 1_000),
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
    LYRICS(songLimit = 100)
}
