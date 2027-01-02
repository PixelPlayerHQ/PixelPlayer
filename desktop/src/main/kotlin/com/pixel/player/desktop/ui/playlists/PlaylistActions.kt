package com.pixel.player.desktop.ui.playlists

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.library.TrackColumn
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.TrackSort
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.WindowMode
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.Notice
import com.pixel.player.desktop.ui.screens.withoutCopies
import java.io.IOException
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What waits for a name or a choice. */
sealed interface PlaylistDialog {
    /** Which playlist gets [tracks]. */
    class Choose(val tracks: List<Track>) : PlaylistDialog

    /** A name for a new playlist with [tracks]. */
    class Create(val tracks: List<Track>, val name: String = "") : PlaylistDialog
    class Rename(val playlist: Playlist) : PlaylistDialog

    /** Songs of the library for [playlist]. */
    class PickSongs(val playlist: Playlist) : PlaylistDialog
}

/** What buttons, menus, keys and drops do with playlists. Says what happened where the screen doesn't show it. */
@Stable
class PlaylistActions(
    private val app: AppState,
    private val scope: CoroutineScope,
    /** The system's dialogs for an M3U file to read and for a place to write one. Null when cancelled. */
    private val pickFile: suspend () -> String?,
    private val pickTarget: suspend (name: String) -> String?,
) {
    private val playlists get() = app.library.playlists

    var dialog: PlaylistDialog? by mutableStateOf(null)
        private set

    fun dismiss() {
        dialog = null
    }

    fun choose(tracks: List<Track>) {
        dialog = PlaylistDialog.Choose(tracks)
    }

    /** Asks for the name of a new playlist with [tracks]. */
    fun startNew(tracks: List<Track> = emptyList(), name: String = "") {
        dialog = PlaylistDialog.Create(tracks, name)
    }

    fun pickSongs(playlist: Playlist) {
        dialog = PlaylistDialog.PickSongs(playlist)
    }

    fun startRename(playlist: Playlist) {
        dialog = PlaylistDialog.Rename(playlist)
    }

    /** Opens it, unless a player covers the library. */
    fun create(name: String, tracks: List<Track>) {
        dialog = null
        scope.launch {
            val id = playlists.create(name.trim(), tracks)
            if (app.mode == WindowMode.Library) app.go(Screen.Playlist(id)) else app.notices.show(Notice(Strings.addedTo(name.trim(), tracks.size)))
        }
    }

    fun rename(playlist: Playlist, name: String) {
        dialog = null
        if (name.trim() != playlist.name) scope.launch { playlists.rename(playlist.id, name.trim()) }
    }

    fun add(playlistId: Long, tracks: List<Track>, before: Long? = null) {
        dialog = null
        val playlist = playlists.state.value.all.firstOrNull { it.id == playlistId } ?: return
        if (tracks.isEmpty()) return
        scope.launch {
            val added = playlists.add(playlist.id, tracks, before)
            app.notices.show(
                if (added > 0) {
                    Notice(Strings.addedTo(playlist.name, added, known = tracks.size - added))
                } else {
                    Notice(Strings.alreadyIn(playlist.name, tracks.size), Strings.AddAgain) {
                        scope.launch { playlists.add(playlist.id, tracks, before, allowsCopies = true) }
                    }
                },
            )
        }
    }

    fun remove(playlistId: Long, rows: Set<Long>) {
        scope.launch {
            val removed = playlists.remove(playlistId, rows)
            app.notices.show(Notice(Strings.removedSongs(removed.size), Strings.Undo) { scope.launch { playlists.putBack(removed) } })
        }
    }

    fun move(playlistId: Long, rows: Set<Long>, before: Long?) {
        scope.launch { playlists.move(playlistId, rows, before) }
    }

    fun delete(playlist: Playlist) {
        scope.launch {
            playlists.delete(playlist.id)
            val screen = Screen.Playlist(playlist.id)
            val wasOpen = app.navigator.current.screen == screen
            if (wasOpen) app.go(Screen.Songs)
            app.notices.show(
                Notice(Strings.deleted(playlist.name), Strings.Undo) {
                    scope.launch {
                        playlists.restore(playlist.id)
                        if (wasOpen) app.go(screen)
                    }
                },
            )
        }
    }

    fun import() {
        scope.launch {
            val path = pickFile() ?: return@launch
            try {
                val result = playlists.importFrom(Path.of(path))
                app.go(Screen.Playlist(result.id))
                app.notices.show(Notice(Strings.imported(result.name, result.added, result.missing)))
            } catch (e: IOException) {
                System.err.println("Can't read $path: $e")
                app.notices.show(Notice(Strings.cannotReadPlaylist(path.substringAfterLast('/'))))
            }
        }
    }

    fun export(playlist: Playlist) {
        scope.launch {
            val path = pickTarget("${Host.current.fileName(playlist.name)}.m3u8") ?: return@launch
            try {
                playlists.exportTo(Path.of(path), playlist.id)
                app.notices.show(Notice(Strings.exported(path.substringAfterLast('/')), Strings.ShowFile) { app.showFile(path) })
            } catch (e: IOException) {
                System.err.println("Can't write $path: $e")
                app.notices.show(Notice(Strings.cannotWritePlaylist(path.substringAfterLast('/'))))
            }
        }
    }

    // Menus

    fun menuOf(playlist: Playlist): List<MenuEntry> {
        fun songs(action: (List<Track>) -> Unit): () -> Unit = {
            scope.launch { action(playlists.entries(playlist.id).map { it.track }) }
        }
        return buildList {
            add(MenuEntry.Title(playlist.name))
            if (playlist.trackCount > 0) {
                add(MenuEntry.Item(Strings.Play, glyph = Glyph.Play, onClick = songs { app.play(it, 0, playlist.name) }))
                add(MenuEntry.Item(Strings.Shuffle, glyph = Glyph.Shuffle, onClick = songs { app.playShuffled(it, playlist.name) }))
                add(MenuEntry.Item(Strings.PlayNext, glyph = Glyph.Queue, onClick = songs(app.player::playNext)))
                add(MenuEntry.Item(Strings.AddToQueue, glyph = Glyph.AddSong, onClick = songs(app.player::addToQueue)))
                addAll(app.servers.entriesFor { playlists.entries(playlist.id).map { it.track } })
                add(MenuEntry.Divider)
            }
            if (playlist.isFromServer) {
                add(MenuEntry.Item(Strings.ExportPlaylist, glyph = Glyph.Expand) { export(playlist) })
                return@buildList
            }
            add(MenuEntry.Item(Strings.Rename, glyph = Glyph.Edit) { startRename(playlist) })
            add(MenuEntry.Item(Strings.ExportPlaylist, glyph = Glyph.Expand) { export(playlist) })
            add(MenuEntry.Divider)
            add(MenuEntry.Item(Strings.DeletePlaylist, glyph = Glyph.Trash) { delete(playlist) })
        }
    }

    fun menuOf(list: SmartList): List<MenuEntry> {
        fun songs(action: (List<Track>) -> Unit): () -> Unit = { scope.launch { action(playlists.tracks(list)) } }
        val name = Strings.smartList(list)
        return listOf(
            MenuEntry.Title(name),
            MenuEntry.Item(Strings.Play, glyph = Glyph.Play, onClick = songs { app.play(it, 0, name) }),
            MenuEntry.Item(Strings.Shuffle, glyph = Glyph.Shuffle, onClick = songs { app.playShuffled(it, name) }),
            MenuEntry.Item(Strings.AddToQueue, glyph = Glyph.AddSong, onClick = songs(app.player::addToQueue)),
            MenuEntry.Item(Strings.SaveAsPlaylist, glyph = Glyph.Queue, onClick = songs { startNew(it, name) }),
        ) + app.servers.entriesFor { playlists.tracks(list) }
    }

    /** In the order of the screen that shows them. */
    private suspend fun songsOf(filter: TrackFilter): List<Track> = when (filter) {
        is TrackFilter.InFolder -> app.library.folder(filter.path).all
        is TrackFilter.OfAlbum -> app.library.tracks(sort = TrackSort(TrackColumn.TrackNumber), filter = filter).withoutCopies()
        else -> app.library.tracks(sort = TrackSort(TrackColumn.Album), filter = filter).withoutCopies()
    }

    /** For an album, an artist or a folder: everything that [filter] finds. */
    fun menuOf(title: String, filter: TrackFilter): List<MenuEntry> {
        fun songs(action: (List<Track>) -> Unit): () -> Unit = { scope.launch { action(songsOf(filter)) } }
        return listOf(
            MenuEntry.Title(title),
            MenuEntry.Item(Strings.Play, glyph = Glyph.Play, onClick = songs { app.play(it, 0, title) }),
            MenuEntry.Item(Strings.Shuffle, glyph = Glyph.Shuffle, onClick = songs { app.playShuffled(it, title) }),
            MenuEntry.Item(Strings.PlayNext, glyph = Glyph.Queue, onClick = songs(app.player::playNext)),
            MenuEntry.Item(Strings.AddToQueue, glyph = Glyph.AddSong, onClick = songs(app.player::addToQueue)),
            MenuEntry.Item(Strings.AddToPlaylist, glyph = Glyph.Add, onClick = songs(::choose)),
        ) + app.servers.entriesFor { songsOf(filter) }
    }
}
