package com.pixel.player.data.cue

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.pixel.player.data.worker.RawSongData
import com.pixel.player.utils.normalizeMetadataTextOrEmpty
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Reads the `.cue` files in the folders the user linked and turns every track of them into a
 * virtual song over the album image: the audio file stays untouched, the song is just its
 * `[startMs, endMs)` window inside it.
 *
 * The scanner needs the MediaStore audio rows to resolve the image a sheet's `FILE` names and its
 * real duration. Images named by a sheet are reported in [CueScanResult.claimedImagePaths] so the
 * normal MediaStore scan leaves them out of the library instead of listing the whole album as one
 * song.
 */
@Singleton
class CueLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver = context.contentResolver

    internal suspend fun scan(
        treeUris: List<String>,
        isBlocked: (String) -> Boolean,
    ): CueScanResult = withContext(Dispatchers.IO) {
        if (treeUris.isEmpty()) return@withContext CueScanResult.EMPTY
        val images = readMediaStoreImages(isBlocked)
        if (images.isEmpty()) return@withContext CueScanResult.EMPTY

        val roots = storageRoots()
        val imagesByDir = images.values.groupBy { File(it.path).parent.orEmpty() }
        val claimed = HashSet<String>()
        val songs = ArrayList<RawSongData>()
        val visitedFolders = HashSet<String>()

        for (treeUriString in treeUris) {
            val treeUri = try {
                Uri.parse(treeUriString)
            } catch (e: Exception) {
                Timber.w(e, "Ignoring malformed CUE tree URI")
                continue
            }
            if (!DocumentsContract.isTreeUri(treeUri)) continue
            val treeRoot = try {
                DocumentsContract.getTreeDocumentId(treeUri)
            } catch (e: Exception) {
                Timber.w(e, "CUE tree %s is not readable: %s", treeUriString, e.message)
                continue
            }

            for ((dir, dirImages) in imagesByDir.toSortedMap()) {
                if (dir in visitedFolders) continue
                if (!mayHoldCueImage(dirImages.map { it.durationMs })) continue
                val folderDocId = documentIdForFolder(dir, roots) ?: continue
                if (!isUnderTree(folderDocId, treeRoot)) continue
                visitedFolders += dir

                val cueDocs = try {
                    listCueDocuments(treeUri, folderDocId)
                } catch (e: Exception) {
                    Timber.w(e, "Cannot list CUE folder %s", dir)
                    continue
                }
                if (cueDocs.isEmpty()) continue

                for (doc in cueDocs.sortedBy { it.displayName }) {
                    val cuePath = "$dir/${doc.displayName}"
                    if (isBlocked(dir)) continue
                    val bytes = try {
                        readCueBytes(doc.uri)
                    } catch (e: Exception) {
                        Timber.w(e, "Cannot read CUE sheet %s", cuePath)
                        continue
                    } ?: continue
                    val sheet = try {
                        CueParser.parse(bytes)
                    } catch (e: Exception) {
                        Timber.w(e, "Cannot parse CUE sheet %s", cuePath)
                        null
                    } ?: continue

                    val cueModifiedSeconds = normalizeEpochSeconds(doc.lastModifiedMs)
                    for (file in sheet.files) {
                        if (!shouldClaimCueFile(file)) continue
                        val image = resolveImage(file.fileName, dir, imagesByDir) ?: continue
                        if (image.path in claimed) continue
                        val trackSongs = buildTracks(
                            cuePath = cuePath,
                            sheet = sheet,
                            file = file,
                            image = image,
                            cueModifiedSeconds = cueModifiedSeconds,
                        )
                        if (trackSongs.isEmpty()) continue
                        claimed += image.path
                        songs += trackSongs
                    }
                }
            }
        }
        CueScanResult(songs = songs, claimedImagePaths = claimed)
    }

    private fun buildTracks(
        cuePath: String,
        sheet: CueSheet,
        file: CueFile,
        image: CueImage,
        cueModifiedSeconds: Long,
    ): List<RawSongData> {
        // Without its length the last track has no end. Leaving that track out would hide its audio,
        // so the image stays one song.
        if (image.durationMs <= 0L) return emptyList()
        val result = ArrayList<RawSongData>(file.tracks.size)
        for (track in file.tracks) {
            val start = track.startMs
            val end = minOf(track.endMs ?: image.durationMs, image.durationMs)
            if (end <= start) continue
            val number = track.number
            val title = track.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Track ${number.toString().padStart(2, '0')}"
            val artist = track.performer?.trim()?.takeIf { it.isNotEmpty() }
                ?: sheet.performer?.trim()?.takeIf { it.isNotEmpty() }
                ?: image.artist
            val album = sheet.title?.trim()?.takeIf { it.isNotEmpty() } ?: image.album
            val albumArtist = sheet.performer?.trim()?.takeIf { it.isNotEmpty() } ?: image.albumArtist
            val modified = maxOf(cueModifiedSeconds, image.dateModified)
            result += RawSongData(
                id = cueTrackId("$cuePath|${file.fileName}|$number"),
                albumId = image.albumId,
                artistId = image.artistId,
                filePath = image.path,
                parentDir = File(image.path).parent.orEmpty(),
                mimeType = image.mimeType,
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                duration = end - start,
                trackNumber = number,
                discNumber = sheet.discNumber ?: image.discNumber,
                year = sheet.year ?: image.year,
                dateAdded = image.dateAdded,
                dateModified = modified,
                genre = sheet.genre ?: image.genre,
                cueStartMs = start,
                cueEndMs = end,
                cueImageId = image.id,
            )
        }
        return result
    }

    private fun resolveImage(fileName: String, dir: String, imagesByDir: Map<String, List<CueImage>>): CueImage? {
        val folder = cueImageFolder(fileName, dir)
        // Shared storage does not tell the case of names apart.
        val images = imagesByDir[folder]
            ?: imagesByDir.entries.firstOrNull { it.key.equals(folder, ignoreCase = true) }?.value
            ?: return null
        val path = resolveCueImagePath(fileName, dir, images.map { it.path }) ?: return null
        return images.firstOrNull { it.path == path }
    }

    private data class CueImage(
        val id: Long,
        val path: String,
        val mimeType: String?,
        val durationMs: Long,
        val albumId: Long,
        val artistId: Long,
        val title: String,
        val artist: String,
        val album: String,
        val albumArtist: String?,
        val discNumber: Int?,
        val year: Int,
        val dateAdded: Long,
        val dateModified: Long,
        val genre: String?,
    )

    private fun readMediaStoreImages(isBlocked: (String) -> Boolean): Map<String, CueImage> {
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projection += MediaStore.Audio.Media.GENRE
        }
        val result = HashMap<String, CueImage>()
        resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection.toTypedArray(),
            null,
            null,
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val artistIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val albumArtistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            } else -1

            while (cursor.moveToNext()) {
                try {
                    val data = cursor.getString(dataCol)?.takeIf { it.isNotBlank() } ?: continue
                    val parent = data.substringBeforeLast('/', missingDelimiterValue = "")
                    if (parent.isNotEmpty() && isBlocked(parent)) continue
                    result[data] = CueImage(
                        id = cursor.getLong(idCol),
                        path = data,
                        mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) else null,
                        durationMs = cursor.getLong(durationCol),
                        albumId = cursor.getLong(albumIdCol),
                        artistId = cursor.getLong(artistIdCol),
                        title = cursor.getString(titleCol).normalizeMetadataTextOrEmpty().ifEmpty { "Unknown Title" },
                        artist = cursor.getString(artistCol).normalizeMetadataTextOrEmpty().ifEmpty { "Unknown Artist" },
                        album = cursor.getString(albumCol).normalizeMetadataTextOrEmpty().ifEmpty { "Unknown Album" },
                        albumArtist = if (albumArtistCol >= 0) {
                            cursor.getString(albumArtistCol)?.normalizeMetadataTextOrEmpty()?.takeIf { it.isNotBlank() }
                        } else null,
                        discNumber = (cursor.getInt(trackCol) / 1000).takeIf { it > 0 },
                        year = cursor.getInt(yearCol),
                        dateAdded = cursor.getLong(dateAddedCol),
                        dateModified = cursor.getLong(dateModifiedCol),
                        genre = if (genreCol >= 0) cursor.getString(genreCol) else null,
                    )
                } catch (e: Exception) {
                    Timber.w(e, "Skipping unreadable MediaStore row while looking up CUE images")
                }
            }
        }
        return result
    }

    private data class CueDocument(val uri: Uri, val displayName: String, val lastModifiedMs: Long)

    private fun listCueDocuments(treeUri: Uri, folderDocId: String): List<CueDocument> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
        val docs = ArrayList<CueDocument>()
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeIndex)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: continue
                if (!name.endsWith(".cue", ignoreCase = true)) continue
                val docId = cursor.getString(idIndex) ?: continue
                val modified = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                    cursor.getLong(modifiedIndex)
                } else 0L
                docs += CueDocument(
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                    displayName = name,
                    lastModifiedMs = modified,
                )
            }
        }
        return docs
    }

    /** Reads at most [MAX_CUE_BYTES]; a file larger than that is not a CUE sheet. */
    private fun readCueBytes(uri: Uri): ByteArray? {
        val stream = resolver.openInputStream(uri) ?: throw IOException("Unable to open $uri")
        return stream.use { input -> readLimited(input, MAX_CUE_BYTES) }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Maps an absolute shared-storage folder path to the document ID the external storage
     * provider uses, like `primary:Music/Album`, so only folders that hold audio files are listed.
     */
    private fun documentIdForFolder(folderPath: String, roots: List<Pair<String, String>>): String? {
        for ((rootPath, volumeName) in roots) {
            val prefix = rootPath.trimEnd('/') + "/"
            if (folderPath == rootPath || folderPath.startsWith(prefix)) {
                val relative = folderPath.removePrefix(rootPath).trimStart('/')
                return if (relative.isEmpty()) "$volumeName:" else "$volumeName:$relative"
            }
        }
        return null
    }

    private fun isUnderTree(folderDocId: String, treeRootDocId: String): Boolean {
        if (treeRootDocId.endsWith(":")) return folderDocId.startsWith(treeRootDocId)
        return folderDocId == treeRootDocId || folderDocId.startsWith("$treeRootDocId/")
    }

    /** (absolute path, document volume name) of the shared storage roots, primary first. */
    private fun storageRoots(): List<Pair<String, String>> {
        val roots = ArrayList<Pair<String, String>>()
        val primary = Environment.getExternalStorageDirectory().absolutePath
        roots += primary to "primary"
        context.getExternalFilesDirs(null).forEach { dir ->
            val path = dir?.absolutePath ?: return@forEach
            val marker = "/Android/data/"
            val index = path.indexOf(marker)
            if (index <= 0) return@forEach
            val root = path.substring(0, index)
            val volume = File(root).name
            if (roots.none { it.first == root }) roots += root to volume
        }
        return roots
    }

    private fun normalizeEpochSeconds(value: Long): Long = when {
        value <= 0L -> 0L
        value >= 100_000_000_000L -> value / 1_000L
        else -> value
    }

    private companion object {
        const val MAX_CUE_BYTES = 512 * 1024
    }
}

private const val MAX_FILES_PER_CUE_FOLDER = 4
private const val MIN_CUE_IMAGE_MS = 15 * 60_000L

/**
 * Whether a folder with audio files of these [durationsMs] is searched for sheets. An album image
 * lies alone or with a few others, or is at least long, as in a box set with one per disc. Leaving
 * out ordinary folders full of songs keeps the queries to the folders few on every sync.
 */
internal fun mayHoldCueImage(durationsMs: List<Long>): Boolean =
    durationsMs.size <= MAX_FILES_PER_CUE_FOLDER || durationsMs.any { it >= MIN_CUE_IMAGE_MS }

/**
 * A CUE file is only turned into virtual tracks when it splits its image into more than one
 * track. A one-track file is the ordinary song MediaStore already lists: claiming it would hide
 * its original id, tags and file actions, and multi-file split sheets would end up half converted.
 */
internal fun shouldClaimCueFile(file: CueFile): Boolean = file.tracks.size > 1

/**
 * The folder in which a sheet in [dir] expects the file of its `FILE` line. A full path comes from
 * the computer the disc was ripped on and says nothing here, so such a file is expected next to
 * the sheet.
 */
internal fun cueImageFolder(fileName: String, dir: String): String {
    val name = cueImageName(fileName)
    val isFullPath = name.startsWith('/') || DRIVE_LETTER.containsMatchIn(name)
    if (isFullPath || '/' !in name) return dir
    return File(dir, name).normalize().parent ?: dir
}

private fun cueImageName(fileName: String): String = fileName.trim().trim('"').replace('\\', '/')

private val DRIVE_LETTER = Regex("^[A-Za-z]:")

/**
 * Finds the audio file a sheet's `FILE` line names among [imagePaths], and only in its
 * [cueImageFolder]: a file of the same name in another folder is another recording. An exact name
 * wins. Sheets often keep an old extension after the rip was converted, so a single file with the
 * same name stem fits; several candidates are too ambiguous to guess.
 */
internal fun resolveCueImagePath(fileName: String, dir: String, imagePaths: List<String>): String? {
    val baseName = cueImageName(fileName).substringAfterLast('/')
    val folder = cueImageFolder(fileName, dir)
    val images = imagePaths.map(::File).filter { it.parent.equals(folder, ignoreCase = true) }
    images.firstOrNull { it.name.equals(baseName, ignoreCase = true) }?.let { return it.path }
    val stem = baseName.substringBeforeLast('.')
    if (stem.isEmpty()) return null
    return images.singleOrNull { it.name.substringBeforeLast('.').equals(stem, ignoreCase = true) }?.path
}

/** Result of reading the linked CUE folders in one sync. */
internal data class CueScanResult(
    val songs: List<RawSongData>,
    val claimedImagePaths: Set<String>,
) {
    companion object {
        val EMPTY = CueScanResult(emptyList(), emptySet())
    }
}

/**
 * Virtual song ids live in `[2^60, 2^61)`: above any MediaStore audio id, below the parked-id
 * range [LocalSongStore] hands out for files that got a new id (`[Long.MAX_VALUE / 2, MAX)`),
 * and positive, which keeps them local songs in [com.pixel.player.data.model.SongSource].
 */
internal const val CUE_SONG_ID_BASE = 1L shl 60
internal const val CUE_SONG_ID_SPAN = 1L shl 59

/** Whether [songId] is a track of a CUE sheet, whose file is known to MediaStore under another id. */
internal fun isCueSongId(songId: Long): Boolean = songId in CUE_SONG_ID_BASE until CUE_SONG_ID_BASE + CUE_SONG_ID_SPAN

/** Stable id of one CUE track, derived from the sheet path, image name and track number. */
fun cueTrackId(key: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    var value = 0L
    for (index in 0 until 8) {
        value = (value shl 8) or (digest[index].toLong() and 0xFF)
    }
    return CUE_SONG_ID_BASE + (value and (CUE_SONG_ID_SPAN - 1))
}
