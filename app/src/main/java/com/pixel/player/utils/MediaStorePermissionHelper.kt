package com.pixel.player.utils

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.mediaStoreAudioId
import java.io.File
import timber.log.Timber

/**
 * Helper for requesting MediaStore write/delete permissions on Android 11+
 * without needing MANAGE_EXTERNAL_STORAGE.
 *
 * After the user approves the system dialog, both ContentResolver-based and
 * raw file-path operations are allowed (thanks to the FUSE virtual filesystem).
 */
object MediaStorePermissionHelper {
    private const val TAG = "MediaStorePermission"

    /**
     * How many files one system dialog asks about. Android 16 refuses more than 2,000, and the
     * whole list travels to the dialog in one binder transaction, which half of that leaves room in.
     */
    const val MAX_FILES_PER_REQUEST = 1_000

    /** SQLite on Android 11 takes at most 999 arguments per query. */
    private const val QUERY_BATCH_SIZE = 500

    /**
     * The MediaStore addresses of the files of [songs], by song id. Each names the volume the file
     * is on, because access granted to a song on an SD card only counts for its address there.
     *
     * A song without a file in MediaStore is left out, and so is one whose id names another file by
     * now: MediaStore numbers its files anew when it is rebuilt. With [findMoved] the file of such a
     * song is looked up by its path instead.
     */
    fun findAudioUris(context: Context, songs: Collection<Song>, findMoved: Boolean): Map<String, Uri> {
        val uris = HashMap<String, Uri>(songs.size * 2)
        val songsByRowId = HashMap<Long, Song>(songs.size * 2)
        songs.forEach { song -> song.mediaStoreAudioId()?.let { songsByRowId[it] = song } }
        forEachAudioRow(context, MediaStore.Audio.Media._ID, songsByRowId.keys.map(Long::toString)) { id, path, uri ->
            val song = songsByRowId[id]
            if (song != null && isFileOf(song, path)) uris[song.id] = uri
        }
        if (findMoved) {
            val songsByPath = songs.filter { it.id !in uris && it.path.isNotBlank() }.associateBy { it.path }
            forEachAudioRow(context, MediaStore.Audio.Media.DATA, songsByPath.keys) { _, path, uri ->
                songsByPath[path]?.let { uris[it.id] = uri }
            }
        }
        return uris
    }

    private fun isFileOf(song: Song, path: String?): Boolean =
        song.path.isBlank() || path == null || path == song.path ||
            // The same storage can be reached through different paths.
            runCatching { File(path).canonicalPath == File(song.path).canonicalPath }.getOrDefault(false)

    private inline fun forEachAudioRow(
        context: Context,
        column: String,
        values: Collection<String>,
        action: (id: Long, path: String?, uri: Uri) -> Unit
    ) {
        for (batch in values.chunked(QUERY_BATCH_SIZE)) {
            try {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(
                        MediaStore.Audio.Media._ID,
                        MediaStore.Audio.Media.VOLUME_NAME,
                        MediaStore.Audio.Media.DATA
                    ),
                    "$column IN (${batch.joinToString(",") { "?" }})",
                    batch.toTypedArray(),
                    null
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val volumeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
                    val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idColumn)
                        val volume = specificVolume(cursor.getString(volumeColumn))
                        action(id, cursor.getString(pathColumn), MediaStore.Audio.Media.getContentUri(volume, id))
                    }
                }
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Could not look up %d songs by %s", batch.size, column)
            }
        }
    }

    /**
     * Returns the MediaStore content URI for a given file path.
     * Useful for non-audio files like .lrc that are indexed by MediaStore.
     */
    fun getMediaStoreUri(context: Context, filePath: String): Uri? = context.contentResolver.query(
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
        arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.VOLUME_NAME),
        "${MediaStore.Files.FileColumns.DATA} = ?",
        arrayOf(filePath),
        null
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID))
        val volume = specificVolume(
            cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.VOLUME_NAME))
        )
        ContentUris.withAppendedId(MediaStore.Files.getContentUri(volume), id)
    }

    /** The volume a request can name; [MediaStore.VOLUME_EXTERNAL] stands for all of them. */
    private fun specificVolume(name: String?): String =
        name?.takeIf { it.isNotBlank() && it != MediaStore.VOLUME_EXTERNAL } ?: MediaStore.VOLUME_EXTERNAL_PRIMARY

    /**
     * The system dialog that asks for write access to [uris], or null when there is nothing to ask
     * about or the system does not accept the request.
     */
    fun createWriteRequestIntentSender(context: Context, uris: Collection<Uri>): IntentSender? =
        createRequest(uris) { MediaStore.createWriteRequest(context.contentResolver, uris) }

    /** The system dialog that deletes [uris] once the user confirms it, or null as above. */
    fun createDeleteRequestIntentSender(context: Context, uris: Collection<Uri>): IntentSender? =
        createRequest(uris) { MediaStore.createDeleteRequest(context.contentResolver, uris) }

    private inline fun createRequest(uris: Collection<Uri>, create: () -> PendingIntent): IntentSender? {
        if (uris.isEmpty()) return null
        return try {
            create().intentSender
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "The system did not accept a request for %d files", uris.size)
            null
        }
    }

    /**
     * Keeps the write access the user just granted to [uris] until [releaseWriteAccess]. By itself
     * it ends together with the activity that asked for it.
     */
    fun holdWriteAccess(context: Context, uris: Collection<Uri>) {
        try {
            uris.forEach {
                context.grantUriPermission(context.packageName, it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        } catch (e: SecurityException) {
            Timber.tag(TAG).w(e, "Write access will end with the activity")
        }
    }

    fun releaseWriteAccess(context: Context, uris: Collection<Uri>) = uris.forEach {
        context.revokeUriPermission(context.packageName, it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
}
