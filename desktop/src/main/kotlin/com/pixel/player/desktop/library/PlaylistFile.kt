package com.pixel.player.desktop.library

import com.pixel.player.data.playlist.decodeFilePath
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.model.Track
import com.pixel.player.utils.foldText
import java.nio.file.Path
import java.text.Normalizer
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.math.abs

/** An M3U file as it is written. [name] is null when the file says none. */
internal class PlaylistFile(val name: String?, val entries: List<Entry>) {
    /** [info] is the "Artist - Title" of `#EXTINF`, empty without one. [durationSeconds] is 0 when unknown. */
    class Entry(val location: String, val info: String, val durationSeconds: Long)

    /** What [write] makes an entry of. Without a [track] there is only the place of the file to tell. */
    class Song(val path: String, val track: Track?)

    companion object {
        fun parse(text: String): PlaylistFile {
            var name: String? = null
            var info = ""
            var duration = 0L
            val entries = ArrayList<Entry>()
            for (raw in text.removePrefix("\uFEFF").lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() -> Unit
                    line.startsWith("#PLAYLIST:", ignoreCase = true) -> name = line.substringAfter(':').trim().ifEmpty { null }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val facts = line.substringAfter(':')
                        info = facts.substringAfter(',', "").trim()
                        // Attributes can follow the number: "215 tvg-id=…".
                        duration = facts.substringBefore(',').trim().substringBefore(' ').toDoubleOrNull()?.toLong()?.coerceAtLeast(0) ?: 0
                    }
                    line.startsWith('#') -> Unit
                    else -> {
                        entries += Entry(line, info, duration)
                        info = ""
                        duration = 0
                    }
                }
            }
            return PlaylistFile(name, entries)
        }

        /**
         * The text of an M3U8 file called [file]. What lies in the same one of [musicFolders] as the
         * file is written relative to it, so that both can move together, also to another system. All
         * else is absolute.
         */
        fun write(file: Path, name: String, songs: List<Song>, musicFolders: List<String>): String = buildString {
            val target = file.toAbsolutePath().normalize()
            val shared = musicFolders.filter { isInFolder(target.invariantSeparatorsPathString, it) }
            append("#EXTM3U\n#PLAYLIST:").append(name.onOneLine()).append('\n')
            for (song in songs) {
                if (song.track != null) {
                    append("#EXTINF:").append((song.track.durationMs + 500) / 1000).append(',')
                    append(infoOf(song.track).onOneLine()).append('\n')
                }
                val isRelative = shared.any { isInFolder(song.path, it) }
                val location = if (isRelative) {
                    target.parent.relativize(Path.of(song.path)).invariantSeparatorsPathString
                } else {
                    song.path.replace('/', Host.current.separator)
                }
                // Otherwise it would be a comment.
                if (location.startsWith('#')) append("./")
                append(location).append('\n')
            }
        }

        private fun String.onOneLine() = replace('\n', ' ').replace('\r', ' ')
    }
}

private fun infoOf(track: Track): String {
    val artist = track.artist.split(';').joinToString(", ") { it.trim() }
    return if (artist.isEmpty()) track.title else "$artist - ${track.title}"
}

/** Finds the songs that the entries of a playlist file in [folder] stand for. */
internal class SongFinder(private val folder: String, tracks: List<Track>) {
    private val byPath = HashMap<String, MutableList<Track>>(tracks.size * 2)
    private val byName = HashMap<String, MutableList<Track>>()
    private val byInfo = HashMap<String, MutableList<Track>>()

    init {
        for (track in tracks) {
            val path = key(track.path)
            byPath.getOrPut(path) { ArrayList(1) } += track
            byName.getOrPut(path.substringAfterLast('/')) { ArrayList(1) } += track
            byInfo.getOrPut(foldText(infoOf(track))) { ArrayList(1) } += track
        }
    }

    /** The song at that place, else the one with the same file name and folders, else the one with the same tags. */
    fun find(entry: PlaylistFile.Entry): Track? {
        // As it is written first: the name of a file can have a percent sign or a backslash in it.
        val written = entry.location
        val paths = listOf(written, decodeFilePath(written), decodeFilePath(written).replace('\\', '/')).distinct()
        return at(written)
            ?: paths.firstNotNullOfOrNull { at(absolute(it)) }
            ?: paths.firstNotNullOfOrNull { closest(key(it), entry) }
            ?: byInfo[foldText(entry.info)]?.closestTo(entry.durationSeconds)
    }

    /** Where cases make a difference, there can be another song that differs in nothing else. */
    private fun at(path: String): Track? = byPath[key(path)]?.let { songs -> songs.firstOrNull { it.path == path } ?: songs.first() }

    private fun closest(path: String, entry: PlaylistFile.Entry): Track? {
        val candidates = byName[path.substringAfterLast('/')] ?: return null
        val shared = candidates.associateWith { sharedParts(key(it.path), path) }
        val most = shared.values.max()
        // "01.mp3" alone says nothing. Then the title has to be the same too, where the file has one.
        val info = foldText(entry.info)
        return candidates.filter { shared[it] == most && (most > 1 || info.isEmpty() || foldText(it.title) in info) }
            .closestTo(entry.durationSeconds)
    }

    private fun List<Track>.closestTo(seconds: Long): Track? =
        if (seconds == 0L) firstOrNull() else minByOrNull { abs(it.durationMs / 1000 - seconds) }

    /** How many names at their ends two paths have in common. */
    private fun sharedParts(a: String, b: String): Int =
        a.split('/').asReversed().zip(b.split('/').asReversed()).takeWhile { (x, y) -> x == y }.size

    private fun absolute(path: String): String {
        val drive = DRIVE.find(folder)?.value.orEmpty()
        val whole = when {
            DRIVE.containsMatchIn(path) -> path
            // "file:///C:/Music" without its beginning.
            path.startsWith('/') && DRIVE.containsMatchIn(path.drop(1)) -> path.drop(1)
            path.startsWith("//") -> path
            path.startsWith('/') -> drive + path
            else -> "$folder/$path"
        }
        val root = if (whole.startsWith("//")) "//" else if (whole.startsWith('/')) "/" else ""
        val parts = ArrayList<String>()
        for (part in whole.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts += part
            }
        }
        return parts.joinToString("/", prefix = root)
    }

    /**
     * The file system of macOS takes both spellings of "é" and both cases for the same file, that of
     * Windows both cases. A playlist from there has to be found on Linux too.
     */
    private fun key(path: String): String = Normalizer.normalize(path, Normalizer.Form.NFC).lowercase()

    private companion object {
        val DRIVE = Regex("^[A-Za-z]:(?=/)")
    }
}
