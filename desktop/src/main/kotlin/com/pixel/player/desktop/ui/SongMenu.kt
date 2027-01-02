package com.pixel.player.desktop.ui

import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.isOnServer
import com.pixel.player.desktop.ui.components.Glyph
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
        add(MenuEntry.Item(Strings.PlayNext, glyph = Glyph.Queue) { player.playNext(tracks) })
        add(MenuEntry.Item(Strings.AddToQueue, glyph = Glyph.AddSong) { player.addToQueue(tracks) })
        add(MenuEntry.Item(Strings.AddToPlaylist, glyph = Glyph.Add) { playlists.choose(tracks) })
        addAll(servers.entriesFor(tracks))
        if (onRemove != null) add(MenuEntry.Item(Strings.RemoveFromPlaylist, glyph = Glyph.Minus, onClick = onRemove))
        if (single == null) return@buildList
        add(MenuEntry.Divider)
        if (single.album.isNotEmpty()) add(MenuEntry.Item(Strings.GoToAlbum, glyph = Glyph.Albums) { go(Screen.Album(single.albumId)) })
        if (single.artist.isNotEmpty()) add(MenuEntry.Item(Strings.GoToArtist, glyph = Glyph.Artists) { go(Screen.Artist(single.artist)) })
        val favorite = if (single.id in favorites) Strings.RemoveFromFavorites else Strings.AddToFavorites
        add(MenuEntry.Item(favorite, glyph = Glyph.Heart) { toggleFavorite(single.id) })
        add(MenuEntry.Divider)
        if (single.id == player.state.value.current?.id) {
            add(MenuEntry.Item(Strings.SearchLyrics, glyph = Glyph.Lyrics) { searchLyrics(single) })
            add(MenuEntry.Item(Strings.SleepTimer, glyph = Glyph.Moon) { openSleepTimer(menus.lastAnchor) })
        }
        add(MenuEntry.Item(Strings.SongInfo, glyph = Glyph.Info) { info = single })
        if (!single.isOnServer) add(MenuEntry.Item(Strings.ShowInFinder, glyph = Glyph.Folders) { showInFinder(single.path) })
    }
}
