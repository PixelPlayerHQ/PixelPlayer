package com.pixel.player.data.loudness

import android.content.Context
import android.os.SystemClock
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pixel.player.data.media.ReplayGainManager
import com.pixel.player.data.media.audioWindow
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/**
 * Measures the loudness of local songs that have no ReplayGain track gain tag. Progress is saved
 * about every minute and when the run ends, so one stopped by the system picks up where it left
 * off next time. Every save writes the whole cache, which holds an entry per song.
 */
@HiltWorker
class LoudnessScanWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val replayGainManager: ReplayGainManager,
    private val analyzer: LoudnessAnalyzer,
    private val store: LoudnessStore,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            if (!userPreferencesRepository.loudnessAnalysisEnabledFlow.first()) return@withLock Result.success()
            store.load()

            val songs = musicRepository.getAllSongsOnce().filter(::isLocalFile)
            store.updateSongs(songs.associate { it.id to it.albumId })

            val pending = songs.filter { song ->
                val file = File(song.path)
                if (!file.isFile) return@filter false
                val measured = store.entryForSong(song.id)
                if (measured != null && measured.isOf(song) && measured.matches(file)) return@filter false
                val skipped = store.skippedSong(song.id)?.takeIf { it.isOf(song) && it.matches(file) }
                skipped == null || skipped.isWorthRetrying
            }
            Timber.tag(TAG).d("Loudness scan: %d of %d local songs to check", pending.size, songs.size)

            var done = 0
            var savedAtMs = SystemClock.elapsedRealtime()
            setProgress(progressData(done, pending.size))
            try {
                for (sameFile in groupByDecodedFile(pending)) {
                    ensureActive()
                    measure(sameFile)
                    val reported = done / REPORT_EVERY
                    done += sameFile.size
                    if (done / REPORT_EVERY != reported) setProgress(progressData(done, pending.size))
                    if (SystemClock.elapsedRealtime() - savedAtMs >= SAVE_INTERVAL_MS) {
                        store.save()
                        savedAtMs = SystemClock.elapsedRealtime()
                    }
                }
            } finally {
                store.replaceAlbumLoudness(computeAlbumLoudness(songs, store::entryForSong))
                store.save()
            }
            Result.success()
        }
    }

    /** Measures [songs], which all play from one file, while decoding it once. */
    private suspend fun measure(songs: List<Song>) {
        val path = songs.first().path
        val file = File(path)
        val size = file.length()
        val modified = file.lastModified()
        if (replayGainManager.readTagReplayGainUncached(file)?.trackGainDb != null) {
            songs.forEach { store.markSkipped(skipOf(it, size, modified)) }
            return
        }
        val results = analyzer.analyze(path, songs.map { it.audioWindow })
        songs.zip(results) { song, analysis -> remember(song, analysis, file, size, modified) }
    }

    private fun remember(song: Song, analysis: LoudnessAnalysis, file: File, size: Long, modified: Long) {
        val skip = skipOf(song, size, modified)
        val measurement = when (analysis) {
            is LoudnessAnalysis.Measured -> analysis.loudness
            LoudnessAnalysis.Unmeasurable -> {
                store.markSkipped(skip)
                return
            }
            LoudnessAnalysis.Failed -> {
                val earlierFailures = store.skippedSong(song.id)
                    ?.takeIf { it.isOf(song) && it.matches(file) }?.failedAttempts ?: 0
                store.markSkipped(skip.copy(failedAttempts = earlierFailures + 1))
                return
            }
        }
        store.put(
            LoudnessEntry(
                songId = song.id,
                path = song.path,
                sizeBytes = size,
                lastModified = modified,
                albumId = song.albumId,
                integratedLufs = measurement.integratedLufs,
                gatedBlocks = measurement.gatedBlockCount,
                windowStartMs = song.audioWindow?.startMs,
                windowEndMs = song.audioWindow?.endMs,
            )
        )
    }

    private fun isLocalFile(song: Song): Boolean =
        song.path.startsWith("/") && song.navidromeId == null && song.jellyfinId == null

    companion object {
        private const val TAG = "LoudnessScanWorker"
        private const val REPORT_EVERY = 10
        private const val SAVE_INTERVAL_MS = 60_000L
        private val scanMutex = Mutex()
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"

        private fun progressData(done: Int, total: Int) = workDataOf(KEY_DONE to done, KEY_TOTAL to total)
    }
}

/** Whether this is the loudness of [song] as it is now, with the same part of the same file. */
internal fun LoudnessEntry.isOf(song: Song): Boolean =
    path == song.path && windowStartMs == song.audioWindow?.startMs && windowEndMs == song.audioWindow?.endMs

/** Whether [song] still is the same part of its file as when it was skipped. */
internal fun SkippedSong.isOf(song: Song): Boolean =
    windowStartMs == song.audioWindow?.startMs && windowEndMs == song.audioWindow?.endMs

internal fun skipOf(song: Song, sizeBytes: Long, lastModified: Long) = SkippedSong(
    songId = song.id,
    sizeBytes = sizeBytes,
    lastModified = lastModified,
    windowStartMs = song.audioWindow?.startMs,
    windowEndMs = song.audioWindow?.endMs,
)

/** The tracks of one album image together, every other song by itself, in the order of [songs]. */
internal fun groupByDecodedFile(songs: List<Song>): List<List<Song>> =
    songs.groupBy { if (it.audioWindow != null) it.path else it.id }.values.toList()

/**
 * Album loudness for every album whose songs were all measured; an album with a tagged or
 * unreadable song gets none, so album mode never mixes measured and tagged gains.
 */
internal fun computeAlbumLoudness(
    songs: List<Song>,
    entryFor: (String) -> LoudnessEntry?,
): Map<Long, Double> {
    val result = HashMap<Long, Double>()
    songs.groupBy { it.albumId }.forEach { (albumId, albumSongs) ->
        if (albumId <= 0L) return@forEach
        val measurements = albumSongs.map { song ->
            entryFor(song.id)?.takeIf { it.isOf(song) }?.measurement ?: return@forEach
        }
        LoudnessMeter.combine(measurements)?.let { result[albumId] = it.integratedLufs }
    }
    return result
}
