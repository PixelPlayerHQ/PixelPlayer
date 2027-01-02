package com.pixel.player.desktop.library

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.model.Track
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** What one folder holds: the folders in it that have songs, and the songs that lie in it themselves. */
@Immutable
class FolderContent(
    val folders: List<Folder>,
    val tracks: List<Track>,
    /** Every song below the folder, in the order of the screen: what is in its folders first. */
    val all: List<Track>,
    /** False for a folder on a drive that is not there now. Its songs are still known. */
    val isReachable: Boolean = true,
) {
    /** [trackCount] and [folderCount] are what lies in it directly. The covers can come from deeper down. */
    @Immutable
    data class Folder(val path: String, val name: String, val trackCount: Int, val folderCount: Int, val coverTrackIds: List<Long>)

    companion object {
        /** [tracks] is everything below [path], in any order. [pathOf] tells where each of them is. */
        fun of(path: String, tracks: List<Track>, isReachable: Boolean = true, pathOf: (Track) -> String = Track::path): FolderContent {
            val start = path.trimEnd('/').length + 1
            val all = tracks.sortedWith { a, b -> comparePaths(pathOf(a), pathOf(b), start) }
            val (here, below) = all.partition { pathOf(it).indexOf('/', start) < 0 }
            val folders = below.groupBy { track -> pathOf(track).let { it.substring(start, it.indexOf('/', start)) } }
                .map { (name, songs) -> folder(path.take(start - 1) + "/" + name, songs, pathOf) }
            return FolderContent(folders, here, all, isReachable)
        }

        /** The music folders themselves. One that lies in another one is shown there. */
        fun ofRoots(roots: List<Pair<String, List<Track>>>): FolderContent {
            val outer = roots.filter { (path) -> roots.none { (other) -> other != path && isInFolder(path, other) } }
            val contents = outer.map { (path, tracks) -> path to of(path, tracks) }
            return FolderContent(contents.map { (path, content) -> folder(path, content.all) }, emptyList(), contents.flatMap { it.second.all })
        }

        private fun folder(path: String, tracks: List<Track>, pathOf: (Track) -> String = Track::path): Folder {
            val start = path.trimEnd('/').length + 1
            val folders = HashSet<String>()
            for (track in tracks) pathOf(track).let { place -> place.indexOf('/', start).let { if (it >= 0) folders += place.substring(start, it) } }
            return Folder(
                path,
                path.substringAfterLast('/').ifEmpty { path },
                trackCount = tracks.count { pathOf(it).indexOf('/', start) < 0 },
                folderCount = folders.size,
                tracks.asSequence().filter { it.hasCover }.distinctBy { it.albumId }.take(FOLDER_COVERS).map { it.id }.toList(),
            )
        }

        private const val FOLDER_COVERS = 2
    }
}

/** Like the file managers: 2 before 10, without a difference between cases. Folders come before the files beside them. */
internal fun comparePaths(a: String, b: String, start: Int): Int {
    var from = start
    while (true) {
        val endA = a.indexOf('/', from)
        val endB = b.indexOf('/', from)
        if (endA < 0 != endB < 0) return if (endA < 0) 1 else -1
        val order = compareNames(a, from, if (endA < 0) a.length else endA, b, from, if (endB < 0) b.length else endB)
        if (order != 0) return order
        // "a" and "A", or "1" and "01".
        if (endA < 0 || endA != endB || !a.regionMatches(from, b, from, endA - from)) return a.compareTo(b)
        from = endA + 1
    }
}

private fun compareNames(a: String, startA: Int, endA: Int, b: String, startB: Int, endB: Int): Int {
    var i = startA
    var j = startB
    while (i < endA && j < endB) {
        if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
            while (i < endA && a[i] == '0') i++
            while (j < endB && b[j] == '0') j++
            val digitsA = i
            val digitsB = j
            while (i < endA && a[i].isAsciiDigit()) i++
            while (j < endB && b[j].isAsciiDigit()) j++
            val lengths = (i - digitsA) - (j - digitsB)
            if (lengths != 0) return lengths
            for (k in 0 until i - digitsA) if (a[digitsA + k] != b[digitsB + k]) return a[digitsA + k] - b[digitsB + k]
        } else {
            val order = a[i].lowercaseChar() - b[j].lowercaseChar()
            if (order != 0) return order
            i++
            j++
        }
    }
    return (endA - i) - (endB - j)
}

private fun Char.isAsciiDigit() = this in '0'..'9'

/** Opening it is the only sure test: macOS asks a person for some folders, such as Documents. */
internal fun canReadFolder(folder: String): Boolean = try {
    Files.newDirectoryStream(Path.of(folder)).use { true }
} catch (_: IOException) {
    false
}
