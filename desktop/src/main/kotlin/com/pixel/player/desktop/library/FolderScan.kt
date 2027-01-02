package com.pixel.player.desktop.library

import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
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

/** Lists the music under [folder] without what [isLeftOut], and does not follow links. [checkActive] throws to end it. */
internal fun findMusic(folder: String, checkActive: () -> Unit): FoundFiles = MusicWalk(checkActive).run {
    val root = Path.of(folder)
    // The folder itself may be hidden or a package: somebody has chosen it.
    if (attributesOf(root)?.isDirectory == true) enter(root)
    FoundFiles(files, unreadable)
}

/**
 * `Files.walkFileTree` opens a folder before it asks whether to enter it. Opening the library of
 * Apple Music is enough for macOS to ask the person for access to it, so this looks at the name first.
 */
private class MusicWalk(private val checkActive: () -> Unit) {
    val files = ArrayList<FoundFile>()
    val unreadable = ArrayList<String>()

    fun enter(folder: Path) {
        checkActive()
        val songs = ArrayList<Pair<Path, BasicFileAttributes>>()
        val folders = ArrayList<Path>()
        var coverPath: String? = null
        var coverStamp = 0L
        var bestRank = Int.MAX_VALUE
        try {
            Files.newDirectoryStream(folder).use { entries ->
                for (entry in entries) {
                    checkActive()
                    val name = entry.fileName.toString()
                    if (isLeftOut(name)) continue
                    val attributes = attributesOf(entry) ?: continue
                    when {
                        attributes.isDirectory -> folders.add(entry)
                        !attributes.isRegularFile -> Unit
                        isMusicFile(name) -> songs += entry to attributes
                        coverRank(name) < bestRank -> {
                            bestRank = coverRank(name)
                            coverPath = entry.toString()
                            coverStamp = attributes.modifiedNs() * 31 + attributes.size()
                        }
                    }
                }
            }
        } catch (_: IOException) {
            unreadable += folder.toString()
        } catch (_: DirectoryIteratorException) {
            unreadable += folder.toString()
        }
        songs.mapTo(files) { (path, attributes) ->
            FoundFile(
                path.toString(), attributes.size(), attributes.modifiedNs(), attributes.creationTime().toMillis(), coverPath, coverStamp,
            )
        }
        folders.forEach(::enter)
    }

    fun attributesOf(path: Path): BasicFileAttributes? = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    } catch (_: IOException) {
        unreadable += path.toString()
        null
    }

    private fun BasicFileAttributes.modifiedNs(): Long = lastModifiedTime().to(TimeUnit.NANOSECONDS)
}

/** Hidden, or a folder that Finder shows as one file: what is in it belongs to an app. */
internal fun isLeftOut(name: String): Boolean =
    name.startsWith('.') || name.substringAfterLast('.', "").lowercase() in PACKAGE_EXTENSIONS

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

private val PACKAGE_EXTENSIONS = setOf(
    "musiclibrary", "tvlibrary", "photoslibrary", "photolibrary", "migratedphotolibrary", "aplibrary", "imovielibrary", "fcpbundle", "theater",
    "app", "bundle", "framework", "plugin", "component", "vst", "vst3", "band", "logicx", "itlp", "ite", "dvdmedia", "sparsebundle",
)
