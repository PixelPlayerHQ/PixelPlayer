package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.net.Uri
import com.pixel.player.R
import com.pixel.player.data.media.CoverArtUpdate
import com.pixel.player.data.media.CustomMetadataChanges
import com.pixel.player.data.media.ImageCacheManager
import com.pixel.player.data.media.InterruptedSaveResumeResult
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.FileDeletionUtils
import com.pixel.player.utils.LyricsUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

class MetadataEditStateHolder @Inject constructor(
    private val songMetadataEditor: SongMetadataEditor,
    private val musicRepository: MusicRepository,
    private val imageCacheManager: ImageCacheManager,
    private val themeStateHolder: ThemeStateHolder,
    @ApplicationContext private val context: Context
) {

    data class MetadataEditResult(
        val success: Boolean,
        val updatedSong: Song? = null,
        val updatedAlbumArtUri: String? = null,
        val parsedLyrics: Lyrics? = null,
        val error: MetadataEditError? = null,
        /** Text for the user in the app language; null when the edit succeeded. */
        val errorMessage: String? = null
    ) {
        fun getUserFriendlyErrorMessage(): String = errorMessage.orEmpty()
    }

    /** What to tell the user about [error]; [detail] is what the editor reported. */
    private fun userMessage(error: MetadataEditError?, detail: String?): String = when (error) {
        MetadataEditError.FILE_NOT_FOUND -> context.getString(R.string.metadata_error_file_not_found)
        MetadataEditError.NO_WRITE_PERMISSION -> context.getString(R.string.metadata_error_no_write_permission)
        // Names the field that was rejected.
        MetadataEditError.INVALID_INPUT -> detail ?: context.getString(R.string.metadata_error_invalid_input)
        MetadataEditError.UNSUPPORTED_FORMAT -> context.getString(R.string.metadata_error_unsupported_format)
        MetadataEditError.TAGLIB_ERROR -> context.getString(R.string.metadata_error_write_failed)
        MetadataEditError.TIMEOUT -> context.getString(R.string.metadata_error_timeout)
        MetadataEditError.FILE_CORRUPTED -> context.getString(R.string.metadata_error_file_corrupted)
        MetadataEditError.IO_ERROR -> context.getString(R.string.metadata_error_io)
        // SongMetadataEditor always resolves this message from a string resource.
        MetadataEditError.WRITE_INTERRUPTED -> detail ?: context.getString(R.string.metadata_edit_write_interrupted)
        // The detail is a raw exception message, which is only logged.
        MetadataEditError.UNKNOWN, null -> context.getString(R.string.metadata_error_unknown)
    }

    /** MediaStore URIs of songs left cut off by an interrupted save that need write access to be restored. */
    val songsAwaitingWriteAccess: Flow<List<Uri>>
        get() = songMetadataEditor.songsAwaitingWriteAccess

    /** Restores the songs left cut off by interrupted saves that can be written now. */
    suspend fun resumeInterruptedWriteBacks(): InterruptedSaveResumeResult =
        songMetadataEditor.resumeInterruptedWriteBacks()

    suspend fun saveMetadata(
        song: Song,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        newAlbumArtist: String,
        newComposer: String,
        newGenre: String,
        newLyrics: String,
        newTrackNumber: Int,
        newDiscNumber: Int?,
        newReplayGainTrackGainDb: String? = null,
        newReplayGainAlbumGainDb: String? = null,
        coverArtUpdate: CoverArtUpdate?,
        customMetadataChanges: CustomMetadataChanges = CustomMetadataChanges()
    ): MetadataEditResult = withContext(Dispatchers.IO) {
        
        Timber.tag("MetadataEditStateHolder").d("Starting saveMetadata for: ${song.title}")

        val finalCoverArtUpdate = if (coverArtUpdate == null) {
            val existingMetadata = try {
                 com.pixel.player.data.media.AudioMetadataReader.read(java.io.File(song.path))
            } catch (e: Exception) {
                null
            }
            if (existingMetadata?.artwork != null) {
                Timber.tag("MetadataEditStateHolder").d("Preserving existing embedded artwork")
                CoverArtUpdate(existingMetadata.artwork.bytes, existingMetadata.artwork.mimeType ?: "image/jpeg")
            } else {
                null
            }
        } else if (coverArtUpdate.isDeletion) {
            Timber.tag("MetadataEditStateHolder").d("Artwork deletion requested, skipping preservation")
            coverArtUpdate
        } else {
            coverArtUpdate
        }

        val trimmedLyrics = newLyrics.trim()
        val normalizedLyrics = trimmedLyrics.takeIf { it.isNotBlank() }
        val parsedLyrics = normalizedLyrics?.let { LyricsUtils.parseLyrics(it) }
        val resolvedSongId = resolveSongIdForMetadataEdit(song)

        if (resolvedSongId == null) {
            Timber.tag("MetadataEditStateHolder").w("Cannot edit metadata for non-numeric song id: ${song.id}")
            return@withContext MetadataEditResult(
                success = false,
                error = MetadataEditError.INVALID_INPUT,
                errorMessage = context.getString(R.string.metadata_error_unsupported_source)
            )
        }

        val result = songMetadataEditor.editSongMetadata(
            newTitle = newTitle,
            newArtist = newArtist,
            newAlbum = newAlbum,
            newAlbumArtist = newAlbumArtist.trim().takeIf { it.isNotBlank() },
            newComposer = newComposer.trim().takeIf { it.isNotBlank() },
            newGenre = newGenre,
            newLyrics = trimmedLyrics,
            newTrackNumber = newTrackNumber,
            newDiscNumber = newDiscNumber,
            newReplayGainTrackGainDb = newReplayGainTrackGainDb,
            newReplayGainAlbumGainDb = newReplayGainAlbumGainDb,
            customMetadataChanges = customMetadataChanges,
            coverArtUpdate = finalCoverArtUpdate,
            songId = resolvedSongId,
        )

        Timber.tag("MetadataEditStateHolder").d("Editor result: success=${result.success}, error=${result.error}")

        if (result.success) {
            val refreshedAlbumArtUri = if (coverArtUpdate?.isDeletion == true) {
                null
            } else {
                result.updatedAlbumArtUri ?: song.albumArtUriString
            }
            
            if (normalizedLyrics != null) {
                musicRepository.updateLyrics(resolvedSongId, normalizedLyrics)
            } else {
                musicRepository.resetLyrics(resolvedSongId)
            }

            val updatedSong = song.copy(
                title = newTitle,
                artist = newArtist,
                album = newAlbum,
                albumArtist = newAlbumArtist.trim().takeIf { it.isNotBlank() },
                genre = newGenre,
                lyrics = normalizedLyrics,
                trackNumber = newTrackNumber,
                discNumber = newDiscNumber,
                albumArtUriString = refreshedAlbumArtUri,
            )

            val freshSongFromRepo = try {
                musicRepository.getSong(song.id).first() ?: updatedSong
            } catch (e: Exception) {
                updatedSong
            }

            val freshSong = freshSongFromRepo.copy(
                albumArtUriString = refreshedAlbumArtUri
            )

            val uriToInvalidate = if (coverArtUpdate?.isDeletion == true) song.albumArtUriString else refreshedAlbumArtUri
            if (uriToInvalidate != null) {
                imageCacheManager.invalidateCoverArtCaches(uriToInvalidate)
            }
            
            themeStateHolder.forceRegenerateColorScheme(refreshedAlbumArtUri)

            MetadataEditResult(
                success = true,
                updatedSong = freshSong,
                updatedAlbumArtUri = freshSong.albumArtUriString,
                parsedLyrics = parsedLyrics
            )
        } else {
            Timber.tag("MetadataEditStateHolder").w("Metadata edit failed: ${result.error} - ${result.errorMessage}")
            MetadataEditResult(
                success = false,
                error = result.error,
                errorMessage = userMessage(result.error, result.errorMessage)
            )
        }
    }

    suspend fun deleteSong(song: Song): Boolean = withContext(Dispatchers.IO) {
        val fileInfo = FileDeletionUtils.getFileInfo(song.path)
        when {
            // Already gone from disk: nothing to delete, let the caller drop it from the library.
            !fileInfo.exists -> true
            fileInfo.canWrite -> FileDeletionUtils.deleteFile(context, song.path)
            else -> false
        }
    }

    private fun resolveSongIdForMetadataEdit(song: Song): Long? {
        song.id.toLongOrNull()?.let { return it }

        val uriCandidates = buildList {
            if (song.contentUriString.isNotBlank()) add(song.contentUriString)
            if (song.id.startsWith("external:")) add(song.id.removePrefix("external:"))
        }

        for (rawUri in uriCandidates) {
            val parsedUri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: continue
            if (parsedUri.scheme != "content") continue

            parsedUri.lastPathSegment?.toLongOrNull()?.let { return it }
        }

        return null
    }
}
