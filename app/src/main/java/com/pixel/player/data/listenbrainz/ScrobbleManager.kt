package com.pixel.player.data.listenbrainz

import android.os.SystemClock
import com.pixel.player.data.database.ListenBrainzDao
import com.pixel.player.data.database.ListenBrainzPendingListenEntity
import com.pixel.player.data.database.ListenBrainzSource
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.preferences.ListenBrainzPreferencesRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges finalized listening sessions to the ListenBrainz submission queue.
 *
 * Fed by [com.pixel.player.presentation.viewmodel.ListeningStatsTracker]: the listen
 * threshold is evaluated synchronously (cheap math, safe inside the tracker's synchronized
 * finalize), everything else — song resolution, toggle check, queue insert — runs on [scope].
 *
 * The ListenBrainz threshold is deliberately independent of the tracker's own stats floor, and
 * of the Subsonic server scrobble ([com.pixel.player.data.navidrome.playback.NavidromePlaybackReporter]).
 */
@Singleton
class ScrobbleManager @Inject constructor(
    private val musicDao: MusicDao,
    private val listenBrainzDao: ListenBrainzDao,
    private val listenBrainzRepository: dagger.Lazy<ListenBrainzRepository>,
    private val listenBrainzPreferences: ListenBrainzPreferencesRepository,
    private val youTubeLibrary: dagger.Lazy<YouTubeLibrary>,
    @AppScope private val scope: CoroutineScope
) {
    private var lastPlayingNowSongId: String? = null
    private var lastPlayingNowRealtimeMs: Long = 0L

    init {
        // Flush listens left queued by a previous process (e.g. killed while offline).
        // Keep repository construction strictly on AppScope (Dispatchers.IO) so cold start
        // never triggers MasterKey / EncryptedSharedPreferences on the main thread.
        scope.launch {
            runCatching {
                if (listenBrainzDao.count() > 0 && listenBrainzRepository.get().isAuthorized()) {
                    listenBrainzRepository.get().scheduleFlush()
                }
            }.onFailure { Timber.e(it, "Failed to schedule startup scrobble flush") }
        }
    }

    fun onSessionFinalized(
        songId: String,
        startedAtEpochMs: Long,
        listenedMs: Long,
        trackDurationMs: Long
    ) {
        if (!meetsListenThreshold(listenedMs, trackDurationMs)) return
        scope.launch {
            runCatching {
                if (!listenBrainzRepository.get().hasToken()) return@launch
                enqueueListen(songId, startedAtEpochMs)
            }.onFailure { Timber.e(it, "Failed to enqueue ListenBrainz listen for song=%s", songId) }
        }
    }

    fun onPlayingNow(songId: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (songId == lastPlayingNowSongId && now - lastPlayingNowRealtimeMs < PLAYING_NOW_DEBOUNCE_MS) {
                return
            }
            lastPlayingNowSongId = songId
            lastPlayingNowRealtimeMs = now
        }
        scope.launch {
            runCatching {
                val repo = listenBrainzRepository.get()
                if (!repo.isAuthorized()) return@launch
                val song = resolveAdmittedSong(songId) ?: return@launch
                repo.submitPlayingNow(
                    trackName = song.title,
                    artistName = song.artistName,
                    releaseName = song.albumName.takeIf { it.isNotBlank() },
                    durationMs = song.duration.takeIf { it > 0 },
                    recordingMbid = song.mbRecordingId
                )
            }.onFailure { Timber.d(it, "ListenBrainz playing-now failed for song=%s", songId) }
        }
    }

    private suspend fun enqueueListen(songId: String, startedAtEpochMs: Long) {
        val song = resolveAdmittedSong(songId) ?: return
        val repo = listenBrainzRepository.get()
        val inserted = repo.enqueueListen(
            ListenBrainzPendingListenEntity(
                listenedAtMs = startedAtEpochMs,
                trackName = song.title,
                artistName = song.artistName,
                releaseName = song.albumName.takeIf { it.isNotBlank() },
                durationMs = song.duration.takeIf { it > 0 },
                recordingMbid = song.mbRecordingId,
                source = ListenBrainzSource.fromSourceType(song.sourceType),
                createdAtMs = System.currentTimeMillis()
            )
        )
        // While the token is known-invalid, listens keep queueing but flushing waits for reconnect.
        if (inserted && repo.isAuthorized()) {
            repo.scheduleFlush()
        }
    }

    /**
     * Resolves the song, or null when it no longer exists, lacks the metadata ListenBrainz
     * requires, or its playback source's scrobble toggle is off.
     */
    private suspend fun resolveAdmittedSong(songId: String): SongEntity? {
        val id = songId.toLongOrNull() ?: return null
        val song = musicDao.getSongByIdOnce(id) ?: streamedSong(id) ?: return null
        if (song.title.isBlank() || song.artistName.isBlank()) return null
        val source = ListenBrainzSource.fromSourceType(song.sourceType)
        if (!listenBrainzPreferences.isSourceEnabled(source)) return null
        return song
    }

    /** A song of YouTube Music that is played without being in the library. */
    private suspend fun streamedSong(id: Long): SongEntity? {
        if (!YouTubeIds.isSongId(id)) return null
        return youTubeLibrary.get().rememberedSongs(listOf(id)).firstOrNull()
            ?.toEntity(filePathFromMediaStore = "", parentDirFromMediaStore = "")
    }

    companion object {
        private const val PLAYING_NOW_DEBOUNCE_MS = 30_000L
        private val FOUR_MINUTES_MS = TimeUnit.MINUTES.toMillis(4)

        /**
         * ListenBrainz listen rule: 4 minutes or half the track, whichever is lower;
         * plain 4-minute rule when the duration is unknown.
         */
        fun meetsListenThreshold(listenedMs: Long, trackDurationMs: Long): Boolean {
            val required = if (trackDurationMs > 0) {
                minOf(FOUR_MINUTES_MS, trackDurationMs / 2)
            } else {
                FOUR_MINUTES_MS
            }
            return listenedMs >= required
        }
    }
}
