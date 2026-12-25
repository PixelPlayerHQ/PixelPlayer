package com.pixel.player.data.loudness

import android.content.Context
import android.os.SystemClock
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pixel.player.data.media.ReplayGainManager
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
                if (measured != null && measured.path == song.path && measured.matches(file)) return@filter false
                val skipped = store.skippedSong(song.id)?.takeIf { it.matches(file) }
                skipped == null || skipped.isWorthRetrying
            }
            Timber.tag(TAG).d("Loudness scan: %d of %d local songs to check", pending.size, songs.size)

            var done = 0
            var savedAtMs = SystemClock.elapsedRealtime()
            setProgress(progressData(done, pending.size))
            try {
                for (song in pending) {
                    ensureActive()
                    measure(song)
                    done++
                    if (done % REPORT_EVERY == 0) setProgress(progressData(done, pending.size))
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

    private suspend fun measure(song: Song) {
        val file = File(song.path)
        val size = file.length()
        val modified = file.lastModified()
        val skip = SkippedSong(song.id, size, modified)
        if (replayGainManager.readTagReplayGainUncached(file)?.trackGainDb != null) {
            store.markSkipped(skip)
            return
        }
        val measurement = when (val analysis = analyzer.analyze(song.path)) {
            is LoudnessAnalysis.Measured -> analysis.loudness
            LoudnessAnalysis.Unmeasurable -> {
                store.markSkipped(skip)
                return
            }
            LoudnessAnalysis.Failed -> {
                val earlierFailures = store.skippedSong(song.id)?.takeIf { it.matches(file) }?.failedAttempts ?: 0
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
            entryFor(song.id)?.takeIf { it.path == song.path }?.measurement ?: return@forEach
        }
        LoudnessMeter.combine(measurements)?.let { result[albumId] = it.integratedLufs }
    }
    return result
}
