package com.pixel.player.desktop.ui

import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.ui.components.MenuEntry

/**
 * The menu of one song or of a selection, whose songs are in the order of the screen. [onRemove]
 * takes them out of the playlist that they are shown in.
 */
fun AppState.songMenu(tracks: List<Track>, onRemove: (() -> Unit)? = null): List<MenuEntry> {
    val single = tracks.singleOrNull()
    val favorites = library.state.value.favorites
    return buildList {
        add(MenuEntry.Title(single?.title ?: Strings.selected(tracks.size)))
        add(MenuEntry.Item(Strings.PlayNext) { player.playNext(tracks) })
        add(MenuEntry.Item(Strings.AddToQueue) { player.addToQueue(tracks) })
        add(MenuEntry.Item(Strings.AddToPlaylist) { playlists.choose(tracks) })
        if (onRemove != null) add(MenuEntry.Item(Strings.RemoveFromPlaylist, onClick = onRemove))
        if (single == null) return@buildList
        add(MenuEntry.Divider)
        if (single.album.isNotEmpty()) add(MenuEntry.Item(Strings.GoToAlbum) { go(Screen.Album(single.albumId)) })
        if (single.artist.isNotEmpty()) add(MenuEntry.Item(Strings.GoToArtist) { go(Screen.Artist(single.artist)) })
        val favorite = if (single.id in favorites) Strings.RemoveFromFavorites else Strings.AddToFavorites
        add(MenuEntry.Item(favorite) { toggleFavorite(single.id) })
        add(MenuEntry.Divider)
        add(MenuEntry.Item(Strings.SongInfo) { info = single })
        add(MenuEntry.Item(Strings.ShowInFinder) { showInFinder(single.path) })
    }
}
