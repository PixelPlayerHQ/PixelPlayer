package com.lostf1sh.pixelplayeross.data.loudness

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lostf1sh.pixelplayeross.data.media.ReplayGainManager
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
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
 * every few songs, so a run stopped by the system picks up where it left off next time.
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
            store.retainSongs(songs.mapTo(HashSet()) { it.id })

            val pending = songs.filter { song ->
                val file = File(song.path)
                if (!file.isFile) return@filter false
                val measured = store.entryForSong(song.id)
                if (measured != null && measured.path == song.path && measured.matches(file)) return@filter false
                store.skippedSong(song.id)?.matches(file) != true
            }
            Timber.tag(TAG).d("Loudness scan: %d of %d local songs to check", pending.size, songs.size)

            var done = 0
            setProgress(progressData(done, pending.size))
            try {
                for (song in pending) {
                    ensureActive()
                    measure(song)
                    done++
                    if (done % SAVE_EVERY == 0) {
                        store.save()
                        setProgress(progressData(done, pending.size))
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
        val measurement = analyzer.analyze(song.path)
        if (measurement == null) {
            store.markSkipped(skip)
            return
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
        private const val SAVE_EVERY = 10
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
