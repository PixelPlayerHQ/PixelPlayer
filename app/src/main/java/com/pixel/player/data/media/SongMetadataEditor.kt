package com.pixel.player.data.media

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.pixel.player.R
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.isTimedLike
import com.pixel.player.data.worker.creditedArtists
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.LyricsUtils
import com.pixel.player.utils.isOnMountedVolume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.OutputStream

private const val TAG = "SongMetadataEditor"

/**
 * Error types for metadata editing operations
 */
enum class MetadataEditError {
    FILE_NOT_FOUND,
    NO_WRITE_PERMISSION,
    INVALID_INPUT,
    UNSUPPORTED_FORMAT,
    TAG_WRITE_FAILED,
    IO_ERROR,

    /** The device storage cannot hold the copy of the song that an edit works on. */
    NO_SPACE,
    OUT_OF_MEMORY,

    /** The song id now belongs to another file, so the library has to be synced before an edit. */
    LIBRARY_OUTDATED,

    /**
     * Writing the edited bytes stopped after the original was truncated (a copy is kept and
     * written back later), or an earlier such write-back for the song is still unfinished.
     */
    WRITE_INTERRUPTED,
    UNKNOWN
}

/** How a pass over the songs left cut off by interrupted saves went. */
data class InterruptedSaveResumeResult(
    /** Songs that hold their edited copy again. */
    val restored: Int,
    /** Songs that still could not be restored and keep their copy for a later attempt. */
    val stillPending: Int
)

private const val METADATA_RECOVERY_DIR = "metadata_recovery"

/** What the library sync stores for a song without an artist or album. */
private const val UNKNOWN_ARTIST = "Unknown Artist"
private const val UNKNOWN_ALBUM = "Unknown Album"

class SongMetadataEditor(
    private val context: Context,
    private val musicDao: MusicDao,
    private val lyricsDao: LyricsDao,
    private val userPreferencesRepository: UserPreferencesRepository
) {

    /** Edited copies of songs whose truncating write-back has not finished; see [resumeInterruptedWriteBacks]. */
    private val pendingWriteBacks by lazy {
        PendingWriteBackStore(File(context.filesDir, METADATA_RECOVERY_DIR))
    }

    /** Every write to a song file goes through this, together with resuming that song's pending write-backs. */
    private val writeBackGate by lazy {
        PendingWriteBackGate(
            store = pendingWriteBacks,
            songFor = { target -> pendingSongAt(target) },
            onResumed = ::onWriteBacksResumed
        )
    }

    /** By pending record name, the MediaStore URIs of cut-off songs that the app cannot write to now. */
    private val writeBacksAwaitingAccess = MutableStateFlow<Map<String, Uri>>(emptyMap())

    /**
     * MediaStore URIs of songs left cut off by an interrupted save that can be restored only
     * once the user grants write access to them again (see MediaStore.createWriteRequest); after
     * that, [resumeInterruptedWriteBacks] restores them.
     */
    val songsAwaitingWriteAccess: Flow<List<Uri>> = writeBacksAwaitingAccess
        .map { it.values.distinct() }
        .distinctUntilChanged()

    private val _rewrittenSongs = MutableSharedFlow<Long>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /**
     * MediaStore ids of songs whose file was just written. The file was empty for a moment and its
     * audio can be at other positions now, so whoever is reading it has to open it again.
     */
    val rewrittenSongs: SharedFlow<Long> = _rewrittenSongs.asSharedFlow()

    /**
     * Applies [changes] to the tags of the song file, then to MediaStore and the library. The file
     * is edited as a copy that replaces its content only once it is complete and still holds the
     * same audio; whenever this fails, the song is as it was, except for
     * [MetadataEditError.WRITE_INTERRUPTED]. [songPath] is where the library has the song.
     */
    suspend fun editSongMetadata(
        songId: Long,
        songPath: String,
        changes: SongTagChanges
    ): SongMetadataEditResult {
        val edit = changes.validated().getOrElse { error ->
            Timber.tag(TAG).w("Rejected an edit of song $songId: ${error.message}")
            return failure(MetadataEditError.INVALID_INPUT, (error as? InvalidTagsException)?.text(context))
        }
        if (edit.isEmpty) return SongMetadataEditResult(success = true, updatedAlbumArtUri = null)

        // An edit that started runs to its end even when its screen is gone, so that the file,
        // MediaStore and the library agree.
        return withContext(Dispatchers.IO + NonCancellable) {
            try {
                val path = currentPathOf(songId, songPath)
                // Everything from reading the file's format to writing it runs in one critical
                // section with resuming the song's pending write-backs: a song cut off by an
                // earlier interrupted save gets its edited copy back first, and is not edited while
                // that copy cannot be written, since editing the damaged file would lose its audio.
                writeBackGate.writeSong(
                    path = path,
                    refused = {
                        throw MetadataEditException(
                            MetadataEditError.WRITE_INTERRUPTED,
                            context.getString(R.string.metadata_edit_write_still_pending)
                        )
                    }
                ) {
                    writeToFile(WriteBackTarget(songId, path), edit)
                }
                val coverUri = try {
                    updateLibrary(songId, path, edit)
                } finally {
                    forceMediaRescan(path)
                }
                Timber.tag(TAG).d("Edited the tags of song $songId")
                SongMetadataEditResult(success = true, updatedAlbumArtUri = coverUri)
            } catch (e: MetadataWriteInterruptedException) {
                Timber.tag(TAG).e(
                    e,
                    "Song $songId was cut off; edited copy ${e.pending.copy.name} is kept to write back later"
                )
                failure(
                    MetadataEditError.WRITE_INTERRUPTED,
                    context.getString(R.string.metadata_edit_write_interrupted)
                )
            } catch (e: MetadataEditException) {
                Timber.tag(TAG).w(e, "Could not edit song $songId: ${e.error}")
                failure(e.error, e.message)
            } catch (e: SecurityException) {
                Timber.tag(TAG).e(e, "No permission to edit song $songId")
                failure(MetadataEditError.NO_WRITE_PERMISSION, e.message)
            } catch (e: IOException) {
                Timber.tag(TAG).e(e, "Could not access the file of song $songId")
                failure(MetadataEditError.IO_ERROR, e.message)
            } catch (e: OutOfMemoryError) {
                Timber.tag(TAG).e(e, "Not enough memory to edit song $songId")
                failure(MetadataEditError.OUT_OF_MEMORY, e.message)
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Could not edit song $songId")
                failure(MetadataEditError.UNKNOWN, e.message)
            }
        }
    }

    private fun failure(error: MetadataEditError, detail: String?) =
        SongMetadataEditResult(success = false, updatedAlbumArtUri = null, error = error, errorMessage = detail)

    /** The path of [songId]'s file, provided that it is the file the library means. */
    private fun currentPathOf(songId: Long, libraryPath: String): String {
        val path = getFilePathFromMediaStore(songId)
            ?: throw MetadataEditException(MetadataEditError.FILE_NOT_FOUND, "MediaStore has no file for song $songId")
        // MediaStore numbers files anew when its database is rebuilt or restored.
        if (libraryPath.isNotBlank() && path != libraryPath &&
            File(path).canonicalFile != File(libraryPath).canonicalFile
        ) {
            throw MetadataEditException(MetadataEditError.LIBRARY_OUTDATED, "Song $songId is not at its library path")
        }
        return path
    }

    private suspend fun writeToFile(song: WriteBackTarget, changes: SongTagChanges) {
        val file = File(song.path)
        if (!file.isFile) throw MetadataEditException(MetadataEditError.FILE_NOT_FOUND, "No file at ${song.path}")
        // The row is looked up by the path that is edited and must still be this song's, so the
        // bytes can only go back into the file they were read from.
        val destination = pendingSongAt(song, expectedRowId = song.songId)
        if (!file.canWrite() && destination.row?.let(::canWriteTo) != true) {
            throw MetadataEditException(MetadataEditError.NO_WRITE_PERMISSION, "No write access to ${song.path}")
        }
        val container = AudioContainer.of(file)
        val family = if (container == AudioContainer.UNKNOWN) metadataTagFamily(file.extension) else container.tagFamily
        if (container == AudioContainer.OGG_OTHER ||
            (changes.customMetadata.hasChanges && family == MetadataTagFamily.UNSUPPORTED)
        ) {
            throw MetadataEditException(MetadataEditError.UNSUPPORTED_FORMAT, "Cannot edit $container files")
        }

        val directory = File(context.cacheDir, METADATA_EDIT_DIRECTORY)
        // Edits run one at a time, so what is here was left behind when the process died.
        directory.deleteRecursively()
        val newCoverBytes = changes.coverArt?.bytes?.size ?: 0
        // A cover takes a third more as text, which is how Ogg stores it.
        val copyBytes = file.length() + newCoverBytes * 4L / 3 + WRITE_BACK_SPACE_MARGIN_BYTES
        // Asked of the cache itself: on a full device the directory cannot even be created.
        if (availableBytesIn(context.cacheDir)?.let { it < copyBytes } == true) throw noSpace(song)
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create ${directory.path}")

        val copy = File(directory, "copy.${container.canonicalExtension.ifEmpty { file.extension }}")
        try {
            try {
                writeEditedCopy(file, copy, container, changes)
            } catch (e: UnsupportedOggException) {
                throw MetadataEditException(MetadataEditError.UNSUPPORTED_FORMAT, e.message, e)
            } catch (e: IOException) {
                throw MetadataEditException(MetadataEditError.TAG_WRITE_FAILED, e.message, e)
            }
            val result = writeBackEditedCopy(
                source = copy,
                target = song,
                store = pendingWriteBacks,
                originalLength = file.length(),
                availableBytes = destination.availableBytes(),
                edit = LibraryEdit(changes, savedLyricsHash(song.songId)),
                openDestination = destination::openTruncated
            )
            when (result) {
                WriteBackResult.Written -> _rewrittenSongs.tryEmit(song.songId)
                WriteBackResult.NoSpace -> throw noSpace(song)
                WriteBackResult.NotStarted -> throw IOException("Could not write back to ${song.path}")
                is WriteBackResult.FailedAfterTruncate -> throw MetadataWriteInterruptedException(result.pending)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun noSpace(song: WriteBackTarget) =
        MetadataEditException(MetadataEditError.NO_SPACE, "Not enough free space to edit ${song.path}")

    /** Whether the app may write to [row], tried without changing anything. */
    private fun canWriteTo(row: Uri): Boolean = try {
        context.contentResolver.openFileDescriptor(row, "rw")?.use { true } ?: false
    } catch (e: Exception) {
        Timber.tag(TAG).d(e, "No write access to $row")
        false
    }

    /** Applies the edit to MediaStore and the library; returns the URI of a new cover. */
    private suspend fun updateLibrary(songId: Long, path: String, changes: SongTagChanges): String? {
        val artist = changes.artist?.ifEmpty { UNKNOWN_ARTIST }
        musicDao.updateSongMetadataAndArtistLinks(
            songId = songId,
            title = changes.title,
            artist = artist,
            artistRefs = artist?.let {
                val title = changes.title ?: musicDao.getSongByIdOnce(songId)?.title.orEmpty()
                userPreferencesRepository.creditedArtists(it, title)
            },
            album = changes.album?.ifEmpty { UNKNOWN_ALBUM },
            albumArtist = changes.albumArtist,
            genre = changes.genre,
            trackNumber = changes.trackNumber,
            discNumber = changes.discNumber
        )
        updateMediaStoreMetadata(songId, path, changes, musicDao.getSongByIdOnce(songId))

        val cover = changes.coverArt ?: return null
        AlbumArtUtils.clearCacheForSong(context, songId)
        val coverUri = if (cover.isDeletion) null else LocalArtworkUri.buildSongUriForFile(songId, path)
        musicDao.updateSongAlbumArt(songId, coverUri)
        return coverUri
    }

    private suspend fun savedLyricsHash(songId: Long): Int = lyricsDao.getLyrics(songId)?.content.hashCode()

    /** Gives the library the edit that [pending]'s song now holds, which it did not get at the time. */
    private suspend fun updateLibraryAfterResume(pending: PendingWriteBack) {
        val (songId, path) = pending.target
        val (changes, savedLyricsHash) = pending.edit ?: return
        try {
            // MediaStore can have given the id to another file since.
            val libraryPath = musicDao.getSongByIdOnce(songId)?.filePath ?: return
            if (File(libraryPath).canonicalFile != File(path).canonicalFile) return
            updateLibrary(songId, path, changes)

            val lyrics = changes.lyrics ?: return
            val saved = lyricsDao.getLyrics(songId)
            // Lyrics saved since the edit are newer than those in the file, and lyrics from a
            // search are saved before the file is written, with where they came from.
            if (saved?.content.hashCode() != savedLyricsHash || saved?.content?.trim() == lyrics) return
            val parsed = LyricsUtils.parseLyrics(lyrics)
            val replaced = LyricsUtils.parseLyrics(saved?.content ?: lyricsDao.getScannedTagLyrics(songId))
            if (lyrics.isEmpty()) {
                lyricsDao.resetLyrics(songId)
            } else {
                val isSynced = !parsed.synced.isNullOrEmpty()
                lyricsDao.insertUserChoice(LyricsEntity(songId, lyrics, isSynced, LyricsOrigin.MANUAL))
            }
            if (!parsed.isTimedLike(replaced)) userPreferencesRepository.setLyricsSyncOffset(songId.toString(), 0)
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Could not update the library with the restored edit of song $songId")
        }
    }

    private fun openTruncatedViaContentResolver(uri: Uri): OutputStream? =
        context.contentResolver.openFileDescriptor(uri, "rwt")
            ?.let { ParcelFileDescriptor.AutoCloseOutputStream(it) }

    private fun availableBytesIn(directory: File?): Long? = try {
        directory?.let { StatFs(it.path).availableBytes }
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Could not read the free space of $directory")
        null
    }

    /**
     * Writes the edited copy of every song whose save was interrupted after the song file was
     * truncated (a failed write-back, or the app being killed mid-write) back into that song,
     * and drops copies the song no longer needs. Run when the app comes to the foreground, and
     * again once the user granted write access to [songsAwaitingWriteAccess]; songs that still
     * cannot be written keep their copy for the next run or their next edit.
     */
    suspend fun resumeInterruptedWriteBacks(): InterruptedSaveResumeResult = withContext(
        // A restored song's copy is gone, so the library has to follow even when the caller is gone.
        Dispatchers.IO + NonCancellable
    ) {
        val resumed = writeBackGate.resumeAll()
        InterruptedSaveResumeResult(
            restored = resumed.count { it.outcome == ResumeOutcome.RESTORED },
            stillPending = resumed.count { it.outcome.keepsCopy }
        )
    }

    private suspend fun onWriteBacksResumed(resumed: List<ResumedWriteBack>, everySong: Boolean) {
        resumed.forEach { (pending, outcome) ->
            if (outcome == ResumeOutcome.RESTORED) _rewrittenSongs.tryEmit(pending.target.songId)
            if (outcome == ResumeOutcome.RESTORED || outcome == ResumeOutcome.ALREADY_WRITTEN) {
                updateLibraryAfterResume(pending)
                forceMediaRescan(pending.target.path)
            }
        }
        val awaitingAccess = resumed.filter { it.outcome == ResumeOutcome.NEEDS_WRITE_ACCESS }
            .mapNotNull { entry ->
                audioRowNamingPath(entry.pending.target.path)?.let { row -> entry.pending.record.name to row.handle }
            }
        writeBacksAwaitingAccess.update { current ->
            val kept = if (everySong) emptyMap() else current - resumed.map { it.pending.record.name }.toSet()
            kept + awaitingAccess
        }
    }

    /**
     * The song at [target]'s path, reached through that path only (see [PathResolvedSong]).
     * With an [expectedRowId], a MediaStore row that names the path under another id is not
     * written through.
     */
    private fun pendingSongAt(target: WriteBackTarget, expectedRowId: Long? = null): PathResolvedSong<Uri> {
        val file = File(target.path)
        return PathResolvedSong(
            file = file,
            expectedRowId = expectedRowId,
            // Without read access, or while the song's volume (an SD card) is not mounted, the
            // song is invisible, which must not count as it being gone.
            canTellIfMissing = { hasAudioReadPermission() && isOnMountedVolume(file) },
            findRowNamingPath = { audioRowNamingPath(target.path) },
            openRow = { uri -> context.contentResolver.openInputStream(uri) },
            openRowTruncated = ::openTruncatedViaContentResolver,
            freeBytes = { availableBytesIn(file.parentFile) }
        )
    }

    /** The audio row whose file is [path], with the same content URI an edit's write request uses. */
    private fun audioRowNamingPath(path: String): MediaStoreRow<Uri>? = try {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.VOLUME_NAME),
            "${MediaStore.Audio.Media.DATA} = ?",
            arrayOf(path),
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
            val volumeName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME))
                ?.takeIf { it != MediaStore.VOLUME_EXTERNAL }
                ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
            MediaStoreRow(id, MediaStore.Audio.Media.getContentUri(volumeName, id))
        }
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "METADATA_EDIT: Could not look up the MediaStore row of $path")
        null
    }

    private fun hasAudioReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** The song was truncated but not fully rewritten; [pending] keeps its edited audio. */
    private class MetadataWriteInterruptedException(val pending: PendingWriteBack) :
        IOException("Write-back stopped after the original file was truncated")

    /** An edit that ended with [error] before the song was touched. */
    private class MetadataEditException(val error: MetadataEditError, detail: String?, cause: Throwable? = null) :
        Exception(detail, cause)

    private fun updateMediaStoreMetadata(songId: Long, path: String, changes: SongTagChanges, song: SongEntity?) {
        val values = ContentValues().apply {
            changes.title?.let { put(MediaStore.Audio.Media.TITLE, it) }
            changes.artist?.let { put(MediaStore.Audio.Media.ARTIST, it) }
            changes.album?.let { put(MediaStore.Audio.Media.ALBUM, it) }
            changes.albumArtist?.let { put(MediaStore.Audio.Media.ALBUM_ARTIST, it) }
            changes.genre?.let { put(MediaStore.Audio.Media.GENRE, it) }
            if (song != null && (changes.trackNumber != null || changes.discNumber != null)) {
                put(MediaStore.Audio.Media.TRACK, (song.discNumber ?: 0) * 1000 + song.trackNumber)
            }
        }
        if (values.size() == 0) return
        values.put(MediaStore.Audio.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000)
        try {
            // The write access the user granted belongs to this address, which names the volume.
            val row = audioRowNamingPath(path)?.takeIf { it.id == songId } ?: return
            val rowsUpdated = context.contentResolver.update(row.handle, values, null, null)
            Timber.tag(TAG).d("Updated $rowsUpdated MediaStore rows of song $songId")
        } catch (e: Exception) {
            // The rescan that follows reads the new tags from the file.
            Timber.tag(TAG).w(e, "Could not update the MediaStore row of song $songId")
        }
    }

    private fun forceMediaRescan(filePath: String) {
        try {
            MediaScannerConnection.scanFile(context, arrayOf(filePath), null) { path, uri ->
                Timber.tag(TAG).d("Rescanned $path as $uri")
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Could not rescan $filePath")
        }
    }

    private fun getFilePathFromMediaStore(songId: Long): String? = context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Audio.Media.DATA),
        "${MediaStore.Audio.Media._ID} = ?",
        arrayOf(songId.toString()),
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA))?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }
}

/** Directory in the cache where edits work on their copy of a song. */
internal const val METADATA_EDIT_DIRECTORY = "metadata_edit"

data class SongMetadataEditResult(
    val success: Boolean,
    val updatedAlbumArtUri: String?,
    val error: MetadataEditError? = null,
    val errorMessage: String? = null
)

data class CoverArtUpdate(
    val bytes: ByteArray? = null,
    val mimeType: String = "image/jpeg",
    val isDeletion: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as CoverArtUpdate

        if (!bytes.contentEquals(other.bytes)) return false
        if (mimeType != other.mimeType) return false

        return true
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        return result
    }
}
