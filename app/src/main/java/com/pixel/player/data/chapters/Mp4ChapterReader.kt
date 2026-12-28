package com.pixel.player.data.chapters

import android.content.ContentResolver
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.media3.common.MediaItem
import com.pixel.player.data.media.PlaybackFileResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Reads the chapters of the MP4 file a queue item plays from. A stream has no file to read. */
class Mp4ChapterReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playbackFiles: PlaybackFileResolver,
) {
    suspend fun read(mediaItem: MediaItem): List<SongChapter> = withContext(Dispatchers.IO) {
        try {
            open(mediaItem)?.use { Mp4Chapters.read(it.channel) }.orEmpty()
        } catch (e: IOException) {
            Timber.w(e, "Could not read the chapters of %s", mediaItem.mediaId)
            emptyList()
        } catch (e: SecurityException) {
            Timber.w(e, "No access to the chapters of %s", mediaItem.mediaId)
            emptyList()
        }
    }

    private suspend fun open(mediaItem: MediaItem): FileInputStream? {
        val file = playbackFiles.pathOf(mediaItem)?.let(::File)
        if (file?.canRead() == true) return FileInputStream(file)
        val uri = mediaItem.localConfiguration?.uri ?: return null
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return context.contentResolver.openFileDescriptor(uri, "r")?.let(ParcelFileDescriptor::AutoCloseInputStream)
    }
}
