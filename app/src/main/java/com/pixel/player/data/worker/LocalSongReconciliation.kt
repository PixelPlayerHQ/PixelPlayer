package com.pixel.player.data.worker

import com.pixel.player.data.database.LocalCueTrack
import com.pixel.player.data.database.LocalSongFile
import com.pixel.player.data.database.LocalSongTags
import com.pixel.player.data.database.RemovedSongEntity
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.math.abs

/** An audio row of MediaStore. [path] is null when it could not be read. */
internal data class MediaStoreFile(
    val id: Long,
    val path: String?,
    val dateAdded: Long,
    val duration: Long
)

/** How the stored local songs have to change to agree with the files MediaStore lists. */
internal data class LocalSongChanges(
    /** Library songs to take out whose file still exists, or can't be told to be gone. */
    val hiddenIds: Set<Long> = emptySet(),
    /** Library songs and hidden songs whose file is gone. */
    val deletedIds: Set<Long> = emptySet(),
    /** Songs noted as deleted whose file is there again. */
    val foundIds: Set<Long> = emptySet(),
    /** Songs whose file MediaStore lists under another id now, by their old id. */
    val newIds: Map<Long, Long> = emptyMap(),
    /** Songs whose id MediaStore has given to another file, and whose own file it doesn't list. */
    val reusedIds: Set<Long> = emptySet()
) {
    val isEmpty: Boolean
        get() = hiddenIds.isEmpty() && deletedIds.isEmpty() && foundIds.isEmpty() &&
            newIds.isEmpty() && reusedIds.isEmpty()
}

private class StoredSong(
    val id: Long,
    val path: String,
    val dateAdded: Long,
    val duration: Long,
    val inLibrary: Boolean,
    val notedAsDeleted: Boolean
)

/**
 * Whether there is certainly no file at [path], whose volume has to be mounted. MediaStore doesn't
 * list every file that exists: a `.nomedia` file takes a whole folder out of it. A path that can't
 * be checked for lack of access doesn't count as gone.
 */
internal fun isFileGone(path: String): Boolean = Files.notExists(File(path).toPath())

/**
 * Compares the stored songs with MediaStore. [visibleIds] leaves out files the folder and duration
 * rules hide, [files] has every audio file. [isGone] is asked about paths MediaStore doesn't list,
 * and only a song whose file is gone is deleted.
 */
internal fun findLocalSongChanges(
    library: List<LocalSongFile>,
    removed: List<RemovedSongEntity>,
    visibleIds: Set<Long>,
    files: Map<Long, MediaStoreFile>,
    isGone: (path: String) -> Boolean
): LocalSongChanges {
    val stored = library.map {
        StoredSong(it.id, it.filePath, it.mediaStoreDateAdded, it.duration, inLibrary = true, notedAsDeleted = false)
    } + removed.sortedByDescending { it.deletedAt ?: Long.MAX_VALUE }.map {
        StoredSong(
            it.songId, it.filePath, it.mediaStoreDateAdded, it.duration,
            inLibrary = false, notedAsDeleted = it.deletedAt != null
        )
    }
    val filesByPath = HashMap<String, MediaStoreFile>()
    files.values.forEach { file -> if (file.path != null) filesByPath[file.path] = file }
    val idsKept = stored.mapNotNullTo(HashSet()) { song ->
        song.id.takeIf { id -> files[id]?.isFileOf(song, filesByPath) == true }
    }
    val newFilesByPath = HashMap<String, MediaStoreFile>()
    files.values.forEach { file -> if (file.path != null && file.id !in idsKept) newFilesByPath[file.path] = file }

    val hidden = HashSet<Long>()
    val deleted = HashSet<Long>()
    val found = HashSet<Long>()
    val newIds = HashMap<Long, Long>()
    val reused = HashSet<Long>()
    for (song in stored) {
        val keptId = song.id in idsKept
        if (song.inLibrary && keptId && song.id in visibleIds) continue

        val newFile = if (keptId) null else newFilesByPath[song.path]
            ?.takeIf { it.hasLengthOf(song) }
        if (newFile != null) {
            newFilesByPath.remove(song.path)
            newIds[song.id] = newFile.id
        } else if (!keptId && song.id in files) {
            reused += song.id
        }
        // A path that MediaStore lists for another song holds that song's file now.
        val exists = keptId || newFile != null || (song.path !in filesByPath && !isGone(song.path))
        when {
            exists && song.inLibrary -> hidden += song.id
            exists -> if (song.notedAsDeleted) found += song.id
            !song.notedAsDeleted -> deleted += song.id
        }
    }
    return LocalSongChanges(hidden, deleted, found, newIds, reused)
}

/**
 * Whether this row, which has the id of [song], still lists its file. MediaStore ids are not
 * stable: when its database is recreated, every file gets a new id and the old ids name other
 * files. A renamed file keeps its row with the date it was added. That date alone proves little,
 * because files added together share it, so a rename also has to keep the length, and nothing may
 * be left at the old path.
 */
private fun MediaStoreFile.isFileOf(song: StoredSong, filesByPath: Map<String, MediaStoreFile>): Boolean =
    path == null || path == song.path ||
        (dateAdded > 0L && dateAdded == song.dateAdded && hasLengthOf(song) &&
            filesByPath[song.path]?.hasLengthOf(song) != true)

private fun MediaStoreFile.hasLengthOf(song: StoredSong): Boolean =
    abs(duration - song.duration) <= SAME_RECORDING_TOLERANCE_MS

private data class CueWindow(val imagePath: String, val startMs: Long, val endMs: Long)

/**
 * Compares the stored tracks of CUE sheets with those [scanned] now. The id of a track comes from
 * the path of its sheet and its number, so a sheet that was renamed, moved or numbered anew gives
 * the same music other ids, or the id of one track to another. What stays is the part of the album
 * image: a track that has exactly the same one, and is the only one that does, is the same track.
 * [removed] are the tracks out of the library, those the user hid among them.
 *
 * Library tracks that no sheet has any more are hidden. A track whose id now belongs to another
 * known one, and that is nowhere else, is deleted. A track that only got other times keeps its id.
 */
internal fun findCueTrackChanges(
    library: List<LocalCueTrack>,
    removed: List<RemovedSongEntity>,
    scanned: List<RawSongData>
): LocalSongChanges {
    if (library.isEmpty() && removed.isEmpty()) return LocalSongChanges()
    val scannedIds = scanned.mapTo(HashSet()) { it.id }
    val scannedByWindow = scanned.groupBy { CueWindow(it.filePath, it.cueStartMs ?: -1L, it.cueEndMs ?: -1L) }
    val scannedPaths = scanned.mapTo(HashSet()) { it.filePath }
    val pathsByImageId = scanned.associate { it.cueImageId to it.filePath }

    // A moved image keeps its row in MediaStore, which the content URI of its tracks names.
    val movedPaths = HashMap<String, String>()
    for (track in library) {
        if (track.filePath in scannedPaths) continue
        val imageId = track.contentUriString.substringAfterLast('/').toLongOrNull() ?: continue
        pathsByImageId[imageId]?.let { movedPaths[track.filePath] = it }
    }
    fun windowOf(path: String, startMs: Long?, endMs: Long?) =
        CueWindow(movedPaths[path] ?: path, startMs ?: -1L, endMs ?: -1L)

    val libraryByWindow = library.groupBy({ windowOf(it.filePath, it.startMs, it.endMs) }, { it.id })
    val removedByWindow = removed.groupBy({ windowOf(it.filePath, it.cueStartMs, it.cueEndMs) }, { it.songId })

    val newIds = HashMap<Long, Long>()
    for ((window, tracks) in scannedByWindow) {
        val newId = tracks.singleOrNull()?.id ?: continue
        val inLibrary = libraryByWindow[window].orEmpty()
        val outside = removedByWindow[window].orEmpty()
        if (newId in inLibrary || newId in outside) continue
        val oldId = inLibrary.ifEmpty { outside }.singleOrNull() ?: continue
        newIds[oldId] = newId
    }

    val libraryIds = library.mapTo(HashSet()) { it.id }
    val takenIds = newIds.values.toHashSet()
    val reused = (libraryIds + removed.map { it.songId }).filterTo(HashSet()) { it in takenIds && it !in newIds }
    return LocalSongChanges(
        hiddenIds = libraryIds.filterTo(HashSet()) { it !in reused && (it in newIds || it !in scannedIds) },
        deletedIds = reused,
        newIds = newIds,
        reusedIds = reused
    )
}

/**
 * Finds the library song that each of the [deleted] songs turned into. Its file was converted to
 * another format in the same place, moved to another volume, or deleted and copied back, and got a
 * new id. A converted file is known by its folder, name and length whatever its tags say, any other
 * by its tags and length. Only the single song that fits counts, and only for one deleted song,
 * because a wrong match hands one song's likes and plays to another. Returns the new ids by old id.
 */
internal fun matchDeletedSongs(deleted: List<RemovedSongEntity>, library: List<LocalSongTags>): Map<Long, Long> {
    if (deleted.isEmpty()) return emptyMap()
    val converted = findOnlyMatches(
        deleted = deleted,
        library = library,
        deletedKey = { pathWithoutExtension(it.filePath) },
        libraryKey = { pathWithoutExtension(it.filePath) },
        isMatch = { song, old -> song.isConversionOf(old) }
    )
    val convertedIds = converted.values.toHashSet()
    val moved = findOnlyMatches(
        deleted = deleted.filter { it.songId !in converted },
        library = library,
        deletedKey = { tagKey(it.title, it.artistName, it.albumName) },
        libraryKey = { tagKey(it.title, it.artistName, it.albumName) },
        isMatch = { song, old -> song.isSameRecordingAs(old) }
    ).filterValues { it !in convertedIds }
    return converted + moved
}

/** The matches among songs with the same key where neither side has another one to choose. */
private fun <K : Any> findOnlyMatches(
    deleted: List<RemovedSongEntity>,
    library: List<LocalSongTags>,
    deletedKey: (RemovedSongEntity) -> K,
    libraryKey: (LocalSongTags) -> K,
    isMatch: (song: LocalSongTags, deleted: RemovedSongEntity) -> Boolean
): Map<Long, Long> {
    if (deleted.isEmpty()) return emptyMap()
    val candidates = HashMap<K, MutableList<LocalSongTags>>()
    for (old in deleted) candidates.getOrPut(deletedKey(old)) { ArrayList(1) }
    for (song in library) candidates[libraryKey(song)]?.add(song)
    val matches = deleted.associate { old ->
        old.songId to candidates.getValue(deletedKey(old)).filter { isMatch(it, old) }.map { it.id }
    }
    val claims = matches.values.flatten().groupingBy { it }.eachCount()
    return buildMap {
        matches.forEach { (songId, ids) ->
            val match = ids.singleOrNull()
            if (match != null && claims[match] == 1) put(songId, match)
        }
    }
}

/**
 * For two files whose paths differ in the extension at most. With the same extension this is
 * another file that was given the name of the deleted one.
 */
private fun LocalSongTags.isConversionOf(song: RemovedSongEntity): Boolean =
    !filePath.equals(song.filePath, ignoreCase = true) &&
        abs(duration - song.duration) <= SAME_RECORDING_TOLERANCE_MS

private fun pathWithoutExtension(path: String): String {
    val dot = path.lastIndexOf('.')
    return if (dot > path.lastIndexOf('/')) path.substring(0, dot) else path
}

private fun LocalSongTags.isSameRecordingAs(song: RemovedSongEntity): Boolean {
    // "Track 01" by an unknown artist says nothing about which recording it is.
    if (isDefaultMetadata(song.artistName)) {
        return duration == song.duration && File(filePath).name == File(song.filePath).name
    }
    return abs(duration - song.duration) <= SAME_RECORDING_TOLERANCE_MS &&
        (trackNumber == song.trackNumber || trackNumber == 0 || song.trackNumber == 0)
}

private fun tagKey(title: String, artist: String, album: String): Triple<String, String, String> =
    Triple(normalizeTag(title), normalizeTag(artist), normalizeTag(album))

private fun normalizeTag(value: String): String = value.trim().lowercase(Locale.ROOT)

private const val SAME_RECORDING_TOLERANCE_MS = 2_000L
