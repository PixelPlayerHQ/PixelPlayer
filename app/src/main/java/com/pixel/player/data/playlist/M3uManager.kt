package com.pixel.player.data.playlist

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.pixel.player.R
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

internal const val MAX_M3U_BYTES = 8 * 1024 * 1024

data class M3uParseResult(
    val playlistId: String?,
    val songIds: List<String>,
    val unresolvedEntries: List<String>,
    val ambiguousEntries: List<String>,
) {
    /** The entries no single song could be found for. */
    val unmatchedEntries: List<String> get() = unresolvedEntries + ambiguousEntries
}

/** An M3U file matched to the library. [name] is null when the file has none. */
data class M3uFile(val name: String?, val content: M3uParseResult)

/** Finds songs by the locations a playlist file names them with. Build it once for many files. */
class M3uSongIndex(songs: List<Song>) {
    private class Location(val path: String, val songId: String)

    private val idsByLocation = HashMap<String, MutableList<String>>()
    private val locationsByFileName = HashMap<String, MutableList<Location>>()
    private val knownSongIds = HashSet<String>()

    init {
        for (song in songs) {
            knownSongIds += song.id
            for (location in arrayOf(song.path, song.contentUriString)) {
                if (location.isBlank()) continue
                val path = normalizeEntry(location)
                val ids = idsByLocation.getOrPut(path) { ArrayList(1) }
                if (song.id in ids) continue
                ids += song.id
                locationsByFileName.getOrPut(path.substringAfterLast('/')) { ArrayList(1) } += Location(path, song.id)
            }
        }
    }

    /**
     * The songs stored exactly at [entry], else those with its file name and most of its folders.
     * More than one fit equally well. The entry is taken as written first: a file name can really
     * contain "%20".
     *
     * @param exactOnly Leaves out songs that only have the same file name.
     */
    fun songIdsFor(entry: String, exactOnly: Boolean = false): List<String> {
        val written = normalizeEntry(entry)
        val decoded = decodeFilePath(written)
        val exact = idsByLocation[written] ?: idsByLocation[decoded]
        return when {
            exact != null -> exact
            exactOnly -> emptyList()
            else -> closestByFileName(written) ?: closestByFileName(decoded).orEmpty()
        }
    }

    fun hasSong(songId: String): Boolean = songId in knownSongIds

    private fun closestByFileName(path: String): List<String>? {
        val locations = locationsByFileName[path.substringAfterLast('/')] ?: return null
        if (locations.size == 1) return listOf(locations.single().songId)
        val sharedParts = locations.map { sharedParts(it.path, path) }
        val most = sharedParts.max()
        return locations.filterIndexed { index, _ -> sharedParts[index] == most }.map { it.songId }.distinct()
    }

    /** How many names, from the file name up through its folders, both paths have in common. */
    private fun sharedParts(a: String, b: String): Int {
        var shared = 0
        var endA = a.length
        var endB = b.length
        while (true) {
            val startA = a.lastIndexOf('/', endA - 1) + 1
            val startB = b.lastIndexOf('/', endB - 1) + 1
            val length = endA - startA
            if (length != endB - startB || !a.regionMatches(startA, b, startB, length, ignoreCase = true)) return shared
            shared++
            if (startA == 0 || startB == 0) return shared
            endA = startA - 1
            endB = startB - 1
        }
    }

    private fun normalizeEntry(value: String): String = value.trim().replace('\\', '/')
}

@Singleton
class M3uManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository
) {

    /** Reads the M3U file at [uri]. Throws when that fails. */
    suspend fun parseM3u(uri: Uri): M3uFile = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Provider returned no input stream")
        val text = stream.use { it.readPlaylistText(MAX_M3U_BYTES) }
            ?: throw UserTextException(userText(R.string.import_list_too_large), "Playlist file is too large")
        val displayName = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

        M3uFile(
            name = displayName?.let(::playlistNameFromFile),
            content = parseContent(text, M3uSongIndex(musicRepository.getAllSongsOnce())),
        )
    }

    fun generateM3u(playlist: Playlist, songs: List<Song>): String {
        return generateContent(playlist, songs)
    }

    companion object {
        private const val PLAYLIST_ID_MARKER = "#PIXELPLAYER-PLAYLIST-ID:"
        private const val SONG_ID_MARKER = "#PIXELPLAYER-SONG-ID:"

        fun parseContent(content: String, songs: M3uSongIndex, exactOnly: Boolean = false): M3uParseResult {
            var playlistId: String? = null
            var pendingSongId: String? = null
            val resolvedIds = mutableListOf<String>()
            val unresolved = mutableListOf<String>()
            val ambiguous = mutableListOf<String>()

            content.lineSequence().forEach { rawLine ->
                val line = rawLine.removePrefix("\uFEFF").trim()
                if (line.isBlank()) return@forEach
                if (line.startsWith(PLAYLIST_ID_MARKER)) {
                    playlistId = line.removePrefix(PLAYLIST_ID_MARKER)
                        .trim()
                        .takeIf { it.isNotBlank() && it.length <= 200 }
                    return@forEach
                }
                if (line.startsWith(SONG_ID_MARKER)) {
                    pendingSongId = line.removePrefix(SONG_ID_MARKER)
                        .trim()
                        .takeIf { it.isNotBlank() && it.length <= 200 }
                    return@forEach
                }
                if (line.startsWith('#')) return@forEach

                // Several CUE tracks share one file path, so their marker picks the exact song
                // before the path fallback, which would see them as ambiguous.
                val markedId = pendingSongId?.takeIf(songs::hasSong)
                pendingSongId = null
                val candidates = markedId?.let(::listOf) ?: songs.songIdsFor(line, exactOnly)
                when (candidates.size) {
                    1 -> resolvedIds += candidates.single()
                    0 -> unresolved += line
                    else -> ambiguous += line
                }
            }

            return M3uParseResult(
                playlistId = playlistId,
                songIds = resolvedIds.toList(),
                unresolvedEntries = unresolved,
                ambiguousEntries = ambiguous,
            )
        }

        fun generateContent(playlist: Playlist, songs: List<Song>): String {
            val sb = StringBuilder()
            sb.append("#EXTM3U\n")
            sb.append(PLAYLIST_ID_MARKER).append(playlist.id).append('\n')
            for (song in songs) {
                sb.append("#EXTINF:${song.duration / 1000},${song.artist} - ${song.title}\n")
                val location = song.path.takeIf { it.isNotBlank() } ?: song.contentUriString
                if (location.isNotBlank()) {
                    if (song.isCueTrack) sb.append(SONG_ID_MARKER).append(song.id).append('\n')
                    sb.append(location).append('\n')
                }
            }
            return sb.toString()
        }
    }
}
