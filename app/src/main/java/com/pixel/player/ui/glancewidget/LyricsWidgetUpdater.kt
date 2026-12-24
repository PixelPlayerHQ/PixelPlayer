package com.pixel.player.ui.glancewidget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.media3.common.Player
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Feeds the lyrics widget from MusicService.
 *
 * Nothing runs while no lyrics widget is placed. Otherwise each song's lyrics load once, from the
 * same sources as in the app, and again after [requestRefresh]. Synced lines are pushed as they
 * change: only while the screen is on, and at most once per [MIN_UPDATE_INTERVAL_MS] so fast lines
 * can't flood the launcher. Between lines it sleeps until the next line is due instead of polling,
 * and while paused it only catches up with the current position.
 */
internal class LyricsWidgetUpdater(
    private val context: Context,
    /** Main-thread scope: the player is read here. */
    private val scope: CoroutineScope,
    private val player: () -> Player,
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
) {
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val widget = LyricsWidget()

    private var loadJob: Job? = null
    private var tickJob: Job? = null
    private var refreshRequestJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null

    private var loadedMediaId: String? = null
    private var lyrics: Lyrics? = null
    private var syncOffsetMs = 0
    private var songTitle = ""
    private var hasWidgets = false
    private var widgetPresenceKnown = false
    private var lastLineIndex = NO_LINE
    /** The current song's lyrics finished loading (they may still be null). */
    private var lyricsLoaded = false
    private var lastWriteElapsed = 0L

    fun attach() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // SCREEN_OFF stops the ticking; SCREEN_ON catches up on the line we missed.
                restartTicking()
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiver = receiver
        widgetPresenceKnown = false
        refreshRequestJob = scope.launch {
            refreshRequests.collectLatest {
                // Nudging the sync offset asks once per tap; only the last one needs a reload.
                delay(REFRESH_DEBOUNCE_MS)
                widgetPresenceKnown = false
                reload()
            }
        }
        reload()
    }

    fun release() {
        loadJob?.cancel()
        tickJob?.cancel()
        refreshRequestJob?.cancel()
        screenReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        screenReceiver = null
    }

    /** The song, play state, metadata or position changed. */
    fun onPlaybackChanged() {
        val item = player().currentMediaItem
        if (item?.mediaId != loadedMediaId) {
            reload()
        } else {
            val updatedTitle = item?.mediaMetadata?.title?.toString().orEmpty()
            val titleChanged = updatedTitle != songTitle
            if (titleChanged) {
                songTitle = updatedTitle
            }
            if (titleChanged && hasWidgets && lyricsLoaded) {
                val snapshot = LyricsLineResolver.snapshot(lyrics, positionMs())
                scope.launch { publish(snapshot) }
            }
            restartTicking()
        }
    }

    private fun reload() {
        loadJob?.cancel()
        tickJob?.cancel()
        val item = player().currentMediaItem
        val mediaId = item?.mediaId
        loadedMediaId = mediaId
        lyrics = null
        syncOffsetMs = 0
        songTitle = item?.mediaMetadata?.title?.toString().orEmpty()
        lastLineIndex = NO_LINE
        lyricsLoaded = false
        // Fast-path: once we know no LyricsWidget is placed, skip spawning a coroutine and
        // hitting AppWidgetManager/Glance IPC on every track skip. LyricsWidgetReceiver.onEnabled
        // emits on refreshRequests, resetting widgetPresenceKnown when a widget is added.
        if (widgetPresenceKnown && !hasWidgets) return
        loadJob = scope.launch {
            if (!widgetPresenceKnown) {
                hasWidgets = withContext(Dispatchers.IO) {
                    val receiverComponent = ComponentName(context, LyricsWidgetReceiver::class.java)
                    val appWidgetIds = runCatching {
                        AppWidgetManager.getInstance(context)?.getAppWidgetIds(receiverComponent)
                    }.getOrNull()
                    if (appWidgetIds != null && appWidgetIds.isEmpty()) {
                        false
                    } else {
                        GlanceAppWidgetManager(context).getGlanceIds(LyricsWidget::class.java).isNotEmpty()
                    }
                }
                widgetPresenceKnown = true
            }
            if (!hasWidgets) return@launch
            if (mediaId != null) {
                lyrics = loadLyrics(mediaId)
                syncOffsetMs = userPreferencesRepository.getLyricsSyncOffset(mediaId)
            }
            lyricsLoaded = true
            if (publish(LyricsLineResolver.snapshot(lyrics, positionMs()))) {
                restartTicking()
            }
        }
    }

    private suspend fun loadLyrics(mediaId: String): Lyrics? = try {
        withContext(Dispatchers.IO) {
            val song = musicRepository.getSong(mediaId).first() ?: return@withContext null
            val sourcePreference = userPreferencesRepository.lyricsSourcePreferenceFlow.first()
            // Nobody can answer the "unreadable embedded lyrics" prompt from a widget.
            val embeddedFallback = userPreferencesRepository.getEmbeddedLyricsFallbackPolicy()
                .takeUnless { it == EmbeddedLyricsFallbackPolicy.ASK }
                ?: EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED
            (musicRepository.resolveLyrics(song, sourcePreference, embeddedFallback) as? LyricsResolution.Found)
                ?.lyrics
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Lyrics for the widget failed to load")
        null
    }

    private fun restartTicking() {
        tickJob?.cancel()
        if (!hasWidgets || !lyricsLoaded || lyrics?.synced.isNullOrEmpty()) return
        if (!powerManager.isInteractive) return
        tickJob = scope.launch {
            while (true) {
                val positionMs = positionMs()
                val snapshot = LyricsLineResolver.snapshot(lyrics, positionMs)
                if (snapshot.lineIndex != lastLineIndex) {
                    val throttleMs = MIN_UPDATE_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastWriteElapsed)
                    if (throttleMs > 0L) {
                        delay(throttleMs)
                        continue
                    }
                    if (!publish(snapshot)) break
                }
                // While paused the line only changes when a seek or the pause itself moved it.
                if (!player().isPlaying) break
                val nextChangeAtMs = snapshot.nextChangeAtMs ?: break
                val speed = player().playbackParameters.speed.coerceAtLeast(MIN_SPEED)
                val untilNextMs = ((nextChangeAtMs - positionMs) / speed).toLong().coerceAtLeast(0L)
                delay(untilNextMs + LINE_BOUNDARY_SLACK_MS)
            }
        }
    }

    private fun positionMs(): Long = player().currentPosition + syncOffsetMs

    /** Returns false if no lyrics widgets remain placed, stopping further ticks and disk writes. */
    private suspend fun publish(snapshot: LyricsLineSnapshot): Boolean {
        lastWriteElapsed = SystemClock.elapsedRealtime()
        val lines = LyricsWidgetLines(
            songTitle = songTitle,
            current = snapshot.current,
            next = snapshot.next,
            hasLyrics = snapshot.hasLyrics,
        )
        val published = withContext(Dispatchers.IO) {
            try {
                val ids = GlanceAppWidgetManager(context).getGlanceIds(LyricsWidget::class.java)
                if (ids.isEmpty()) return@withContext false
                LyricsWidgetLineStore.of(context).updateData { lines }
                ids.forEach { id -> widget.update(context, id) }
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Lyrics widget update failed")
                true
            }
        }
        // Only now: a write cancelled by the next seek must not count as shown.
        lastLineIndex = snapshot.lineIndex
        if (!published) {
            hasWidgets = false
            tickJob?.cancel()
        }
        return published
    }

    companion object {
        private const val TAG = "LyricsWidgetUpdater"
        private const val NO_LINE = Int.MIN_VALUE
        private const val MIN_UPDATE_INTERVAL_MS = 1_000L
        private const val LINE_BOUNDARY_SLACK_MS = 30L
        private const val REFRESH_DEBOUNCE_MS = 300L
        private const val MIN_SPEED = 0.1f

        private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        /**
         * Loads the current song's lyrics again: a lyrics widget was just placed, or the song's
         * lyrics, its sync offset or the source priority changed.
         */
        fun requestRefresh() {
            refreshRequests.tryEmit(Unit)
        }
    }
}
