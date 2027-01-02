package com.pixel.player.desktop.preview

import com.pixel.player.desktop.library.ImportedPlaylist
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.library.PlaylistEntry
import com.pixel.player.desktop.library.Playlists
import com.pixel.player.desktop.library.PlaylistsState
import com.pixel.player.desktop.library.RemovedEntries
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.model.Track
import java.nio.file.Path
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The four playlists of the design, in memory. What the real ones do is in `PlaylistsTest`. */
class SamplePlaylists(private val library: SampleLibrary) : Playlists {
    private class Content(val name: String, val entries: List<PlaylistEntry>, val isDeleted: Boolean = false)

    private val contents = LinkedHashMap<Long, Content>()
    private var nextId = 1L
    private val played = ArrayList<Track>()
    val exported = ArrayList<Path>()

    override val state = MutableStateFlow(PlaylistsState())
    override val plays = MutableStateFlow(0)

    init {
        put("Your Mix", 4, 1, 2, 10, 16, 5, 0, 19, 33, 23, 32)
        put("Late night", 34, 22, 14, 28, 24, 8, 6, 23)
        put("On the road", 6, 25, 0, 21, 19, 30, 33, 28, 10)
        put("Focus", 17, 2, 4, 31, 1, 38, 83)
        played += listOf(5, 16, 34, 2, 5, 17, 5, 16).map { id -> library.all.first { it.id == id.toLong() } }
        publish()
    }

    private fun put(name: String, vararg ids: Int) {
        contents[nextId++] = Content(name, entriesOf(ids.map { id -> library.all.first { it.id == id.toLong() } }))
    }

    private fun entriesOf(tracks: List<Track>) = tracks.map { PlaylistEntry(nextId++, it) }

    private fun publish() = state.update { before ->
        val all = contents.filterValues { !it.isDeleted }.map { (id, content) ->
            val tracks = content.entries.map { it.track }
            val covers = tracks.filter { it.hasCover }.distinctBy { it.albumId }.take(Playlist.MAX_COVERS).map { it.id }
            Playlist(id, content.name, tracks.size, tracks.sumOf { it.durationMs }, covers)
        }
        PlaylistsState(all, before.revision + 1)
    }

    private fun change(id: Long, change: (List<PlaylistEntry>) -> List<PlaylistEntry>) {
        contents[id] = contents.getValue(id).let { Content(it.name, change(it.entries)) }
        publish()
    }

    override suspend fun create(name: String, tracks: List<Track>): Long {
        val id = nextId++
        contents[id] = Content(name, entriesOf(tracks))
        publish()
        return id
    }

    override suspend fun rename(id: Long, name: String) {
        contents[id] = Content(name, contents.getValue(id).entries)
        publish()
    }

    override suspend fun delete(id: Long) = setDeleted(id, true)
    override suspend fun restore(id: Long) = setDeleted(id, false)

    private fun setDeleted(id: Long, isDeleted: Boolean) {
        contents[id] = contents.getValue(id).let { Content(it.name, it.entries, isDeleted) }
        publish()
    }

    override suspend fun entries(id: Long) = contents[id]?.entries.orEmpty()

    override suspend fun add(id: Long, tracks: List<Track>, before: Long?, allowsCopies: Boolean): Int {
        val known = contents.getValue(id).entries.mapTo(HashSet()) { it.track.id }
        val added = entriesOf(if (allowsCopies) tracks else tracks.filter { known.add(it.id) })
        change(id) { entries ->
            val at = entries.indexOfFirst { it.id == before }.let { if (it < 0) entries.size else it }
            entries.take(at) + added + entries.drop(at)
        }
        return added.size
    }

    private var lastRemoved = emptyList<PlaylistEntry>()

    override suspend fun remove(id: Long, entries: Set<Long>): RemovedEntries {
        lastRemoved = contents.getValue(id).entries
        change(id) { all -> all.filter { it.id !in entries } }
        return RemovedEntries(id, entries.map { RemovedEntries.Row(it, 0, "") })
    }

    override suspend fun putBack(removed: RemovedEntries) = change(removed.playlistId) { lastRemoved }

    override suspend fun move(id: Long, entries: Set<Long>, before: Long?) = change(id) { all ->
        val (moved, others) = all.partition { it.id in entries }
        val target = all.drop(all.indexOfFirst { it.id == before }.let { if (it < 0) all.size else it }).firstOrNull { it.id !in entries }
        val at = if (target == null) others.size else others.indexOf(target)
        others.take(at) + moved + others.drop(at)
    }

    override suspend fun tracks(list: SmartList): List<Track> = when (list) {
        SmartList.RecentlyAdded -> library.all
        SmartList.RecentlyPlayed -> played.asReversed().distinct()
        SmartList.MostPlayed -> played.groupBy { it }.entries.sortedByDescending { it.value.size }.map { it.key }
    }

    override suspend fun addPlay(track: Track) {
        played += track
        plays.value++
    }

    override suspend fun importFrom(file: Path): ImportedPlaylist {
        val tracks = library.all.take(3)
        return ImportedPlaylist(create("Imported", tracks), "Imported", tracks.size, missing = 2)
    }

    override suspend fun exportTo(file: Path, id: Long) {
        exported.add(file)
    }
}
