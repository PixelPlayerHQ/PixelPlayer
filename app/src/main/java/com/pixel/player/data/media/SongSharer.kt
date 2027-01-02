package com.pixel.player.data.media

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toFile
import androidx.core.net.toUri
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.isUserFile
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.utils.MediaStorePermissionHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/** What another app can be given of a song. */
sealed interface ShareableSong {
    /** Audio other apps can read from [uri]; [fileName] is what to call it there. */
    data class AudioFile(val uri: Uri, val fileName: String) : ShareableSong

    /** A station, or a song of YouTube Music: [url] is all there is to give. */
    data class Station(val name: String, val url: String) : ShareableSong

    /** A server song: only its download can be handed out. */
    data object NeedsDownload : ShareableSong

    data object Missing : ShareableSong
}

/** An archive of [songCount] songs; the [skippedCount] others could not be read or have no file. */
data class SongArchive(val uri: Uri, val songCount: Int, val skippedCount: Int)

/** Songs that carry the same audio file share one key, so an album image is archived once. */
internal fun archiveKey(song: Song): String =
    if (song.isCueTrack) "cue:${song.contentUriString.ifBlank { song.path }}" else "song:${song.id}"

/**
 * A CUE track shares its whole album image under the image's own name, not under one track's
 * title. Other songs are named after their title.
 */
internal fun sharedAudioFileName(song: Song, extension: String): String =
    if (song.isCueTrack) {
        File(song.path).name.ifBlank { shareFileName(song.album, extension) }
    } else {
        shareFileName(song.title, extension)
    }

/** Turns songs of every source into something other apps can open. */
class SongSharer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val cloudOfflineRepository: dagger.Lazy<CloudOfflineRepository>
) {
    suspend fun shareable(song: Song): ShareableSong = withContext(Dispatchers.IO) {
        when (SongSource.of(song)) {
            // While a station plays, the title is the song it announces. The album stays its name.
            SongSource.RADIO -> ShareableSong.Station(name = song.album, url = song.contentUriString)
            SongSource.YOUTUBE -> YouTubeIds.videoIdOf(song.contentUriString)
                ?.let { ShareableSong.Station(name = song.title, url = YOUTUBE_MUSIC_SONG + it) }
                ?: ShareableSong.Missing
            SongSource.SERVER ->
                cloudOfflineRepository.get().resolveLocalUri(song.contentUriString)?.toFile()?.let { ownCopy(song, it) }
                    ?: ShareableSong.NeedsDownload
            SongSource.LOCAL, SongSource.EXTERNAL -> deviceFile(song) ?: ShareableSong.Missing
        }
    }

    /** Puts [songs] into one archive for sharing, or returns null when none of them can be read. */
    suspend fun archive(songs: List<Song>): SongArchive? = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, ARCHIVE_DIRECTORY).apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val archive = File(directory, "PixelPlayer_Songs_$timestamp.zip")
        // CUE tracks of one album image share a single file, so the image goes into the archive once.
        val uniqueSongs = songs.distinctBy(::archiveKey)
        val includedKeys = HashSet<String>()
        val songCount = writeSongArchive(archive, uniqueSongs) { song ->
            val file = shareable(song) as? ShareableSong.AudioFile ?: return@writeSongArchive null
            context.contentResolver.openInputStream(file.uri)?.let {
                includedKeys += archiveKey(song)
                file.fileName to it
            }
        }
        if (songCount == 0) {
            null
        } else {
            val skipped = songs.count { archiveKey(it) !in includedKeys }
            SongArchive(contentUriOf(archive), songCount, skipped)
        }
    }

    private fun deviceFile(song: Song): ShareableSong.AudioFile? {
        val address = song.contentUriString
        if (address.startsWith("content://", ignoreCase = true)) {
            return ShareableSong.AudioFile(address.toUri(), sharedAudioFileName(song, song.path.extension()))
        }
        val path = if (address.startsWith("file://", ignoreCase = true)) address.toUri().path else song.path
        if (path.isNullOrBlank()) return null
        val file = File(path)
        // The app's own copy of a file opened from another app.
        if (!isUserFile(path, context.dataDir)) return if (file.isFile) ownCopy(song, file) else null
        return MediaStorePermissionHelper.getMediaStoreUri(context, path)
            ?.let { ShareableSong.AudioFile(it, sharedAudioFileName(song, path.extension())) }
    }

    /** Copies in the app's storage are named after ids, so they get the song's name. */
    private fun ownCopy(song: Song, file: File): ShareableSong.AudioFile {
        val fileName = sharedAudioFileName(song, file.path.extension())
        return ShareableSong.AudioFile(contentUriOf(file, fileName), fileName)
    }

    private fun contentUriOf(file: File, displayName: String = file.name): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.provider", file, displayName)

    companion object {
        /** In the cache directory. An app that received an archive reads it from here. */
        const val ARCHIVE_DIRECTORY = "shared_zips"

        private const val YOUTUBE_MUSIC_SONG = "https://music.youtube.com/watch?v="
    }
}

/**
 * Writes the songs [open] finds a name and a stream for into [archive] and returns how many that
 * were. Without any, or when writing fails, no archive is left behind.
 */
internal suspend fun writeSongArchive(
    archive: File,
    songs: List<Song>,
    open: suspend (Song) -> Pair<String, InputStream>?
): Int {
    var written = 0
    try {
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            // Audio is compressed already.
            zip.setLevel(Deflater.NO_COMPRESSION)
            val usedNames = HashSet<String>()
            for (song in songs) {
                currentCoroutineContext().ensureActive()
                val (fileName, content) = openOrNull(song, open) ?: continue
                content.use {
                    zip.putNextEntry(ZipEntry(uniqueName(fileName, usedNames)))
                    it.copyTo(zip)
                    zip.closeEntry()
                }
                written++
            }
        }
    } catch (e: Exception) {
        archive.delete()
        throw e
    }
    if (written == 0) archive.delete()
    return written
}

private suspend fun openOrNull(
    song: Song,
    open: suspend (Song) -> Pair<String, InputStream>?
): Pair<String, InputStream>? = try {
    open(song)
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    Timber.w(e, "Could not open a song to share")
    null
} catch (e: SecurityException) {
    Timber.w(e, "Could not open a song to share")
    null
}

private fun uniqueName(fileName: String, usedNames: MutableSet<String>): String {
    val name = fileName.substringBeforeLast('.')
    val extension = fileName.substringAfterLast('.')
    var candidate = fileName
    var counter = 1
    while (!usedNames.add(candidate.lowercase(Locale.ROOT))) candidate = "${name}_${counter++}.$extension"
    return candidate
}

private val FORBIDDEN_IN_FILE_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

internal fun shareFileName(title: String, extension: String): String {
    val name = title.replace(FORBIDDEN_IN_FILE_NAMES, "_").trim().take(100).ifEmpty { "audio" }
    return "$name.$extension"
}

/** The extension of an audio file; "mp3" for a path without one. */
private fun String.extension(): String =
    substringAfterLast('/').substringAfterLast('.', "").takeIf { it.length in 1..4 } ?: "mp3"
