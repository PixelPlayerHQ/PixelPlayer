package com.pixel.player.data.waveform

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import android.os.Process
import android.provider.OpenableColumns
import com.pixel.player.data.media.audioWindow
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Waveforms for songs whose audio is on the device: local files and finished offline downloads.
 * Cloud streams without a local copy are [WaveformState.Unavailable].
 */
@Singleton
class WaveformRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val decoder: WaveformDecoder,
    private val offlineRepository: CloudOfflineRepository
) {
    private val cache = WaveformDiskCache(File(context.cacheDir, CACHE_DIRECTORY))

    /** One background-priority thread: decodes never run in parallel or compete with playback. */
    private val decodeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                runnable.run()
            },
            "waveform-decoder"
        ).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /**
     * Emits [WaveformState.Ready] right away for a cached waveform. Otherwise emits
     * [WaveformState.Loading], waits [DECODE_START_DELAY_MS] so decoding never competes with the
     * start of playback, then decodes. Cancelling collection (the song changed) stops the decode.
     */
    fun waveform(song: Song): Flow<WaveformState> = flow {
        val source = resolveSource(song)
        if (source == null) {
            emit(WaveformState.Unavailable)
            return@flow
        }
        cache.read(source.key)?.let {
            emit(WaveformState.Ready(it))
            return@flow
        }
        emit(WaveformState.Loading)
        delay(DECODE_START_DELAY_MS)
        val decoded = withContext(decodeDispatcher) {
            val startedAt = System.nanoTime()
            decoder.decode(source.uri, source.key.window)?.also { waveform ->
                cache.write(source.key, waveform)
                Timber.d(
                    "Decoded waveform for song %s in %d ms",
                    song.id,
                    (System.nanoTime() - startedAt) / 1_000_000L
                )
            }
        }
        emit(if (decoded != null) WaveformState.Ready(decoded) else WaveformState.Unavailable)
    }.flowOn(Dispatchers.IO)

    private class Source(val uri: Uri, val key: WaveformCacheKey)

    private suspend fun resolveSource(song: Song): Source? {
        if (CloudOfflineRepository.isCloudSong(song)) {
            val uri = offlineRepository.resolveLocalUri(song.contentUriString) ?: return null
            val file = uri.path?.let(::File)?.takeIf { it.isFile } ?: return null
            return Source(uri, WaveformCacheKey(song.id, file.length(), file.lastModified()))
        }
        val contentUri = song.contentUriString
        val uri = when {
            contentUri.startsWith("content://") || contentUri.startsWith("file://") -> contentUri.toUri()
            contentUri.isBlank() && song.path.isNotBlank() -> File(song.path).toUri()
            else -> return null
        }
        val file = song.path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
        val key = if (file != null) {
            WaveformCacheKey(song.id, file.length(), file.lastModified(), song.audioWindow)
        } else {
            WaveformCacheKey(song.id, querySize(uri) ?: 0L, song.dateModified, song.audioWindow)
        }
        return Source(uri, key)
    }

    private fun querySize(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull()

    private companion object {
        const val CACHE_DIRECTORY = "waveforms"
        const val DECODE_START_DELAY_MS = 4_000L
    }
}
