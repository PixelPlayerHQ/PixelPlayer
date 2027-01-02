package com.pixel.player.desktop.library

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.model.Track
import java.io.IOException
import java.nio.file.Path
import kotlinx.coroutines.flow.StateFlow

/**
 * The playlists and what was played. Both belong to songs and not to files: a song that is gone for
 * a while keeps its places and its plays, and they are back with it.
 */
interface Playlists {
    val state: StateFlow<PlaylistsState>

    /** The id of the new playlist. */
    suspend fun create(name: String, tracks: List<Track> = emptyList()): Long
    suspend fun rename(id: Long, name: String)

    /** [restore] brings it back as it was, until the app is closed. */
    suspend fun delete(id: Long)
    suspend fun restore(id: Long)

    /** The songs that are in the library now, in the order of the playlist. */
    suspend fun entries(id: Long): List<PlaylistEntry>

    /**
     * Puts [tracks] in front of the entry [before], or at the end. Returns how many were added: songs
     * that the playlist has already are left out unless [allowsCopies].
     */
    suspend fun add(id: Long, tracks: List<Track>, before: Long? = null, allowsCopies: Boolean = false): Int
    suspend fun remove(id: Long, entries: Set<Long>): RemovedEntries
    suspend fun putBack(removed: RemovedEntries)

    /** Puts [entries] in their present order in front of the entry [before], or at the end. */
    suspend fun move(id: Long, entries: Set<Long>, before: Long?)

    suspend fun tracks(list: SmartList): List<Track>
    suspend fun addPlay(track: Track)

    /** Makes a playlist from an M3U file. */
    @Throws(IOException::class)
    suspend fun importFrom(file: Path): ImportedPlaylist

    /** Writes an M3U8 file, also with the songs that are not in the library now. Songs in the same music folder as [file] get relative paths. */
    @Throws(IOException::class)
    suspend fun exportTo(file: Path, id: Long)
}

@Immutable
data class PlaylistsState(
    /** In the order in which they were made. */
    val all: List<Playlist> = emptyList(),
    /** Goes up whenever a playlist or a song in one changed. */
    val revision: Int = 0,
)

/** Counts only songs that are in the library now. [awayCount] are the others. */
@Immutable
data class Playlist(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val durationMs: Long,
    /** The first songs with a cover, one of each album, [MAX_COVERS] at most. */
    val coverTrackIds: List<Long>,
    val awayCount: Int = 0,
    /** Kept in step with the server it is from. It can't be changed here. */
    val isFromServer: Boolean = false,
) {
    companion object {
        const val MAX_COVERS = 4
        const val MAX_NAME_LENGTH = 64
    }
}

/** One place in a playlist. [id] tells two places with the same song apart. */
@Immutable
data class PlaylistEntry(val id: Long, val track: Track)

/** What [Playlists.remove] took out, for [Playlists.putBack]. */
class RemovedEntries internal constructor(internal val playlistId: Long, internal val rows: List<Row>) {
    internal class Row(val id: Long, val position: Int, val path: String)

    val size: Int get() = rows.size
}

/** Lists that make themselves from the library and the plays. */
enum class SmartList { RecentlyAdded, RecentlyPlayed, MostPlayed }

/** [missing] are entries of the file that are no song of the library. */
class ImportedPlaylist(val id: Long, val name: String, val added: Int, val missing: Int)
