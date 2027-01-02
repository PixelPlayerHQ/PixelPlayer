package com.pixel.player.desktop.library

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

/** A music file on disk. [coverPath] is the cover image next to it, [coverStamp] changes with that image. */
internal class FoundFile(
    val path: String,
    val size: Long,
    val modifiedNs: Long,
    val createdMs: Long,
    val coverPath: String?,
    val coverStamp: Long,
)

/** [unreadable] are folders that exist in part or not at all now; what was known in them is still valid. */
internal class FoundFiles(val files: List<FoundFile>, val unreadable: List<String>) {
    fun couldNotRead(path: String): Boolean = unreadable.any { isInFolder(path, it) }
}

internal fun isInFolder(path: String, folder: String): Boolean =
    path == folder || path.startsWith(folder) && (folder.endsWith('/') || path[folder.length] == '/')

/** Lists the music under [folder]. Hidden files are left out, and links are not followed. */
internal fun findMusic(folder: String): FoundFiles {
    val files = ArrayList<FoundFile>()
    val unreadable = ArrayList<String>()
    Files.walkFileTree(Path.of(folder), MusicVisitor(folder, files, unreadable))
    return FoundFiles(files, unreadable)
}

private class MusicVisitor(
    private val root: String,
    private val files: MutableList<FoundFile>,
    private val unreadable: MutableList<String>,
) : SimpleFileVisitor<Path>() {
    private class Folder {
        val songs = ArrayList<Pair<Path, BasicFileAttributes>>()
        var cover: Pair<Path, BasicFileAttributes>? = null
        var coverRank = Int.MAX_VALUE
    }

    private val open = ArrayDeque<Folder>()

    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (isHidden(dir) && dir.toString() != root) return FileVisitResult.SKIP_SUBTREE
        open.addLast(Folder())
        return FileVisitResult.CONTINUE
    }

    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (!attrs.isRegularFile || isHidden(file)) return FileVisitResult.CONTINUE
        // A root that became a file has no open folder.
        val folder = open.lastOrNull() ?: return FileVisitResult.CONTINUE
        val name = file.fileName.toString()
        if (isMusicFile(name)) {
            folder.songs += file to attrs
        } else {
            val rank = coverRank(name)
            if (rank < folder.coverRank) {
                folder.cover = file to attrs
                folder.coverRank = rank
            }
        }
        return FileVisitResult.CONTINUE
    }

    override fun visitFileFailed(file: Path, error: IOException): FileVisitResult {
        unreadable += file.toString()
        return FileVisitResult.CONTINUE
    }

    override fun postVisitDirectory(dir: Path, error: IOException?): FileVisitResult {
        if (error != null) unreadable += dir.toString()
        val folder = open.removeLast()
        val cover = folder.cover
        val coverPath = cover?.first?.toString()
        val coverStamp = cover?.second?.let { it.modifiedNs() * 31 + it.size() } ?: 0
        folder.songs.mapTo(files) { (path, attrs) ->
            FoundFile(path.toString(), attrs.size(), attrs.modifiedNs(), attrs.creationTime().toMillis(), coverPath, coverStamp)
        }
        return FileVisitResult.CONTINUE
    }

    private fun isHidden(path: Path): Boolean = path.fileName?.toString()?.startsWith('.') == true

    private fun BasicFileAttributes.modifiedNs(): Long = lastModifiedTime().to(TimeUnit.NANOSECONDS)
}

/** Whether a file of this name can change what the index holds. */
internal fun isMusicFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in MUSIC_EXTENSIONS

internal fun isCoverFile(name: String): Boolean = coverRank(name) < Int.MAX_VALUE

private fun coverRank(name: String): Int {
    val rank = COVER_NAMES.indexOf(name.substringBeforeLast('.').lowercase())
    val isImage = name.substringAfterLast('.', "").lowercase() in COVER_EXTENSIONS
    return if (rank >= 0 && isImage) rank else Int.MAX_VALUE
}

private val COVER_NAMES = listOf("cover", "folder", "front")
private val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

/** What the engine can play. Files named .mp4 are left out, because most are videos. */
private val MUSIC_EXTENSIONS = setOf(
    "flac", "mp3", "opus", "ogg", "oga", "m4a", "m4b", "aac", "alac", "wav", "wave", "w64", "aif", "aiff", "aifc", "wv", "ape",
)
