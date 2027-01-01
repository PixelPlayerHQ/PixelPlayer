package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.pixel.player.R
import com.pixel.player.data.media.ImageCacheManager
import com.pixel.player.data.media.InterruptedSaveResumeResult
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.ReplayGainManager
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.media.TrackBpmRepository
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.FileDeletionUtils
import com.pixel.player.utils.LyricsUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

private const val TAG = "MetadataEditStateHolder"

class MetadataEditStateHolder @Inject constructor(
    private val songMetadataEditor: SongMetadataEditor,
    private val musicRepository: MusicRepository,
    private val imageCacheManager: ImageCacheManager,
    private val themeStateHolder: ThemeStateHolder,
    private val replayGainManager: ReplayGainManager,
    private val trackBpmRepository: TrackBpmRepository,
    @ApplicationContext private val context: Context
) {

    data class MetadataEditResult(
        val success: Boolean,
        val updatedSong: Song? = null,
        /** The new lyrics, when the edit set some. */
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
        MetadataEditError.TAG_WRITE_FAILED -> context.getString(R.string.metadata_error_write_failed)
        MetadataEditError.NO_SPACE -> context.getString(R.string.metadata_error_no_space)
        MetadataEditError.OUT_OF_MEMORY -> context.getString(R.string.metadata_error_out_of_memory)
        MetadataEditError.LIBRARY_OUTDATED -> context.getString(R.string.metadata_error_library_outdated)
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

    /**
     * Applies [changes] to the song file and the library; what they leave out stays as it is in
     * both. A save that started runs to its end even when its screen is gone, because the lyrics
     * and the cached cover are updated only after the file.
     */
    suspend fun saveMetadata(
        song: Song,
        changes: SongTagChanges
    ): MetadataEditResult = withContext(Dispatchers.IO + NonCancellable) {
        val songId = resolveSongIdForMetadataEdit(song)
        if (songId == null) {
            Timber.tag(TAG).w("Cannot edit metadata for non-numeric song id: ${song.id}")
            return@withContext MetadataEditResult(
                success = false,
                error = MetadataEditError.INVALID_INPUT,
                errorMessage = context.getString(R.string.metadata_error_unsupported_source)
            )
        }

        val lyrics = changes.lyrics?.trim()
        // Read before the edit puts the new ones into the file.
        val replacedLyrics = if (lyrics.isNullOrEmpty()) null else musicRepository.currentLyrics(song)

        val result = songMetadataEditor.editSongMetadata(songId, song.path, changes)
        if (!result.success) {
            return@withContext MetadataEditResult(
                success = false,
                error = result.error,
                errorMessage = userMessage(result.error, result.errorMessage)
            )
        }

        replayGainManager.invalidate(song.path)
        trackBpmRepository.invalidate(song.path)

        when {
            lyrics == null -> Unit
            lyrics.isEmpty() -> musicRepository.resetLyrics(songId.toString())
            else -> musicRepository.updateLyrics(songId.toString(), lyrics, replacedLyrics)
        }

        val savedSong = musicRepository.getSong(song.id).first() ?: song.with(changes)
        val updatedSong = savedSong.copy(
            albumArtUriString = if (changes.coverArt != null) result.updatedAlbumArtUri else song.albumArtUriString
        )
        if (changes.coverArt != null) {
            imageCacheManager.invalidateCoverArtCaches(song.albumArtUriString, updatedSong.albumArtUriString)
            updatedSong.albumArtUriString?.let { themeStateHolder.forceRegenerateColorScheme(it) }
        }

        MetadataEditResult(
            success = true,
            updatedSong = updatedSong,
            parsedLyrics = lyrics?.takeIf { it.isNotEmpty() }?.let { LyricsUtils.parseLyrics(it) }
        )
    }

    /** A song that is not in the library, as an edit left its file. */
    private fun Song.with(changes: SongTagChanges): Song = copy(
        title = changes.title?.trim() ?: title,
        artist = changes.artist?.trim() ?: artist,
        artists = if (changes.artist != null) emptyList() else artists,
        album = changes.album?.trim() ?: album,
        albumArtist = if (changes.albumArtist != null) changes.albumArtist.trim().ifEmpty { null } else albumArtist,
        genre = if (changes.genre != null) changes.genre.trim().ifEmpty { null } else genre,
        lyrics = if (changes.lyrics != null) changes.lyrics.trim().ifEmpty { null } else lyrics,
        trackNumber = changes.trackNumber ?: trackNumber,
        discNumber = if (changes.discNumber != null) changes.discNumber.takeIf { it > 0 } else discNumber
    )

    /** Deletes the file of [song]; whether it is gone, so that the song can leave the library. */
    suspend fun deleteSong(song: Song): Boolean = withContext(Dispatchers.IO) {
        // Without a file on this device, a missing one says nothing about the song.
        when (SongSource.of(song)) {
            SongSource.SERVER, SongSource.YOUTUBE -> return@withContext false
            SongSource.LOCAL, SongSource.RADIO, SongSource.EXTERNAL -> Unit
        }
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
            // Ids of other providers, such as a document picked in Files, name other things.
            if (parsedUri.scheme != "content" || parsedUri.authority != MediaStore.AUTHORITY) continue

            parsedUri.lastPathSegment?.toLongOrNull()?.let { return it }
        }

        return null
    }
}
