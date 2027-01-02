package com.pixel.player.desktop.library

import com.pixel.player.data.playlist.playlistNameFromFile
import com.pixel.player.data.playlist.readPlaylistText
import com.pixel.player.desktop.model.Track
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class PlaylistsImpl(private val library: LibraryIndex) : Playlists {
    private val index = library.playlists
    private val refreshing = Mutex()

    private val mutableState = MutableStateFlow(PlaylistsState())
    override val state: StateFlow<PlaylistsState> = mutableState.asStateFlow()

    private val mutablePlays = MutableStateFlow(0)
    override val plays: StateFlow<Int> = mutablePlays.asStateFlow()

    suspend fun open() {
        index.cleanUp()
        refresh()
    }

    /** Reads the playlists again. Also for whoever changed the songs of the library. */
    suspend fun refresh() = refreshing.withLock {
        val playlists = index.playlists()
        mutableState.update { PlaylistsState(playlists, it.revision + 1) }
    }

    override suspend fun create(name: String, tracks: List<Track>): Long = index.create(name, tracks).also { refresh() }

    override suspend fun rename(id: Long, name: String) {
        index.rename(id, name)
        refresh()
    }

    override suspend fun delete(id: Long) {
        index.setDeleted(id, true)
        refresh()
    }

    override suspend fun restore(id: Long) {
        index.setDeleted(id, false)
        refresh()
    }

    override suspend fun entries(id: Long): List<PlaylistEntry> = index.entries(id)

    override suspend fun add(id: Long, tracks: List<Track>, before: Long?, allowsCopies: Boolean): Int =
        index.add(id, tracks, before, allowsCopies).also { if (it > 0) refresh() }

    override suspend fun remove(id: Long, entries: Set<Long>): RemovedEntries = index.remove(id, entries).also { refresh() }

    override suspend fun putBack(removed: RemovedEntries) {
        index.putBack(removed)
        refresh()
    }

    override suspend fun move(id: Long, entries: Set<Long>, before: Long?) {
        index.move(id, entries, before)
        refresh()
    }

    override suspend fun tracks(list: SmartList): List<Track> = index.tracks(list, if (list == SmartList.RecentlyAdded) NEW_SONGS else PLAYED_SONGS)

    override suspend fun addPlay(track: Track) {
        index.addPlay(track.path, System.currentTimeMillis())
        mutablePlays.update { it + 1 }
    }

    override suspend fun importFrom(file: Path): ImportedPlaylist {
        val (text, folder) = withContext(Dispatchers.IO) {
            val text = Files.newInputStream(file).use { it.readPlaylistText(MAX_FILE_BYTES) }
            // Links are followed here, as they are for the music folders.
            (text ?: throw IOException("$file is too large for a playlist")) to file.toRealPath().parent.toString()
        }
        val tracks = library.tracks("", TrackSort(), TrackFilter.All)
        val (content, songs) = withContext(Dispatchers.Default) {
            val content = PlaylistFile.parse(text)
            val finder = SongFinder(folder, tracks)
            content to content.entries.mapNotNull(finder::find)
        }
        val name = (content.name ?: playlistNameFromFile(file.fileName.toString()) ?: file.fileName.toString()).take(Playlist.MAX_NAME_LENGTH)
        return ImportedPlaylist(create(name, songs), name, added = songs.size, missing = content.entries.size - songs.size)
    }

    override suspend fun exportTo(file: Path, id: Long) {
        val playlist = state.value.all.firstOrNull { it.id == id } ?: return
        val tracks = entries(id).map { it.track }
        val folders = library.folders().map { it.path }
        withContext(Dispatchers.IO) {
            val target = file.toAbsolutePath().let { it.parent.toRealPath().resolve(it.fileName) }
            val draft = Files.createTempFile(target.parent, ".playlist", null)
            try {
                Files.writeString(draft, PlaylistFile.write(target, playlist.name, tracks, folders))
                Files.move(draft, target, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(draft)
            }
        }
    }

    private companion object {
        const val NEW_SONGS = 30
        const val PLAYED_SONGS = 100
        const val MAX_FILE_BYTES = 8 shl 20
    }
}
