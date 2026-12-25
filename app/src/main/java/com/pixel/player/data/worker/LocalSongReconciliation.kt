package com.pixel.player.data.worker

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

/**
 * Finds the library song that each of the [deleted] songs turned into: its file was moved to
 * another volume, or deleted and copied back, and got a new id. Only a song that is the single one
 * with the same tags and length counts, and only for one deleted song, because a wrong match hands
 * one song's likes and plays to another. Returns the new ids by old id.
 */
internal fun matchDeletedSongs(deleted: List<RemovedSongEntity>, library: List<LocalSongTags>): Map<Long, Long> {
    if (deleted.isEmpty()) return emptyMap()
    val wantedKeys = deleted.mapTo(HashSet()) { tagKey(it.title, it.artistName, it.albumName) }
    val candidates = library
        .groupBy { tagKey(it.title, it.artistName, it.albumName) }
        .filterKeys { it in wantedKeys }
    val matches = HashMap<Long, List<Long>>()
    for (song in deleted) {
        matches[song.songId] = candidates[tagKey(song.title, song.artistName, song.albumName)].orEmpty()
            .filter { it.isSameRecordingAs(song) }
            .map { it.id }
    }
    val claims = matches.values.flatten().groupingBy { it }.eachCount()
    return buildMap {
        matches.forEach { (songId, ids) ->
            val match = ids.singleOrNull()
            if (match != null && claims[match] == 1) put(songId, match)
        }
    }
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
