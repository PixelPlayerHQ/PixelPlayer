package com.pixel.player.data.playlist

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.pixel.player.utils.openReplacingOutputStream
import java.io.IOException
import java.util.UUID
import timber.log.Timber

internal data class M3uDocument(
    val uri: String,
    val name: String,
)

/** The folder whose M3U files are kept in sync with the playlists. Every call throws when it fails. */
internal interface M3uFolder {
    /** Its M3U files. */
    fun list(): List<M3uDocument>

    fun read(document: M3uDocument): String

    /** Writes a file called [desiredName] in place of [current], which stays whole until it is complete. */
    fun write(current: M3uDocument?, desiredName: String, content: String): M3uDocument

    /** Takes [document] out of [list] by renaming it, so that its content can still be recovered. */
    fun setAside(document: M3uDocument)
}

internal data class M3uReplacementNames(
    val temporary: String,
    val backup: String,
)

internal fun m3uReplacementNames(
    desiredName: String,
    transactionId: String,
): M3uReplacementNames {
    val stem = desiredName.substringBeforeLast('.', desiredName)
        .take(48)
        .ifBlank { "Playlist" }
    val extension = desiredName.substringAfterLast('.', "m3u8")
        .takeIf { it.equals("m3u", ignoreCase = true) || it.equals("m3u8", ignoreCase = true) }
        ?.lowercase()
        ?: "m3u8"
    val safeTransactionId = transactionId
        .replace(Regex("[^A-Za-z0-9_-]"), "_")
        .take(48)
        .ifBlank { "write" }
    return M3uReplacementNames(
        temporary = "$stem.pixelplayer-$safeTransactionId.tmp",
        backup = "$stem$M3U_BACKUP_MARK$safeTransactionId.$extension",
    )
}

private fun setAsideName(name: String): String = name.substringBeforeLast('.', name).take(100) + ".bak"

/** An [M3uFolder] the user picked with the Storage Access Framework. */
internal class DocumentTreeM3uFolder(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
) : M3uFolder {
    override fun list(): List<M3uDocument> {
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocumentId)
        val result = mutableListOf<M3uDocument>()
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            // A file that isn't listed counts as deleted, so an unfinished list is of no use.
            if (cursor.extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true) {
                throw IOException("The selected playlist folder is still loading")
            }
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeIndex)
                val name = cursor.getString(nameIndex) ?: continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR || !isM3uFileName(name)) continue
                val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idIndex))
                result += M3uDocument(uri.toString(), name)
            }
        } ?: throw IOException("The selected playlist folder is unavailable")
        return result
    }

    override fun read(document: M3uDocument): String {
        val stream = resolver.openInputStream(document.uri.toUri())
            ?: throw IOException("Unable to open playlist file")
        return stream.use { it.readPlaylistText(MAX_M3U_BYTES) }
            ?: throw IOException("Playlist file is too large")
    }

    override fun setAside(document: M3uDocument) {
        val renamed = renameRequired(document, setAsideName(document.name))
        if (isM3uFileName(renamed.name)) throw IOException("Storage provider changed the playlist file name")
    }

    override fun write(current: M3uDocument?, desiredName: String, content: String): M3uDocument {
        val names = m3uReplacementNames(desiredName, UUID.randomUUID().toString())
        val temporary = createTemporaryDocument(names.temporary)
        var temporaryForCleanup: M3uDocument? = temporary

        try {
            if (isM3uFileName(temporary.name)) {
                throw IOException("Storage provider changed the temporary playlist name")
            }
            writeAndClose(temporary, content)

            if (current == null) {
                val created = renameRequired(temporary, desiredName)
                temporaryForCleanup = null
                if (!isM3uFileName(created.name)) {
                    deleteBestEffort(created, "unrecognized replacement")
                    throw IOException("Storage provider changed the playlist file name")
                }
                return created
            }

            val backup = renameRequired(current, names.backup)
            var replacement: M3uDocument? = null
            try {
                replacement = renameRequired(temporary, desiredName)
                temporaryForCleanup = null
                if (!isM3uFileName(replacement.name)) {
                    throw IOException("Storage provider changed the playlist file name")
                }
            } catch (error: Exception) {
                val restored = renameBestEffort(backup, current.name)
                if (restored != null) {
                    replacement?.let { deleteBestEffort(it, "failed replacement") }
                } else {
                    Timber.e(
                        error,
                        "Could not restore %s; original content remains at %s",
                        current.name,
                        backup.uri,
                    )
                }
                throw error
            }

            cleanupBackupAfterCommit(backup)
            return checkNotNull(replacement)
        } catch (error: Exception) {
            temporaryForCleanup?.let { deleteBestEffort(it, "temporary write") }
            when (error) {
                is IOException -> throw error
                is SecurityException -> throw error
                else -> throw IOException("Unable to replace playlist file safely", error)
            }
        }
    }

    private fun createTemporaryDocument(displayName: String): M3uDocument {
        val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val created = DocumentsContract.createDocument(
            resolver,
            rootDocumentUri,
            // A playlist MIME type makes the system provider append .m3u to our .tmp name.
            // Keep incomplete writes outside playlist scans until the final rename.
            "application/octet-stream",
            displayName,
        ) ?: throw IOException("Unable to create temporary playlist file")
        return M3uDocument(created.toString(), displayName(created, displayName))
    }

    private fun writeAndClose(document: M3uDocument, content: String) {
        resolver.openReplacingOutputStream(document.uri.toUri()).bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(content)
        }
    }

    private fun renameRequired(document: M3uDocument, desiredName: String): M3uDocument {
        val renamed = DocumentsContract.renameDocument(resolver, document.uri.toUri(), desiredName)
            ?: throw IOException("Storage provider cannot safely rename playlist files")
        return M3uDocument(renamed.toString(), displayName(renamed, desiredName))
    }

    private fun renameBestEffort(document: M3uDocument, desiredName: String): M3uDocument? =
        runCatching { renameRequired(document, desiredName) }
            .onFailure { error ->
                Timber.e(error, "Unable to rename playlist document %s", document.uri)
            }
            .getOrNull()

    private fun cleanupBackupAfterCommit(backup: M3uDocument) {
        if (deleteBestEffort(backup, "committed backup")) return
        val hidden = renameBestEffort(backup, setAsideName(backup.name))
        if (hidden == null) {
            Timber.w("Original playlist backup remains recoverable at %s", backup.uri)
        } else {
            Timber.w("Original playlist backup remains recoverable at %s", hidden.uri)
        }
    }

    private fun deleteBestEffort(document: M3uDocument, purpose: String): Boolean =
        runCatching { DocumentsContract.deleteDocument(resolver, document.uri.toUri()) }
            .onFailure { error ->
                Timber.w(error, "Unable to remove %s document %s", purpose, document.uri)
            }
            .getOrDefault(false)

    private fun displayName(uri: Uri, fallback: String): String = runCatching {
        resolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()?.takeIf(String::isNotBlank) ?: fallback
}
