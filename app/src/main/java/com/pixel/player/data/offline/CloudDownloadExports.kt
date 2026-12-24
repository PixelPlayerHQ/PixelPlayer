package com.pixel.player.data.offline

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.preferences.M3uSyncPreferences
import com.pixel.player.data.preferences.orThrow
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

data class CloudExportFolder(val uri: Uri, val name: String)

enum class CloudExportResult { DISABLED, EXPORTED, FAILED }

@Singleton
class CloudDownloadExports @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: DataStore<Preferences>,
    private val m3uPreferences: M3uSyncPreferences,
    private val dao: OfflineTrackDao
) {
    private val resolver get() = context.contentResolver
    private val configurationMutex = Mutex()

    /** Keeps a manual export and the one after a download from writing the same file. */
    private val exportMutex = Mutex()

    val folder: Flow<CloudExportFolder?> = preferences.data.map { saved ->
        val uri = saved[FOLDER_URI] ?: return@map null
        CloudExportFolder(Uri.parse(uri), saved[FOLDER_NAME].orEmpty())
    }.distinctUntilChanged()

    suspend fun selectFolder(uri: Uri) = withContext(Dispatchers.IO) {
        configurationMutex.withLock {
            require(DocumentsContract.isTreeUri(uri))
            val previous = folder.first()?.uri
            resolver.takePersistableUriPermission(uri, TREE_FLAGS)
            var saved = false
            try {
                val root = rootDocument(uri)
                val name = resolver.query(
                    root,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_FLAGS
                    ),
                    null, null, null
                )?.use { cursor ->
                    if (!cursor.moveToFirst() ||
                        (cursor.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) == 0
                    ) null else cursor.getString(0)
                } ?: throw IOException()
                preferences.orThrow.edit {
                    it[FOLDER_URI] = uri.toString()
                    it[FOLDER_NAME] = name
                }
                saved = true
            } finally {
                if (saved && previous != null && previous != uri) releaseFolder(previous)
                if (!saved && previous != uri) releaseFolder(uri)
            }
        }
    }

    suspend fun clearFolder() = withContext(Dispatchers.IO) {
        configurationMutex.withLock {
            val previous = folder.first()?.uri
            preferences.orThrow.edit {
                it.remove(FOLDER_URI)
                it.remove(FOLDER_NAME)
            }
            previous?.let { releaseFolder(it) }
        }
    }

    /** Copies a finished download to the export folder, over the copy an earlier export left there. */
    suspend fun export(downloadId: String): CloudExportResult = withContext(Dispatchers.IO) {
        val destination = folder.first()?.uri ?: return@withContext CloudExportResult.DISABLED
        exportMutex.withLock {
            val track = dao.getByDownloadId(downloadId) ?: return@withLock CloudExportResult.FAILED
            val file = track.localPath?.let(::File)?.takeIf(File::isFile)
                ?: return@withLock CloudExportResult.FAILED
            try {
                copyToFolder(track, file, destination)
                CloudExportResult.EXPORTED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.w(error, "Could not export a download")
                CloudExportResult.FAILED
            }
        }
    }

    private suspend fun copyToFolder(track: OfflineTrackEntity, file: File, folder: Uri) {
        val previous = track.exportUri?.let(Uri::parse)?.takeIf { isInFolder(it, folder) }?.let(::exportedCopy)
        // Not at its end: the provider can add an extension of its own.
        val reusable = previous?.takeIf { it.name.contains(".${file.extension}", ignoreCase = true) }
        if (reusable?.size == file.length()) return
        // The track was downloaded again in another format.
        if (previous != null && reusable == null) deleteQuietly(previous.uri)

        val target = reusable?.uri ?: DocumentsContract.createDocument(
            resolver,
            rootDocument(folder),
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream",
            exportFileName(track.artist, track.title, file.extension)
        ) ?: throw IOException("The export folder did not take the file")
        var written = false
        try {
            // Saved before the content: a copy cut short by the end of the process is found again.
            dao.setExportUri(track.downloadId, target.toString())
            file.inputStream().use { input ->
                resolver.openOutputStream(target, "wt")?.use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val length = input.read(buffer)
                        if (length < 0) break
                        output.write(buffer, 0, length)
                    }
                } ?: throw IOException("The exported file can't be written")
            }
            written = true
        } finally {
            if (!written) {
                withContext(NonCancellable) {
                    deleteQuietly(target)
                    dao.setExportUri(track.downloadId, null)
                }
            }
        }
    }

    private class ExportedCopy(val uri: Uri, val name: String, val size: Long?)

    /** The document at [uri], or null when it was moved, renamed or deleted since. */
    private fun exportedCopy(uri: Uri): ExportedCopy? = try {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE)
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            ExportedCopy(uri, cursor.getString(0).orEmpty(), if (cursor.isNull(1)) null else cursor.getLong(1))
        }
    } catch (error: Exception) {
        Timber.d(error, "The exported copy is gone")
        null
    }

    private fun isInFolder(document: Uri, folder: Uri): Boolean =
        DocumentsContract.isTreeUri(document) && document.authority == folder.authority &&
            DocumentsContract.getTreeDocumentId(document) == DocumentsContract.getTreeDocumentId(folder)

    private fun deleteQuietly(document: Uri) {
        runCatching { DocumentsContract.deleteDocument(resolver, document) }
    }

    private suspend fun releaseFolder(uri: Uri) {
        if (m3uPreferences.snapshot().treeUri == uri.toString()) return
        runCatching { resolver.releasePersistableUriPermission(uri, TREE_FLAGS) }
    }

    private fun rootDocument(uri: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))

    private companion object {
        val FOLDER_URI = stringPreferencesKey("cloud_download_export_tree_uri")
        val FOLDER_NAME = stringPreferencesKey("cloud_download_export_tree_name")
        const val TREE_FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

private val unsupportedFileNameCharacters = Regex("""[\\/:*?"<>|\p{Cc}]""")

/** "Artist - Title.ext", short enough for the 255 bytes a file name may have. */
internal fun exportFileName(artist: String?, title: String, extension: String): String {
    val stem = listOf(artist.orEmpty(), title)
        .map { it.replace(unsupportedFileNameCharacters, "_").trim(' ', '.') }
        .filter(String::isNotEmpty)
        .joinToString(" - ")
        .takeUtf8Bytes(MAX_STEM_BYTES)
        .trimEnd(' ', '.')
        .ifEmpty { "Track" }
    return "$stem.$extension"
}

private const val MAX_STEM_BYTES = 200

private fun String.takeUtf8Bytes(limit: Int): String {
    var bytes = 0
    var end = 0
    while (end < length) {
        val codePoint = codePointAt(end)
        bytes += when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
        if (bytes > limit) break
        end += Character.charCount(codePoint)
    }
    return substring(0, end)
}
