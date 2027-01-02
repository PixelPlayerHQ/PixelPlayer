package com.pixel.player.desktop.library

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.pixel.player.data.model.Lyrics
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Artist
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Servers
import kotlinx.coroutines.flow.StateFlow

/**
 * The music folders and servers, their index on disk and everything read from it. All answers are
 * about one source at a time: the files of this computer, or the server chosen with [Servers.select].
 */
interface Library {
    val state: StateFlow<LibraryState>
    val playlists: Playlists
    val servers: Servers

    /** Adds a folder, scans it and keeps watching it. Files are only ever read. */
    fun addFolder(path: String)
    fun removeFolder(path: String)
    fun rescan()

    /** The music folders that can't be opened now: on a drive that is not there, or locked by macOS. */
    suspend fun unreadableFolders(): Set<String>

    /** Songs in [sort] order whose title, artist, album or genre match every word of [query]. */
    suspend fun tracks(query: String = "", sort: TrackSort = TrackSort(), filter: TrackFilter = TrackFilter.All): List<Track>
    /** What is in the folder at [path]. Null for the music folders themselves. */
    suspend fun folder(path: String?): FolderContent
    suspend fun albums(query: String = ""): List<Album>
    suspend fun artists(query: String = ""): List<Artist>
    suspend fun track(id: Long): Track?

    suspend fun setFavorite(trackId: Long, favorite: Boolean)

    /** A .lrc or .ttml file next to the song, what its server has, or else the lyrics in its tags. */
    suspend fun lyrics(track: Track): Lyrics?
}

@Immutable
data class LibraryState(
    /** The server that is shown, or 0 for the files of this computer. */
    val source: Long = 0,
    val folders: List<String> = emptyList(),
    val trackCount: Int = 0,
    val favorites: Set<Long> = emptySet(),
    /** Null when no scan runs. */
    val scan: ScanProgress? = null,
    /** Goes up whenever the index changed, so that screens load again. */
    val revision: Int = 0,
    /** False until the index was opened, so that the first-run screen does not flash up. */
    val isReady: Boolean = false,
)

@Immutable
data class ScanProgress(val done: Int, val total: Int)

enum class TrackColumn { Title, Artist, Album, Year, Duration, Added, TrackNumber }
data class TrackSort(val column: TrackColumn = TrackColumn.Title, val descending: Boolean = false)

sealed interface TrackFilter {
    data object All : TrackFilter
    data object Favorites : TrackFilter
    data class OfAlbum(val albumId: Long) : TrackFilter
    data class OfArtist(val name: String) : TrackFilter
    /** Everything below the folder, however deep. */
    data class InFolder(val path: String) : TrackFilter
    /** Songs of a server that are kept on this computer. */
    data object Downloaded : TrackFilter
}

/** Square covers, cropped and scaled on the way in and kept in a cache with a fixed limit in bytes. */
interface Covers {
    /**
     * What is in memory for this size now, so that a list draws it without a frame of delay.
     *
     * Rows get exactly [sizePx]. Anything larger comes in one of three fixed sizes, so that resizing
     * the window does not load again: draw those with FilterQuality.Medium. A cover that is smaller
     * than asked for is not enlarged.
     */
    fun cached(trackId: Long, sizePx: Int): ImageBitmap?
    suspend fun load(trackId: Long, sizePx: Int): ImageBitmap?

    /**
     * Gives back one bitmap from [cached], [load] or [backdrop] that is not drawn again. It is then
     * freed as soon as it leaves the cache; without this call that waits for the garbage collector.
     * `rememberCover` takes care of it.
     */
    fun release(image: ImageBitmap)

    /** A small, strongly blurred version for backdrops. */
    suspend fun backdrop(trackId: Long): ImageBitmap?

    /** ARGB seed colour for the theme, or null when the cover is grey or missing. */
    suspend fun seedColor(trackId: Long): Int?

    /** Whether the cover is a circle on a flat or transparent background, such as a record. */
    suspend fun isRoundCover(trackId: Long): Boolean
}
