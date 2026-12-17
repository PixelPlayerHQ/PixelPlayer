package com.lostf1sh.pixelplayeross.utils

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import timber.log.Timber

/**
 * Helper for requesting MediaStore write/delete permissions on Android 11+
 * without needing MANAGE_EXTERNAL_STORAGE.
 *
 * After the user approves the system dialog, both ContentResolver-based and
 * raw file-path operations are allowed (thanks to the FUSE virtual filesystem).
 */
object MediaStorePermissionHelper {
    private const val MEDIASTORE_AUTHORITY = "media"

    data class DeleteRequest(
        val intentSender: IntentSender,
        val acceptedUris: List<Uri>,
        val rejectedUris: List<Uri>
    )

    /**
     * Returns the MediaStore content URI for a given audio song ID, querying the correct volume name.
     * Returns null for cloud songs (negative IDs).
     */
    fun getMediaStoreUri(context: Context, songId: Long): Uri? {
        if (songId <= 0) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val volumeName = try {
                val projection = arrayOf(MediaStore.Audio.Media.VOLUME_NAME)
                val selection = "${MediaStore.Audio.Media._ID} = ?"
                val selectionArgs = arrayOf(songId.toString())
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME))
                    } else {
                        null
                    }
                }
            } catch (_: Exception) {
                null
            }

            val targetVolume = if (volumeName != null && volumeName != MediaStore.VOLUME_EXTERNAL) {
                volumeName
            } else {
                MediaStore.VOLUME_EXTERNAL_PRIMARY
            }
            MediaStore.Audio.Media.getContentUri(targetVolume, songId)
        } else {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        }
    }

    /**
     * Batched lookup of MediaStore content URIs for a collection of local song IDs,
     * avoiding N+1 ContentResolver queries on bulk edits.
     */
    fun getMediaStoreUris(context: Context, songIds: Collection<Long>): List<Uri> {
        val localIds = songIds.filter { it > 0L }.distinct()
        if (localIds.isEmpty()) return emptyList()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return localIds.map { id ->
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            }
        }

        val volumeById = HashMap<Long, String>(localIds.size)
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.VOLUME_NAME)
        localIds.chunked(500).forEach { batch ->
            val placeholders = batch.joinToString(",") { "?" }
            val selection = "${MediaStore.Audio.Media._ID} IN ($placeholders)"
            val selectionArgs = batch.map { it.toString() }.toTypedArray()
            try {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val volCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val vol = cursor.getString(volCol)
                        if (!vol.isNullOrBlank()) {
                            volumeById[id] = vol
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to VOLUME_EXTERNAL_PRIMARY below.
            }
        }

        return localIds.map { id ->
            val volumeName = volumeById[id]
            val targetVolume = if (volumeName != null && volumeName != MediaStore.VOLUME_EXTERNAL) {
                volumeName
            } else {
                MediaStore.VOLUME_EXTERNAL_PRIMARY
            }
            MediaStore.Audio.Media.getContentUri(targetVolume, id)
        }
    }

    /**
     * Legacy fallback for call sites where Context is unavailable.
     */
    fun getMediaStoreUri(songId: Long): Uri? {
        if (songId <= 0) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY, songId)
        } else {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        }
    }

    fun getAudioMediaStoreUris(context: Context, songId: Long): List<Uri> {
        if (songId <= 0) return emptyList()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return listOf(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId))
        }

        val specificVolumes = runCatching {
            MediaStore.getExternalVolumeNames(context)
        }.getOrDefault(emptySet())
            .filterNot { it == MediaStore.VOLUME_EXTERNAL }
            .sortedWith(compareBy<String> { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }.thenBy { it })

        return buildList {
            specificVolumes.forEach { volumeName ->
                add(MediaStore.Audio.Media.getContentUri(volumeName, songId))
            }
            add(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY, songId))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL, songId))
            }
        }.distinctBy { it.toString() }
    }

    fun isMediaStoreItemUriString(contentUriString: String): Boolean {
        val normalized = contentUriString.trim().lowercase()
        if (!normalized.startsWith("content://$MEDIASTORE_AUTHORITY/")) return false
        return normalized.substringAfterLast('/').toLongOrNull()?.let { it > 0 } == true
    }

    fun canUseSongIdForMediaStoreRequest(contentUriString: String): Boolean {
        val normalized = contentUriString.trim().lowercase()
        return normalized.isBlank() ||
            normalized.startsWith("/") ||
            normalized.startsWith("file://") ||
            isMediaStoreItemUriString(normalized)
    }

    fun resolveDeleteRequestUri(
        context: Context,
        songId: Long?,
        contentUriString: String,
        filePath: String
    ): Uri? {
        val parsedMediaStoreUri = parseMediaStoreItemUri(contentUriString)
        val parsedSongId = parsedMediaStoreUri?.lastPathSegment?.toLongOrNull()
        val candidates = buildList {
            if (songId != null && canUseSongIdForMediaStoreRequest(contentUriString)) {
                addAll(getAudioMediaStoreUris(context, songId))
            }
            if (parsedSongId != null) {
                addAll(getAudioMediaStoreUris(context, parsedSongId))
            }
            parsedMediaStoreUri?.let(::add)
            if (filePath.isNotBlank()) {
                runCatching { getMediaStoreUri(context, filePath) }.getOrNull()?.let(::add)
            }
        }.distinctBy { it.toString() }

        return candidates.firstOrNull { uri ->
            runCatching {
                context.contentResolver.query(uri, arrayOf(BaseColumns._ID), null, null, null)?.use { cursor ->
                    cursor.moveToFirst()
                } == true
            }.getOrDefault(false)
        }
    }

    private fun parseMediaStoreItemUri(contentUriString: String): Uri? {
        if (!isMediaStoreItemUriString(contentUriString)) return null
        return runCatching { Uri.parse(contentUriString.trim()) }.getOrNull()
    }

    /**
     * Returns the MediaStore content URI for a given file path.
     * Useful for non-audio files like .lrc that are indexed by MediaStore.
     */
    fun getMediaStoreUri(context: Context, filePath: String): Uri? {
        val hasVolumeName = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val projection = if (hasVolumeName) {
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.VOLUME_NAME)
        } else {
            arrayOf(MediaStore.Files.FileColumns._ID)
        }
        val selection = "${MediaStore.Files.FileColumns.DATA} = ?"
        val selectionArgs = arrayOf(filePath)
        val queryUri = MediaStore.Files.getContentUri("external")

        return context.contentResolver.query(queryUri, projection, selection, selectionArgs, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID))
                val volumeName = if (hasVolumeName) {
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.VOLUME_NAME))
                } else {
                    null
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val targetVolume = if (volumeName != null && volumeName != MediaStore.VOLUME_EXTERNAL) {
                        volumeName
                    } else {
                        MediaStore.VOLUME_EXTERNAL_PRIMARY
                    }
                    ContentUris.withAppendedId(MediaStore.Files.getContentUri(targetVolume), id)
                } else {
                    ContentUris.withAppendedId(queryUri, id)
                }
            } else {
                null
            }
        }
    }

    /**
     * Creates an IntentSender that, when launched, asks the user to grant
     * write access to the given MediaStore URIs.
     *
     * Returns null on Android < 11 or if [uris] is empty.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun createWriteRequestIntentSender(
        context: Context,
        uris: Collection<Uri>
    ): IntentSender? {
        if (uris.isEmpty()) return null

        val existingIds = try {
            val projection = arrayOf(MediaStore.Files.FileColumns._ID)
            val idList = uris.mapNotNull { it.lastPathSegment?.toLongOrNull() }
            if (idList.isEmpty()) {
                emptySet()
            } else {
                val selection = "${MediaStore.Files.FileColumns._ID} IN (${idList.joinToString(",") { "?" }})"
                val selectionArgs = idList.map { it.toString() }.toTypedArray()
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val idSet = mutableSetOf<Long>()
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    while (cursor.moveToNext()) {
                        idSet.add(cursor.getLong(idColumn))
                    }
                    idSet
                } ?: emptySet()
            }
        } catch (e: Exception) {
            emptySet<Long>()
        }

        val validUris = uris.filter { uri ->
            val id = uri.lastPathSegment?.toLongOrNull()
            id != null && id in existingIds
        }

        if (validUris.isEmpty()) return null

        return try {
            MediaStore.createWriteRequest(context.contentResolver, validUris).intentSender
        } catch (e: Exception) {
            Timber.tag("MediaStorePermissionHelper").e(e, "Failed to create write request for URIs: %s", validUris)
            null
        }
    }

    /**
     * Creates an IntentSender that, when launched, asks the user to confirm
     * deletion of the given MediaStore URIs.
     *
     * Returns null on Android < 11 or if [uris] is empty.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun createDeleteRequestIntentSender(
        context: Context,
        uris: Collection<Uri>
    ): IntentSender? {
        return createDeleteRequest(context, uris)?.intentSender
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun createDeleteRequest(
        context: Context,
        uris: Collection<Uri>
    ): DeleteRequest? {
        val distinctUris = uris.distinctBy { it.toString() }
        if (distinctUris.isEmpty()) return null

        createPlatformDeleteRequest(context, distinctUris)?.let { intentSender ->
            return DeleteRequest(
                intentSender = intentSender,
                acceptedUris = distinctUris,
                rejectedUris = emptyList()
            )
        }

        val acceptedUris = distinctUris.filter { uri ->
            createPlatformDeleteRequest(context, listOf(uri)) != null
        }
        if (acceptedUris.isEmpty()) return null

        val intentSender = createPlatformDeleteRequest(context, acceptedUris) ?: return null
        val acceptedUriStrings = acceptedUris.mapTo(mutableSetOf()) { it.toString() }
        return DeleteRequest(
            intentSender = intentSender,
            acceptedUris = acceptedUris,
            rejectedUris = distinctUris.filterNot { it.toString() in acceptedUriStrings }
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun createPlatformDeleteRequest(
        context: Context,
        uris: Collection<Uri>
    ): IntentSender? {
        return try {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Convenience: creates a write-request IntentSender for a single song ID.
     * Returns null for cloud songs or Android < 11.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun createWriteRequestForSong(context: Context, songId: Long): IntentSender? {
        val uri = getMediaStoreUri(context, songId) ?: return null
        return createWriteRequestIntentSender(context, listOf(uri))
    }

    /**
     * Convenience: creates a delete-request IntentSender for a single song ID.
     * Returns null for cloud songs or Android < 11.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun createDeleteRequestForSong(context: Context, songId: Long): IntentSender? {
        val uri = getMediaStoreUri(context, songId) ?: return null
        return createDeleteRequestIntentSender(context, listOf(uri))
    }
}
