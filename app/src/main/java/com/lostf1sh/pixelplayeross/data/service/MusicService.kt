package com.lostf1sh.pixelplayeross.data.service

import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.lostf1sh.pixelplayeross.PixelPlayerApplication
import com.lostf1sh.pixelplayeross.MainActivity
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.automation.AutomationCommand
import com.lostf1sh.pixelplayeross.data.automation.AutomationCommandRunner
import com.lostf1sh.pixelplayeross.data.automation.AutomationPlaybackHost
import com.lostf1sh.pixelplayeross.data.diagnostics.AdvancedPerformanceDiagnostics
import com.lostf1sh.pixelplayeross.data.model.PlayerInfo
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromePlaybackReporter
import com.lostf1sh.pixelplayeross.data.model.PlaybackQueueItemSnapshot
import com.lostf1sh.pixelplayeross.data.model.PlaybackQueueSnapshot
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.DEFAULT_PLAY_PAUSE_FADE_DURATION_MS
import com.lostf1sh.pixelplayeross.data.preferences.AutoPlaySource
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.PreviousButtonBehavior
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.radio.RadioLibraryStore
import com.lostf1sh.pixelplayeross.data.radio.RadioNowPlaying
import com.lostf1sh.pixelplayeross.data.radio.RadioStation
import com.lostf1sh.pixelplayeross.data.radio.RadioStationMedia
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.service.auto.AutoCategory
import com.lostf1sh.pixelplayeross.data.service.auto.AutoLibraryAccess
import com.lostf1sh.pixelplayeross.data.service.auto.AutoMediaBrowseTree
import com.lostf1sh.pixelplayeross.data.service.auto.AutoMediaIds
import com.lostf1sh.pixelplayeross.data.service.auto.AutoNode
import com.lostf1sh.pixelplayeross.data.service.auto.AutoPage
import com.lostf1sh.pixelplayeross.data.service.auto.AutoSearchCache
import com.lostf1sh.pixelplayeross.data.service.auto.AutoVoiceRequest
import com.lostf1sh.pixelplayeross.data.service.player.AudioDecoderPolicy
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import com.lostf1sh.pixelplayeross.data.service.player.FadingPlayer
import com.lostf1sh.pixelplayeross.data.service.player.MappingPlayer
import com.lostf1sh.pixelplayeross.data.service.player.CircularQueuePlayer
import com.lostf1sh.pixelplayeross.data.service.player.PreviousButtonPlayer
import com.lostf1sh.pixelplayeross.data.service.player.TransitionController
import com.lostf1sh.pixelplayeross.data.service.player.selectCanonicalCloudPlaybackUri
import com.lostf1sh.pixelplayeross.ui.glancewidget.LyricsWidgetUpdater
import com.lostf1sh.pixelplayeross.ui.glancewidget.PlayerActions
import com.lostf1sh.pixelplayeross.ui.glancewidget.PlayerInfoWidgets
import com.lostf1sh.pixelplayeross.utils.AlbumArtUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerManager
import com.lostf1sh.pixelplayeross.data.equalizer.PlaylistEqController
import com.lostf1sh.pixelplayeross.data.equalizer.ExternalAudioEffectSession
import com.lostf1sh.pixelplayeross.data.model.WidgetThemeColors
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtColorAccuracy
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtPaletteStyle
import com.lostf1sh.pixelplayeross.presentation.viewmodel.ColorSchemeProcessor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreference
import com.lostf1sh.pixelplayeross.presentation.viewmodel.ColorSchemePair
import com.lostf1sh.pixelplayeross.utils.ArtworkTransportSanitizer
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import com.lostf1sh.pixelplayeross.utils.PlaybackSpeedUtils
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.NavidromePlayQueueSync
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.navidromeSongId
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.navidromeSongRef
import com.lostf1sh.pixelplayeross.di.AppScope
import com.lostf1sh.pixelplayeross.presentation.viewmodel.ListeningStatsTracker
import kotlin.math.abs
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision

import javax.inject.Inject
import androidx.core.net.toUri

/**
 * Task removal must never tear down active playback when the user has opted into
 * background playback; in every other case the service should shut down cleanly
 * instead of lingering half-alive until the system reclaims it.
 */
internal fun shouldContinuePlaybackAfterTaskRemoved(
    hasForegroundPlaybackIntent: Boolean,
    keepPlayingInBackground: Boolean
): Boolean {
    return hasForegroundPlaybackIntent && keepPlayingInBackground
}

/**
 * A start only needs the temporary foreground placeholder when Android demands one:
 * an explicit startForegroundService() fallback (forced extra or a marked pending
 * start), or a media-button start that onCreate has not already promoted while
 * playback is not foreground yet. Plain startService() widget actions never do, so
 * they neither flash the placeholder nor stop the service afterwards.
 */
internal fun requiresTemporaryForegroundForStart(
    forcedForegroundStart: Boolean,
    pendingTemporaryForegroundStart: Boolean,
    isMediaButtonIntent: Boolean,
    startedTemporaryForegroundInOnCreate: Boolean,
    serviceAlreadyForeground: Boolean
): Boolean {
    return forcedForegroundStart ||
        pendingTemporaryForegroundStart ||
        (isMediaButtonIntent &&
            !startedTemporaryForegroundInOnCreate &&
            !serviceAlreadyForeground)
}

/**
 * Only treat the service as already foreground when the platform actually has it promoted
 * (Media3 notification or our temporary placeholder) AND playback is active. Checking playback
 * intent alone misclassifies bound-only playback (e.g. after [AutoPlayStarter]'s session fallback)
 * and skips `startForeground()` on a subsequent `startForegroundService()` call, causing
 * `ForegroundServiceDidNotStartInTimeException`.
 */
internal fun isServiceAlreadyForeground(
    isForegroundServiceActive: Boolean,
    hasForegroundPlaybackIntent: Boolean
): Boolean = isForegroundServiceActive && hasForegroundPlaybackIntent

suspend fun loadArtworkBytesViaCoil(context: Context, uri: Uri): ByteArray? {
    val appContext = context.applicationContext
    val request = ImageRequest.Builder(appContext)
        .data(uri)
        .size(
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
            ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx,
        )
        .precision(Precision.INEXACT)
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .networkCachePolicy(CachePolicy.ENABLED)
        .build()

    return runCatching {
        val drawable = appContext.imageLoader.execute(request).drawable ?: return@runCatching null
        val fallbackSizePx = ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx
        val bitmap = drawable.toBitmap(
            width = drawable.intrinsicWidth.takeIf { it > 0 } ?: fallbackSizePx,
            height = drawable.intrinsicHeight.takeIf { it > 0 } ?: fallbackSizePx,
            config = Bitmap.Config.ARGB_8888,
        )
        val encodedBytes = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            output.toByteArray()
        }
        ArtworkTransportSanitizer.sanitizeEncodedBytes(
            data = encodedBytes,
            config = ArtworkTransportSanitizer.WIDGET_CONFIG,
        )
    }.getOrElse { error ->
        Timber.tag("MusicService_PixelPlayer").w(error, "Artwork read failed via Coil for uri=%s", uri)
        null
    }
}


@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicService : MediaLibraryService() {

    @Inject
    lateinit var engine: DualPlayerEngine
    @Inject
    lateinit var controller: TransitionController
    @Inject
    lateinit var musicRepository: MusicRepository
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var playlistPreferencesRepository: PlaylistPreferencesRepository
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var equalizerManager: EqualizerManager
    @Inject
    lateinit var playlistEqController: PlaylistEqController
    @Inject
    lateinit var externalAudioEffectSession: ExternalAudioEffectSession
    @Inject
    lateinit var colorSchemeProcessor: ColorSchemeProcessor
    @Inject
    lateinit var replayGainManager: com.lostf1sh.pixelplayeross.data.media.ReplayGainManager
    @Inject
    lateinit var navidromePlayQueueSync: NavidromePlayQueueSync
    @Inject
    lateinit var navidromePlaybackReporter: NavidromePlaybackReporter
    @Inject
    lateinit var listeningStatsTracker: ListeningStatsTracker
    @Inject
    lateinit var sleepTimerSession: SleepTimerSession
    @Inject
    lateinit var autoMediaBrowseTreeProvider: dagger.Lazy<AutoMediaBrowseTree>
    @Inject
    lateinit var automationCommandRunnerProvider: dagger.Lazy<AutomationCommandRunner>
    @Inject
    lateinit var keepPlayingController: com.lostf1sh.pixelplayeross.data.keepplaying.KeepPlayingController
    @Inject
    lateinit var radioLibraryStoreProvider: dagger.Lazy<RadioLibraryStore>

    private val autoMediaBrowseTree: AutoMediaBrowseTree
        get() = autoMediaBrowseTreeProvider.get()
    private val automationCommandRunner: AutomationCommandRunner
        get() = automationCommandRunnerProvider.get()
    private val radioLibraryStore: RadioLibraryStore
        get() = radioLibraryStoreProvider.get()
    @Inject
    lateinit var abLoopController: com.lostf1sh.pixelplayeross.data.abloop.AbLoopController
    @Inject
    lateinit var rhythmHapticsController: com.lostf1sh.pixelplayeross.data.haptics.RhythmHapticsController
    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope

    private var userPlaybackSpeed = 1f

    /**
     * The speed "this song only" gave one song, as (media id, speed). It holds only while that
     * song plays: any other song starting drops it, so the default speed comes back even when
     * no screen is open to ask for it.
     */
    private var songPlaybackSpeedOverride: Pair<String, Float>? = null

    // ReplayGain volume-normalization state + logic, extracted to a standalone
    // component. Lazily built so the Hilt-injected engine/replayGainManager and the
    // service scope are ready before first use (first playback event).
    private val replayGainProcessor by lazy {
        ReplayGainProcessor(
            engine = engine,
            replayGainManager = replayGainManager,
            scope = serviceScope,
            currentSessionMediaItem = { mediaSession?.player?.currentMediaItem },
        )
    }

    private var favoriteSongIds = emptySet<String>()
    private var mediaSession: MediaLibrarySession? = null
    private val autoSearchCache = AutoSearchCache<MediaItem>()
    private val grantedArtworkUrisByPackage = HashMap<String, LinkedHashSet<Uri>>()
    private var playbackRestoreJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var autoPlayJob: Job? = null
    /** An auto play start holds the temporary foreground until playback starts or it gives up. */
    private var autoPlayHoldsForeground = false
    private var autoPlayStartId: Int? = null
    private var pendingPlaybackJob: Job? = null
    /** A cold widget action or media button holds the temporary foreground until it plays or gives up. */
    private var pendingPlaybackHoldsForeground = false
    private var pendingPlaybackStartId: Int? = null
    private var keepPlayingInBackground = true
    private var isManualShuffleEnabled = false
    private var persistentShuffleEnabled = false
    private var previousButtonBehavior = PreviousButtonBehavior.DEFAULT
    private var playPauseFadeDurationMs = DEFAULT_PLAY_PAUSE_FADE_DURATION_MS
    @Volatile
    private var circularQueuePlayback = false
    private var previousMainThreadExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private val sleepTimerController by lazy {
        SleepTimerController(
            engine = engine,
            session = sleepTimerSession,
            scope = serviceScope,
            alarmScheduler = AlarmManagerSleepTimerScheduler(this),
            sessionPlayer = { mediaSession?.player ?: engine.masterPlayer },
            onDurationChosen = { minutes ->
                serviceScope.launch { userPreferencesRepository.setLastSleepTimerMinutes(minutes) }
            },
        )
    }
    private val sleepTimerNotifier by lazy {
        SleepTimerNotifier(context = this, session = sleepTimerSession, scope = serviceScope)
    }
    private val lyricsWidgetUpdater by lazy {
        LyricsWidgetUpdater(
            context = this,
            scope = serviceScope,
            player = { mediaSession?.player ?: engine.masterPlayer },
            musicRepository = musicRepository,
            userPreferencesRepository = userPreferencesRepository,
        )
    }
    private var playbackSnapshotPersistJob: Job? = null
    private var playbackSnapshotUnloadWriteJob: Job? = null
    private val playbackSnapshotItemCache =
        PlaybackSnapshotItemCache<PlaybackQueueItemSnapshot>()
    private var isRestoringPlaybackSnapshot = false
    private var isPlaybackUnloadInProgress = false
    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var headsetReconnectCallback: AudioDeviceCallback? = null
    private var shouldResumeAfterHeadsetReconnect = false
    private var lastNoisyPauseRealtimeMs = 0L
    private var resumeOnHeadsetReconnectEnabled = false
    private var temporaryForegroundStartedInOnCreate = false
    private var temporaryForegroundNotificationVisible = false

    companion object {
        private const val TAG = "MusicService_PixelPlayer"
        const val NOTIFICATION_ID = 101
        const val ACTION_SLEEP_TIMER_EXPIRED = "com.pixel.player.ACTION_SLEEP_TIMER_EXPIRED"
        const val EXTRA_FORCE_FOREGROUND_ON_START =
            "com.pixel.player.extra.FORCE_FOREGROUND_ON_START"
        private const val PLAYBACK_SNAPSHOT_DEBOUNCE_MS = 1500L
        private const val FORCED_WIDGET_STATE_DEBOUNCE_MS = 250L
        private const val MEDIA_SESSION_BUTTON_DEBOUNCE_MS = 250L
        private const val DEFERRED_SERVICE_STARTUP_WORK_DELAY_MS = 1_000L
        private const val PAUSED_RESTORE_PREPARE_QUEUE_LIMIT = 50
        private val pendingTemporaryForegroundStarts = AtomicInteger(0)

        /** Session of the live service instance; a new instance must not collide with a stale one. */
        private val activeMediaSession = AtomicReference<MediaLibrarySession?>(null)

        private fun releaseLingeringMediaSession() {
            val lingering = activeMediaSession.getAndSet(null) ?: return
            Timber.tag(TAG).w("Releasing lingering MediaLibrarySession before creating a new session")
            runCatching { lingering.release() }
                .onFailure { Timber.tag(TAG).w(it, "Failed to release lingering MediaLibrarySession") }
        }

        private const val DEFAULT_STREAM_BUFFER_SIZE = 8 * 1024
        private const val WIDGET_ART_FAILURE_RETRY_MS = 30_000L
        private const val WIDGET_QUEUE_PREVIEW_LIMIT = 4
        private const val HEADSET_RECONNECT_RESUME_WINDOW_MS = 15_000L
        /** How long Bluetooth auto play waits for Android to route audio to the device. */
        private const val AUTO_PLAY_ROUTE_TIMEOUT_MS = 10_000L
        private const val AUTO_PLAY_ROUTE_POLL_MS = 500L
        /** Lets resume-on-reconnect or the device's own play command land first. */
        private const val AUTO_PLAY_SETTLE_MS = 1_000L
        private const val AUTO_PLAY_SHUFFLE_LIMIT = 500
        /** How long a media button start waits for playback once the saved queue is back. */
        private const val MEDIA_BUTTON_PLAYBACK_TIMEOUT_MS = 3_000L
        private const val MEDIA_BUTTON_PLAYBACK_POLL_MS = 100L
        private const val MAX_GRANTED_ARTWORK_URIS_PER_PACKAGE = 256

        fun markPendingTemporaryForegroundStart() {
            pendingTemporaryForegroundStarts.incrementAndGet()
        }

        fun unmarkPendingTemporaryForegroundStart() {
            while (true) {
                val currentCount = pendingTemporaryForegroundStarts.get()
                if (currentCount <= 0) return
                if (pendingTemporaryForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return
                }
            }
        }

        private fun consumePendingTemporaryForegroundStart(): Boolean {
            while (true) {
                val currentCount = pendingTemporaryForegroundStarts.get()
                if (currentCount <= 0) return false
                if (pendingTemporaryForegroundStarts.compareAndSet(currentCount, currentCount - 1)) {
                    return true
                }
            }
        }
    }

    private val playerSwapListener: (Player) -> Unit = { newPlayer ->
        publishMediaSessionPlayer(newPlayer, "Swapped MediaSession player to new instance.")
        replayGainProcessor.prepareForTransition(newPlayer)
        clearStaleSongPlaybackSpeedOverride(newPlayer.currentMediaItem?.mediaId)
        applyPlaybackSpeed(newPlayer)
    }

    private val transitionDisplayPlayerListener: (Player) -> Unit = { displayPlayer ->
        publishMediaSessionPlayer(
            displayPlayer,
            "Published incoming crossfade player to MediaSession."
        )
        replayGainProcessor.prepareForTransition(displayPlayer)
        clearStaleSongPlaybackSpeedOverride(displayPlayer.currentMediaItem?.mediaId)
        applyPlaybackSpeed(displayPlayer)
    }

    private val transitionFinishedListener: () -> Unit = {
        replayGainProcessor.onTransitionFinished()
        keepPlayingController.onPlaybackChanged()
    }

    private fun Player.unwrapCircularQueuePlayer(): Player {
        return (this as? CircularQueuePlayer)?.innerPlayer ?: this
    }

    private fun Player.unwrapPreviousButtonPlayer(): Player {
        return (this as? PreviousButtonPlayer)?.innerPlayer ?: this
    }

    private fun Player.unwrapMappingPlayer(): Player {
        return (this as? MappingPlayer)?.innerPlayer ?: this
    }

    private fun Player.unwrapFadingPlayer(): Player {
        return (this as? FadingPlayer)?.innerPlayer ?: this
    }

    /** Wraps an engine player for the session; [unwrapSessionPlayer] is its inverse. */
    private fun wrapSessionPlayer(player: Player): Player {
        val fadingPlayer = FadingPlayer(
            innerPlayer = player,
            scope = appScope,
            fadeDurationMsProvider = { playPauseFadeDurationMs },
            // The session presents only one of the engine's players during a crossfade;
            // a pause/stop must cancel the transition so the other one stops too.
            onPauseOrStopRequested = { engine.cancelTransitionOnPauseOrStop() }
        )
        val mappingPlayer = MappingPlayer(
            innerPlayer = fadingPlayer,
            context = this
        )
        val previousButtonPlayer = PreviousButtonPlayer(
            innerPlayer = mappingPlayer,
            behaviorProvider = { previousButtonBehavior }
        )
        return CircularQueuePlayer(
            innerPlayer = previousButtonPlayer,
            enabledProvider = { circularQueuePlayback }
        )
    }

    private fun Player.unwrapSessionPlayer(): Player =
        unwrapCircularQueuePlayer().unwrapPreviousButtonPlayer().unwrapMappingPlayer().unwrapFadingPlayer()

    private fun publishMediaSessionPlayer(player: Player, logMessage: String) {
        val session = mediaSession ?: return
        val oldPlayer = session.player
        val unwrappedOld = oldPlayer.unwrapSessionPlayer()
        if (unwrappedOld !== player) {
            oldPlayer.removeListener(playerListener)
            unwrappedOld.removeListener(playerListener)
            val wrappedPlayer = wrapSessionPlayer(player)
            session.player = wrappedPlayer
            wrappedPlayer.addListener(playerListener)
        }

        Timber.tag("MusicService").d(logMessage)
        syncLocalListeningStatsFromPlayer(player)
        requestWidgetFullUpdate(force = true)
        refreshMediaSessionUi(session)
    }

    private fun syncLocalListeningStatsFromPlayer(
        player: Player = engine.masterPlayer,
        forceNewSession: Boolean = false
    ) {
        val mediaItem = player.currentMediaItem
        val songId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }
        if (songId == null) {
            if (
                player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                listeningStatsTracker.onPlaybackStopped()
            }
            return
        }

        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = player.duration
        val fallbackDurationMs = mediaItem.mediaMetadata.extras
            ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
            ?: 0L

        if (forceNewSession) {
            listeningStatsTracker.onTrackChanged(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying
            )
        } else {
            listeningStatsTracker.ensureSession(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                fallbackDurationMs = fallbackDurationMs,
                isPlaying = player.isPlaying
            )
        }
    }

    override fun onCreate() {
        val existingHandler = Thread.currentThread().uncaughtExceptionHandler
        previousMainThreadExceptionHandler = existingHandler
        Thread.currentThread().setUncaughtExceptionHandler { thread, throwable ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                throwable is ForegroundServiceStartNotAllowedException
            ) {
                Timber.tag(TAG).w(throwable, "Suppressed ForegroundServiceStartNotAllowedException from Media3 internal path")
            } else {
                existingHandler?.uncaughtException(thread, throwable)
            }
        }

        // Marked foreground-service starts (media buttons, and the widget's
        // startForegroundService() fallback) are promoted here, before super.onCreate(),
        // so Hilt injection and MediaSession setup cannot use up Android's FGS deadline.
        // Plain binds and plain startService() starts are never marked, so opening the
        // app does not flash the temporary placeholder notification.
        temporaryForegroundStartedInOnCreate = consumePendingTemporaryForegroundStart()
        if (temporaryForegroundStartedInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        super.onCreate()
        listeningStatsTracker.initialize(appScope)
        
        engine.initialize()
        replayGainProcessor.captureUserVolume(engine.masterPlayer.volume)
        syncLocalListeningStatsFromPlayer(engine.masterPlayer)

        engine.setOnPlayerAboutToBeReleasedListener { oldPlayer ->
            oldPlayer.removeListener(playerListener)
        }
        engine.addPlayerSwapListener(playerSwapListener)
        engine.addTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.addTransitionFinishedListener(transitionFinishedListener)

        controller.initialize()
        sleepTimerController.attach()
        sleepTimerNotifier.attach()
        sleepTimerSession.attachCommandHandlers(
            onCommand = { command, minutes ->
                serviceScope.launch { sleepTimerController.handleCommand(command, minutes) }
            },
            onDismissed = {
                serviceScope.launch { sleepTimerNotifier.onDismissed() }
            },
        )
        lyricsWidgetUpdater.attach()
        keepPlayingController.attach(engine, serviceScope)
        abLoopController.attach()
        rhythmHapticsController.attach(serviceScope)
        registerHeadsetReconnectMonitor()

        serviceScope.launch { equalizerManager.restoreFromPreferences() }
        playlistEqController.initialize()

        serviceScope.launch {
            engine.activeAudioSessionId.collect { sessionId ->
                externalAudioEffectSession.open(sessionId)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.keepPlayingInBackgroundFlow.collect { enabled ->
                keepPlayingInBackground = enabled
            }
        }

        serviceScope.launch {
            userPreferencesRepository.audioOutputModeFlow.collect { mode ->
                engine.setAudioOutputMode(mode)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.circularQueuePlaybackFlow.collect { enabled ->
                circularQueuePlayback = enabled
                engine.circularQueuePlayback = enabled
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.resumeOnHeadsetReconnectFlow.collect { enabled ->
                resumeOnHeadsetReconnectEnabled = enabled
                if (!enabled) {
                    clearHeadsetReconnectResume()
                }
            }
        }

        serviceScope.launch {
            userPreferencesRepository.persistentShuffleEnabledFlow.collect { enabled ->
                persistentShuffleEnabled = enabled
            }
        }

        serviceScope.launch {
            userPreferencesRepository.previousButtonBehaviorFlow.collect { behavior ->
                previousButtonBehavior = behavior
            }
        }

        serviceScope.launch {
            userPreferencesRepository.playPauseFadeDurationMsFlow.collect { durationMs ->
                playPauseFadeDurationMs = durationMs
            }
        }

        serviceScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                replayGainProcessor.setEnabled(enabled)
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                replayGainProcessor.setUseAlbumGain(useAlbum)
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.loudnessAnalysisEnabledFlow.collect { enabled ->
                replayGainManager.useMeasuredLoudness = enabled
                replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.skipSilenceEnabledFlow.collect { enabled ->
                engine.setSkipSilenceEnabled(enabled)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.playbackSpeedFlow.collect { speed ->
                userPlaybackSpeed = speed
                applyPlaybackSpeed(mediaSession?.player ?: engine.masterPlayer)
            }
        }

        serviceScope.launch {
            val persistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
            if (persistent) {
                isManualShuffleEnabled = userPreferencesRepository.isShuffleOnFlow.first()
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
        }

        val callback = object : MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val controllerPackage = controller.packageName
                val hintKeys = controller.connectionHints.keySet().joinToString(",")
                Timber.tag(TAG).d(
                    "onConnect from package=%s uid=%s trusted=%s version=%s hints=[%s]",
                    controllerPackage,
                    controller.uid,
                    controller.isTrusted,
                    controller.controllerVersion,
                    hintKeys
                )
                val defaultResult = super.onConnect(session, controller)
                val sessionCommandsBuilder = SessionCommands.Builder()
                    .addSessionCommands(defaultResult.availableSessionCommands.commands)
                if (!canBrowseLibrary(controller)) {
                    listOf(
                        SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT,
                        SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE,
                        SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE,
                        SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN,
                        SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM,
                        SessionCommand.COMMAND_CODE_LIBRARY_SEARCH,
                        SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT,
                    ).forEach { sessionCommandsBuilder.remove(it) }
                }
                if (isPrivilegedController(controller)) {
                    val customCommands = listOf(
                        MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER,
                        MusicNotificationProvider.CUSTOM_COMMAND_LIKE,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE,
                        MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE,
                        MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
                        MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE,
                        MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
                        MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY,
                        MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK,
                        MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER,
                        MusicNotificationProvider.CUSTOM_COMMAND_SLEEP_TIMER_CONTROL,
                        MusicNotificationProvider.CUSTOM_COMMAND_SET_SONG_PLAYBACK_SPEED,
                    ).plus(AutoPlayTrigger.entries.map { it.action })
                        .map { SessionCommand(it, Bundle.EMPTY) }
                    customCommands.forEach { sessionCommandsBuilder.add(it) }
                }
                val currentItem = session.player.currentMediaItem
                if (currentItem != null && controller.packageName != packageName) {
                    val targetPkg = controller.packageName
                    serviceScope.launch(Dispatchers.IO) {
                        grantArtworkUriPermissions(targetPkg, listOf(currentItem))
                    }
                }

                // Only expose the full timeline to our own in-app MediaController. External/legacy
                // controllers (including Bluetooth AVRCP via MediaSessionLegacyStub) otherwise
                // trigger unbounded MediaSessionCompat.setQueue ParceledListSlice IPC storms on
                // every crossfade swap and large-queue attachment.
                val availablePlayerCommands = if (controller.packageName == packageName) {
                    defaultResult.availablePlayerCommands
                } else {
                    defaultResult.availablePlayerCommands.buildUpon()
                        .remove(Player.COMMAND_GET_TIMELINE)
                        .build()
                }

                return MediaSession.ConnectionResult.accept(
                    sessionCommandsBuilder.build(),
                    availablePlayerCommands
                )
            }

            override fun onPostConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ) {
                super.onPostConnect(session, controller)
                if (controller.packageName == packageName) {
                    sendSongPlaybackSpeedSync(session, controller)
                }
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                Timber.tag("MusicService")
                    .d("onCustomCommand received: ${customCommand.customAction}")
                if (!isPrivilegedController(controller)) {
                    Timber.tag(TAG).w(
                        "Rejected custom command %s from untrusted package=%s",
                        customCommand.customAction,
                        controller.packageName
                    )
                    return Futures.immediateFuture(
                        SessionResult(SessionError.ERROR_PERMISSION_DENIED)
                    )
                }
                AutoPlayTrigger.fromAction(customCommand.customAction)?.let { trigger ->
                    // AutoPlayStarter's fallback when a foreground start was refused.
                    val job = launchAutoPlay(trigger, startId = null, holdsForeground = false, args = args)
                    return serviceScope.future {
                        job.join()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }
                when (customCommand.customAction) {
                    MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER -> {
                        closeNotificationPlayer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_COUNTED_PLAY -> {
                        val count = args.getInt("count", 1)
                        sleepTimerController.startCountedPlay(count)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_COUNTED_PLAY -> {
                        sleepTimerController.stopCountedPlay()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION -> {
                        val minutes = args.getInt(
                            MusicNotificationProvider.EXTRA_SLEEP_TIMER_MINUTES,
                            0
                        )
                        sleepTimerController.setDurationTimer(minutes)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_END_OF_TRACK_ENABLED,
                            true
                        )
                        sleepTimerController.setEndOfTrackTimer(enabled)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CANCEL_SLEEP_TIMER -> {
                        sleepTimerController.cancelTimer()
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SLEEP_TIMER_CONTROL -> {
                        args.getString(MusicNotificationProvider.EXTRA_SLEEP_TIMER_COMMAND)?.let { command ->
                            sleepTimerController.handleCommand(
                                command,
                                args.getInt(SleepTimerCommands.EXTRA_MINUTES, 0)
                            )
                        }
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SONG_PLAYBACK_SPEED -> {
                        val songId = args.getString(MusicNotificationProvider.EXTRA_SONG_ID)
                        if (songId != null) {
                            if (args.containsKey(MusicNotificationProvider.EXTRA_DEFAULT_PLAYBACK_SPEED)) {
                                userPlaybackSpeed = PlaybackSpeedUtils.normalize(
                                    args.getFloat(MusicNotificationProvider.EXTRA_DEFAULT_PLAYBACK_SPEED)
                                )
                            }
                            val nextOverride =
                                if (args.containsKey(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED)) {
                                    songId to PlaybackSpeedUtils.normalize(
                                        args.getFloat(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED)
                                    )
                                } else {
                                    songPlaybackSpeedOverride?.takeIf { it.first != songId }
                                }
                            if (songPlaybackSpeedOverride != nextOverride) {
                                songPlaybackSpeedOverride = nextOverride
                                broadcastSongPlaybackSpeedSync(session)
                            }
                            applyPlaybackSpeed(session.player)
                        }
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_TOGGLE_SHUFFLE -> {
                        val enabled = !isManualShuffleEnabled
                        updateManualShuffleState(session, enabled = enabled, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_ON. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = true, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF -> {
                        Timber.tag("MusicService")
                            .d("Executing SHUFFLE_OFF. Current shuffleMode: ${session.player.shuffleModeEnabled}")
                        updateManualShuffleState(session, enabled = false, broadcast = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                            false
                        )
                        updateManualShuffleState(session, enabled = enabled, broadcast = false)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE -> {
                        val currentMode = session.player.repeatMode
                        val newMode = when (currentMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                            else -> Player.REPEAT_MODE_OFF
                        }
                        session.player.repeatMode = newMode
                        refreshMediaSessionUi(session)
                        requestWidgetFullUpdate(force = true)
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_LIKE -> {
                        val songId = session.player.currentMediaItem?.mediaId
                            ?: return@onCustomCommand Futures.immediateFuture(
                                SessionResult(SessionError.ERROR_UNKNOWN)
                            )
                        val targetFavoriteState = !favoriteSongIds.contains(songId)
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = targetFavoriteState
                        )
                    }
                    MusicNotificationProvider.CUSTOM_COMMAND_SET_FAVORITE_STATE -> {
                        val enabled = args.getBoolean(
                            MusicNotificationProvider.EXTRA_FAVORITE_ENABLED,
                            false
                        )
                        return setCurrentSongFavoriteState(
                            session = session,
                            targetFavoriteState = enabled
                        )
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                val childLimit = params?.extras
                    ?.getInt(MediaConstants.EXTRAS_KEY_ROOT_CHILDREN_LIMIT, 0)
                    ?.takeIf { it > 0 }
                val rootExtras = Bundle().apply {
                    putInt(
                        MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                        MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                    putInt(
                        MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                        MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
                return Futures.immediateFuture(
                    LibraryResult.ofItem(
                        autoMediaBrowseTree.rootItem(childLimit),
                        LibraryParams.Builder().setExtras(rootExtras).build()
                    )
                )
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                return serviceScope.future {
                    try {
                        val children = autoMediaBrowseTree.children(parentId, AutoPage.of(page, pageSize))
                            ?: return@future LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                        grantArtworkUriPermissions(browser.packageName, children)
                        LibraryResult.ofItemList(children, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetChildren failed for parentId=%s", parentId)
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                return serviceScope.future {
                    try {
                        val item = autoMediaBrowseTree.item(mediaId)
                            ?: return@future LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                        grantArtworkUriPermissions(browser.packageName, listOf(item))
                        LibraryResult.ofItem(item, null)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetItem failed for mediaId=%s", mediaId)
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onSearch(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                return serviceScope.future {
                    val results = try {
                        autoMediaBrowseTree.search(query)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "Library search failed")
                        emptyList()
                    }
                    autoSearchCache.put(browserKey(browser), query, results)
                    // Browsers only read results after this notification, Android Auto included.
                    withContext(Dispatchers.Main) {
                        session.notifySearchResultChanged(browser, query, results.size, params)
                    }
                    LibraryResult.ofVoid()
                }
            }

            override fun onGetSearchResult(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                return serviceScope.future {
                    try {
                        val key = browserKey(browser)
                        val results = autoSearchCache.get(key, query)
                            ?: autoMediaBrowseTree.search(query).also { autoSearchCache.put(key, query, it) }
                        val pageItems = AutoPage.of(page, pageSize).slice(results)
                        grantArtworkUriPermissions(browser.packageName, pageItems)
                        LibraryResult.ofItemList(pageItems, params)
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "onGetSearchResult failed")
                        LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                isForPlayback: Boolean
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                if (!canBrowseLibrary(controller)) {
                    Timber.tag(TAG).w(
                        "Rejected playback resumption from unauthorized package=%s uid=%d",
                        controller.packageName,
                        controller.uid
                    )
                    return Futures.immediateFailedFuture(
                        SecurityException("Playback resumption denied for ${controller.packageName}")
                    )
                }
                val restoreJob = playbackRestoreJob
                return serviceScope.future {
                    // The restore started in onCreate also brings back repeat and shuffle.
                    restoreJob?.join()
                    val liveResumption = buildLivePlaybackResumption()
                    val resumption = liveResumption ?: buildPlaybackResumption()
                        ?: throw UnsupportedOperationException("No saved queue to resume")
                    grantArtworkUriPermissions(controller.packageName, resumption.mediaItems)
                    resumption
                }
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return serviceScope.future {
                    resolveRequestedItems(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = controller.packageName == packageName,
                        allowLibraryRequests = canBrowseLibrary(controller)
                    ).also { resolvedItems ->
                        grantArtworkUriPermissions(
                            controller.packageName,
                            resolvedItems.trustedArtworkGrantItems
                        )
                    }.mediaItems
                }
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                return serviceScope.future {
                    val exposeInternalArtwork = controller.packageName == packageName
                    val allowLibraryRequests = canBrowseLibrary(controller)
                    // A single browsed song or folder, or a voice request, plays with its folder
                    // or search results as the queue.
                    val libraryRequest = mediaItems.singleOrNull()
                        ?.takeIf { allowLibraryRequests && isLibraryRequest(it) }
                    if (libraryRequest != null) {
                        val queue = resolveLibraryQueue(libraryRequest)
                            ?: throw IllegalArgumentException("Nothing to play for this request")
                        val queueItems = buildQueueItems(
                            songs = queue.songs,
                            exposeInternalArtwork = exposeInternalArtwork,
                            playlistId = queue.playlistId
                        )
                        grantArtworkUriPermissions(controller.packageName, queueItems)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            queueItems,
                            queue.startIndex,
                            startPositionMs
                        )
                    }
                    val resolvedItems = resolveRequestedItems(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = exposeInternalArtwork,
                        allowLibraryRequests = allowLibraryRequests
                    )
                    grantArtworkUriPermissions(
                        controller.packageName,
                        resolvedItems.trustedArtworkGrantItems
                    )
                    val safeStartIndex = startIndex.coerceIn(
                        0,
                        (resolvedItems.mediaItems.size - 1).coerceAtLeast(0)
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolvedItems.mediaItems,
                        safeStartIndex,
                        startPositionMs
                    )
                }
            }
        }

        val initialSessionPlayer = wrapSessionPlayer(engine.masterPlayer).also {
            it.addListener(playerListener)
        }
        mediaSession = buildMediaLibrarySession(initialSessionPlayer, callback)
        navidromePlayQueueSync.attach(serviceScope, engine)

        val localOnlyProvider = LocalOnlyMediaNotificationProvider(this).also {
            it.setSmallIcon(R.drawable.monochrome_player)
        }
        setMediaNotificationProvider(localOnlyProvider)
        if (temporaryForegroundStartedInOnCreate) {
            serviceScope.launch {
                delay(2_000L)
                // An auto play, cold widget action or media button ends its foreground itself, and
                // without the placeholder Media3's notification is in charge.
                if (temporaryForegroundNotificationVisible &&
                    !autoPlayHoldsForeground &&
                    !pendingPlaybackHoldsForeground &&
                    mediaSession?.player?.hasForegroundPlaybackIntent() != true
                ) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    clearTemporaryForegroundNotification()
                }
            }
        }
        playbackRestoreJob = serviceScope.launch {
            restorePlaybackQueueSnapshotIfNeeded()
            mediaSession?.let { refreshMediaSessionUi(it) }
            requestWidgetFullUpdate(force = true)
        }

        serviceScope.launch {
            musicRepository.getFavoriteSongIdsFlow().collect { ids ->
                Timber.tag("MusicService")
                    .d("favoriteSongIdsFlow(Room) collected. New ids size: ${ids.size}")
                val oldIds = favoriteSongIds
                favoriteSongIds = ids
                val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
                if (currentSongId != null) {
                    val wasFavorite = oldIds.contains(currentSongId)
                    val isFavorite = ids.contains(currentSongId)
                    if (wasFavorite != isFavorite) {
                        Timber.tag("MusicService")
                            .d("Favorite status changed for current song. Updating notification.")
                        mediaSession?.let { refreshMediaSessionUi(it) }
                        requestWidgetFullUpdate(force = true)
                    }
                }
                if (oldIds != ids) {
                    mediaSession?.notifyChildrenChanged(AutoCategory.FAVORITES.mediaId, ids.size, null)
                }
            }
        }
    }

    private fun startTemporaryForegroundForCommand() {
        val notification = NotificationCompat.Builder(
            this,
            PixelPlayerApplication.NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(getString(R.string.app_name))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(getOpenAppPendingIntent())
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            temporaryForegroundNotificationVisible = true
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to promote service to foreground for external command")
        }
    }

    /**
     * Media3's notification provider posts under its own id, so promoting the real
     * media notification does not replace the temporary placeholder — without an
     * explicit cancel the placeholder stays behind forever once the session
     * notification takes over the foreground.
     */
    private fun clearTemporaryForegroundNotification() {
        if (!temporaryForegroundNotificationVisible) return
        temporaryForegroundNotificationVisible = false
        runCatching {
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to cancel temporary foreground notification")
        }
    }

    private fun isServiceAlreadyForeground(): Boolean {
        val player = mediaSession?.player ?: return false
        return isServiceAlreadyForeground(
            isForegroundServiceActive = isPlaybackOngoing() || temporaryForegroundNotificationVisible,
            hasForegroundPlaybackIntent = player.hasForegroundPlaybackIntent()
        )
    }

    private fun Player.hasForegroundPlaybackIntent(): Boolean {
        return playWhenReady &&
            mediaItemCount > 0 &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedTemporaryForegroundInOnCreate = temporaryForegroundStartedInOnCreate
        temporaryForegroundStartedInOnCreate = false
        val pendingTemporaryForegroundStart = consumePendingTemporaryForegroundStart()
        val forcedForegroundStart =
            intent?.getBooleanExtra(EXTRA_FORCE_FOREGROUND_ON_START, false) == true
        val isMediaButtonIntent = intent?.action == Intent.ACTION_MEDIA_BUTTON
        val autoPlayTrigger = AutoPlayTrigger.fromAction(intent?.action)
        // Already playing in the foreground (e.g. the tile pausing): no placeholder flash.
        val needsTemporaryForeground = !(autoPlayTrigger != null && isServiceAlreadyForeground()) &&
            requiresTemporaryForegroundForStart(
            forcedForegroundStart = forcedForegroundStart,
            pendingTemporaryForegroundStart = pendingTemporaryForegroundStart,
            isMediaButtonIntent = isMediaButtonIntent,
            startedTemporaryForegroundInOnCreate = startedTemporaryForegroundInOnCreate,
            serviceAlreadyForeground = isServiceAlreadyForeground()
        )
        if (needsTemporaryForeground && !startedTemporaryForegroundInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        var deferredWidgetAction = false
        intent?.action?.let { action ->
            Timber.tag(TAG).d("onStartCommand widget action: %s", action)
            val player = mediaSession?.player ?: engine.masterPlayer
            val needsColdQueueRestore =
                player.mediaItemCount == 0 || playbackRestoreJob?.isActive == true
            when (action) {
                PlayerActions.PLAY_PAUSE,
                PlayerActions.NEXT,
                PlayerActions.PREVIOUS,
                PlayerActions.PLAY_FROM_QUEUE -> {
                    if (needsColdQueueRestore) {
                        deferredWidgetAction = true
                        launchWidgetPlaybackAction(
                            action = action,
                            intent = intent,
                            startId = startId,
                            holdsForeground = needsTemporaryForeground || startedTemporaryForegroundInOnCreate,
                        )
                    } else {
                        executeWidgetPlaybackAction(player, action, intent)
                    }
                }
                PlayerActions.FAVORITE -> {
                    val songId = player.currentMediaItem?.mediaId
                    if (!songId.isNullOrBlank()) {
                        serviceScope.launch {
                            val updatedFavorite = musicRepository.toggleFavoriteStatus(songId)
                            favoriteSongIds = if (updatedFavorite) {
                                favoriteSongIds + songId
                            } else {
                                favoriteSongIds - songId
                            }
                            mediaSession?.let { refreshMediaSessionUi(it) }
                            requestWidgetFullUpdate(force = true)
                        }
                    }
                }
                PlayerActions.SHUFFLE -> {
                    val newState = !isManualShuffleEnabled
                    mediaSession?.let { session ->
                        updateManualShuffleState(session, enabled = newState, broadcast = true)
                    } ?: run {
                        isManualShuffleEnabled = newState
                        requestWidgetFullUpdate(force = true)
                    }
                }
                PlayerActions.REPEAT -> {
                    val newMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                        else -> Player.REPEAT_MODE_OFF
                    }
                    player.repeatMode = newMode
                    requestWidgetFullUpdate(force = true)
                }
            }
        }
        if (autoPlayTrigger != null) {
            launchAutoPlay(
                autoPlayTrigger,
                startId = startId,
                holdsForeground = needsTemporaryForeground || startedTemporaryForegroundInOnCreate,
                args = intent?.extras ?: Bundle.EMPTY
            )
        }
        val startCommandResult = try {
            super.onStartCommand(intent, flags, startId)
        } catch (e: IllegalStateException) {
            // Media3 promotes to foreground before stopping itself on a stale self-start
            // intent (e.g. after the queue empties); Android may refuse that from background.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                e !is ForegroundServiceStartNotAllowedException
            ) throw e
            Timber.tag(TAG).w(e, "Media3 start command could not go foreground; stopping")
            clearTemporaryForegroundNotification()
            stopSelf()
            return START_NOT_STICKY
        }
        if (autoPlayTrigger == null &&
            !deferredWidgetAction &&
            (needsTemporaryForeground || startedTemporaryForegroundInOnCreate) &&
            mediaSession?.player?.hasForegroundPlaybackIntent() != true
        ) {
            when {
                isMediaButtonIntent && intent.isPlayKeyPress() -> awaitMediaButtonPlayback(startId)
                // Android 11 sends media keys straight to the service, so the key up of a press
                // arrives here too. The running wait ends the foreground for this start as well.
                pendingPlaybackHoldsForeground -> pendingPlaybackStartId = startId
                else -> {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    clearTemporaryForegroundNotification()
                    if (needsTemporaryForeground) {
                        stopSelfResult(startId)
                    }
                }
            }
        }
        return startCommandResult
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val session = mediaSession
        val continuePlayback = shouldContinuePlaybackAfterTaskRemoved(
            hasForegroundPlaybackIntent = session?.player?.hasForegroundPlaybackIntent() == true,
            keepPlayingInBackground = keepPlayingInBackground
        )
        if (continuePlayback && session != null) {
            // Media3's default onTaskRemoved pauses all players and stops the service
            // whenever it is not in foreground state, and OEMs freeze cached processes
            // that have no foreground service — either way playback dies with the task.
            if (!isPlaybackOngoing()) {
                Timber.tag(TAG).w(
                    "Task removed while playing without foreground state; re-promoting."
                )
                onUpdateNotification(session, startInForegroundRequired = true)
            }
            return
        }
        stopPlaybackAndUnload(reason = "task_removed")
    }

    /**
     * Builds the session, releasing one a previous service instance left behind. If Media3 still
     * holds the default session id, retries with a unique one instead of crashing the service.
     */
    private fun buildMediaLibrarySession(
        player: Player,
        callback: MediaLibrarySession.Callback
    ): MediaLibrarySession {
        releaseLingeringMediaSession()
        val sessionActivity = getOpenAppPendingIntent()
        val bitmapLoader = CoilBitmapLoader(this, serviceScope)

        fun createSession(sessionId: String? = null): MediaLibrarySession {
            val builder = MediaLibrarySession.Builder(this, player, callback)
                .setSessionActivity(sessionActivity)
                .setBitmapLoader(bitmapLoader)
            if (sessionId != null) builder.setId(sessionId)
            return builder.build()
        }

        val session = try {
            createSession()
        } catch (e: IllegalStateException) {
            if (e.message?.contains("Session ID must be unique") != true) throw e
            val fallbackId = "pixelplayer-${UUID.randomUUID()}"
            Timber.tag(TAG).w(e, "Default MediaLibrarySession id in use; retrying with id=%s", fallbackId)
            createSession(fallbackId)
        }
        activeMediaSession.set(session)
        return session
    }

    /** Runs one teardown step so a failure cannot keep the later ones from running. */
    private inline fun runDestroyStep(name: String, step: () -> Unit) {
        runCatching(step).onFailure { Timber.tag(TAG).w(it, "onDestroy: %s failed", name) }
    }

    override fun onDestroy() {
        try {
            PlaybackActivityTracker.setPlaybackActive(false)
            runDestroyStep("clear published artwork") {
                com.lostf1sh.pixelplayeross.data.provider.SharedArtworkContentProvider.clearPublishedSessionArtwork()
            }
            runDestroyStep("finalize listening session") {
                listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)
            }
            runDestroyStep("report Navidrome stop") {
                val player = engine.masterPlayer
                navidromePlaybackReporter.onPlaybackStopped(player.currentPosition, player.playbackParameters.speed)
            }
            runDestroyStep("save Navidrome play queue") { navidromePlayQueueSync.detach() }
            stopNavidromePlaybackReporting()
            runDestroyStep("flush playback snapshot") { flushPendingPlaybackSnapshotOnDestroy() }
            playbackSnapshotPersistJob?.cancel()
            mediaSessionButtonRefreshJob?.cancel()
            followUpMediaSessionUiRefreshJob?.cancel()
            debouncedWidgetUpdateJob?.cancel()
            runDestroyStep("unregister headset monitor") { unregisterHeadsetReconnectMonitor() }
            replayGainProcessor.cancel()

            runDestroyStep("detach sleep timer handlers") { sleepTimerSession.detachCommandHandlers() }
            runDestroyStep("release sleep timer") { sleepTimerController.release() }
            runDestroyStep("remove sleep timer notification") { sleepTimerNotifier.release() }
            runDestroyStep("release lyrics widget updater") { lyricsWidgetUpdater.release() }
            runDestroyStep("detach Keep playing") { keepPlayingController.detach() }
            runDestroyStep("detach A-B loop") { abLoopController.detach() }
            runDestroyStep("release rhythm haptics") { rhythmHapticsController.detach() }
            engine.removePlayerSwapListener(playerSwapListener)
            engine.removeTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
            engine.removeTransitionFinishedListener(transitionFinishedListener)
            engine.setOnPlayerAboutToBeReleasedListener {}
            runDestroyStep("remove session player listener") { mediaSession?.player?.removeListener(playerListener) }
            runDestroyStep("remove engine player listener") { engine.masterPlayer.removeListener(playerListener) }
        } finally {
            // Whatever failed above, the session is released: a leaked one blocks the next
            // service instance from creating its own.
            mediaSession?.let { session ->
                mediaSession = null
                activeMediaSession.compareAndSet(session, null)
                runDestroyStep("release media session") { session.release() }
            }
            runDestroyStep("close audio effect session") { externalAudioEffectSession.close() }
            runDestroyStep("release playlist EQ") { playlistEqController.release() }
            runDestroyStep("release engine") { engine.release() }
            runDestroyStep("release controller") { controller.release() }
            runDestroyStep("clear temporary foreground notification") { clearTemporaryForegroundNotification() }
            serviceScope.cancel()
            Thread.currentThread().setUncaughtExceptionHandler(previousMainThreadExceptionHandler)
            previousMainThreadExceptionHandler = null
            super.onDestroy()
        }
    }

    @Suppress("DEPRECATION") // TRIM_MEMORY_RUNNING_LOW: the threshold also covers every higher level.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The widget artwork is held twice (the bytes cache and the last PlayerInfo); both are
        // rebuilt by the next widget update.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Timber.tag(TAG).d("onTrimMemory(level=%d): releasing widget artwork caches", level)
            cachedWidgetArtSourceKey = null
            cachedWidgetArtResolvedUri = null
            cachedWidgetArtBytes = null
            lastWidgetPlayerInfo = null
        }
    }

    private fun getNavidromeId(mediaItem: MediaItem?): String? = mediaItem?.navidromeSongId()

    private fun isNavidromeMediaItem(mediaItem: MediaItem?): Boolean {
        return getNavidromeId(mediaItem) != null
    }

    /** The player's duration, or the item's stored one while the player doesn't know it yet. */
    private fun navidromeDurationMs(player: Player, mediaItem: MediaItem?): Long =
        player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
            ?: mediaItem?.mediaMetadata?.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
            ?: 0L

    private var navidromePlaybackReportJob: Job? = null

    /** Periodic "now playing" refresh, also waking up when the current play reaches its threshold. */
    private fun startNavidromePlaybackReporting() {
        navidromePlaybackReportJob?.cancel()
        navidromePlaybackReportJob = serviceScope.launch {
            while (true) {
                delay(navidromePlaybackReporter.nextTickDelayMs())
                val player = engine.masterPlayer
                if (player.isPlaying && isNavidromeMediaItem(player.currentMediaItem)) {
                    navidromePlaybackReporter.onTick(
                        positionMs = player.currentPosition,
                        playbackRate = player.playbackParameters.speed,
                        durationMs = navidromeDurationMs(player, player.currentMediaItem)
                    )
                }
            }
        }
    }

    private fun stopNavidromePlaybackReporting() {
        navidromePlaybackReportJob?.cancel()
        navidromePlaybackReportJob = null
    }

    private var consecutivePlaybackErrors = 0
    private val maxConsecutivePlaybackErrors = 5

    private val playerListener = object : Player.Listener {
        override fun onVolumeChanged(volume: Float) {
            replayGainProcessor.onPlayerVolumeChanged(volume)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).d("onIsPlayingChanged: $isPlaying. Duration: ${player.duration}, Seekable: ${player.isCurrentMediaItemSeekable}")
            PlaybackActivityTracker.setPlaybackActive(isPlaying)
            syncLocalListeningStatsFromPlayer(player)
            navidromePlayQueueSync.onIsPlayingChanged(isPlaying)

            if (player.playbackState != Player.STATE_ENDED) {
                navidromePlaybackReporter.onPlayingChanged(
                    isPlaying = isPlaying,
                    positionMs = player.currentPosition,
                    playbackRate = player.playbackParameters.speed,
                    durationMs = navidromeDurationMs(player, player.currentMediaItem),
                    song = player.currentMediaItem?.navidromeSongRef()
                )
            }
            if (isPlaying) {
                startNavidromePlaybackReporting()
            } else {
                stopNavidromePlaybackReporting()
            }

            if (isPlaying) {
                replayGainProcessor.reapplyLastAppliedVolume(player)
            }
            lyricsWidgetUpdater.onPlaybackChanged()
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            when {
                playWhenReady -> clearHeadsetReconnectResume()
                !resumeOnHeadsetReconnectEnabled -> clearHeadsetReconnectResume()
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                    shouldResumeAfterHeadsetReconnect = true
                    lastNoisyPauseRealtimeMs = SystemClock.elapsedRealtime()
                    Timber.tag(TAG).d("Marked playback for headset reconnect resume")
                }
                else -> clearHeadsetReconnectResume()
            }
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val canSeek = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            val player = engine.masterPlayer
            Timber.tag(TAG).w("onAvailableCommandsChanged. Can Seek Command? $canSeek. IsSeekable? ${player.isCurrentMediaItemSeekable}. Duration: ${player.duration}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            Timber.tag(TAG).d("Playback state changed: $playbackState")
            if (playbackState == Player.STATE_READY) {
                consecutivePlaybackErrors = 0
            }
            if (playbackState == Player.STATE_ENDED) {
                listeningStatsTracker.finalizeCurrentSession()
                val endedPlayer = mediaSession?.player ?: engine.masterPlayer
                navidromePlaybackReporter.onPlaybackStopped(
                    endedPlayer.currentPosition,
                    endedPlayer.playbackParameters.speed
                )

                sleepTimerController.onPlaybackEnded()
                stopNavidromePlaybackReporting()
            } else {
                syncLocalListeningStatsFromPlayer(mediaSession?.player ?: engine.masterPlayer)
            }
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist(immediate = playbackState == Player.STATE_IDLE)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Source timeline updates (for example, a newly prepared next item) do not change
            // the queue metadata persisted here. Rebuilding hundreds of items for those updates
            // puts the same work back on the next/previous transition hot path.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                playbackSnapshotItemCache.invalidate()
                keepPlayingController.onPlaybackChanged()
                navidromePlayQueueSync.onQueueChanged()
            }
            requestWidgetFullUpdate(force = true)
            schedulePlaybackSnapshotPersist(immediate = timeline.isEmpty)
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                navidromePlayQueueSync.onQueueChanged()
                lyricsWidgetUpdater.onPlaybackChanged()
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                oldPosition.mediaItemIndex == newPosition.mediaItemIndex
            ) {
                val player = engine.masterPlayer
                navidromePlaybackReporter.onSeek(newPosition.positionMs, player.isPlaying, player.playbackParameters.speed)
            }

            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                reason == Player.DISCONTINUITY_REASON_SEEK
            ) {
                val currentItem = mediaSession?.player?.currentMediaItem
                val oldMediaId = oldPosition.mediaItem?.mediaId
                val newMediaId = newPosition.mediaItem?.mediaId
                if (oldMediaId != null && oldMediaId == newMediaId) {
                    replayGainProcessor.reapplyLastAppliedVolume(engine.masterPlayer)
                } else {
                    replayGainProcessor.apply(currentItem)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            unsupportedFormatWarnedMediaId = null
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "media_item_transition",
            ) {
                mapOf("reason" to reason.toString())
            }
            mediaItem?.let(::grantArtworkUriPermissionsToConnectedControllers)
            syncLocalListeningStatsFromPlayer(mediaSession?.player ?: engine.masterPlayer, forceNewSession = true)
            navidromePlayQueueSync.onQueueChanged()
            // Every transition (skip, auto-advance, repeat of the same song) ends the previous
            // play, which still counts if it was listened to long enough.
            val transitionPlayer = engine.masterPlayer
            navidromePlaybackReporter.onTrackChanged(
                song = mediaItem?.navidromeSongRef(),
                durationMs = navidromeDurationMs(transitionPlayer, mediaItem),
                positionMs = transitionPlayer.currentPosition,
                isPlaying = transitionPlayer.isPlaying,
                playbackRate = transitionPlayer.playbackParameters.speed
            )
            if (isNavidromeMediaItem(mediaItem) && transitionPlayer.isPlaying) {
                startNavidromePlaybackReporting()
            } else if (!isNavidromeMediaItem(mediaItem)) {
                stopNavidromePlaybackReporting()
            }

            sleepTimerController.onMediaItemTransition(mediaItem, reason)
            lyricsWidgetUpdater.onPlaybackChanged()
            keepPlayingController.onPlaybackChanged()
            val hadOverride = songPlaybackSpeedOverride != null
            clearStaleSongPlaybackSpeedOverride(mediaItem?.mediaId)
            if (hadOverride) {
                applyPlaybackSpeed(mediaSession?.player ?: engine.masterPlayer)
            }
            replayGainProcessor.apply(mediaSession?.player?.currentMediaItem)
            val player = engine.masterPlayer
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex != androidx.media3.common.C.INDEX_UNSET) {
                runCatching { replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex)) }
            }
            requestWidgetFullUpdate(force = false)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onMetadata(metadata: Metadata) {
            showRadioNowPlaying(metadata)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            lyricsWidgetUpdater.onPlaybackChanged()
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            val activePlayer = mediaSession?.player ?: engine.masterPlayer
            replayGainProcessor.onMediaMetadataChanged(activePlayer.currentMediaItem)
        }

        override fun onTracksChanged(tracks: Tracks) {
            warnIfNoDecodableAudioTrack(tracks)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Timber.tag("MusicService")
                .d("playerListener.onShuffleModeEnabledChanged: $shuffleModeEnabled")
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            sleepTimerController.onRepeatModeChanged(repeatMode)
            keepPlayingController.onPlaybackChanged()
            requestWidgetFullUpdate(force = true)
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayerError(error: PlaybackException) {
            // The engine is rebuilding the player to retry this item with another decoder.
            if (engine.isRecoveringFrom(error)) return
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).e(error, "Player error on item %s", player.currentMediaItem?.mediaId)
            AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
                name = "player_error"
            ) {
                mapOf(
                    "code" to error.errorCodeName,
                    "message" to (error.message ?: error.javaClass.simpleName)
                )
            }
            if (player.hasNextMediaItem() && consecutivePlaybackErrors < maxConsecutivePlaybackErrors) {
                consecutivePlaybackErrors++
                player.seekToNextMediaItem()
                player.prepare()
            } else {
                consecutivePlaybackErrors = 0
            }
        }
    }

    /** MediaId already reported by [warnIfNoDecodableAudioTrack], to avoid repeat toasts. */
    private var unsupportedFormatWarnedMediaId: String? = null

    /**
     * Tells the user when no renderer (platform or FFmpeg) can decode the current item's audio.
     * The engine's [com.lostf1sh.pixelplayeross.data.service.player.UnsupportedAudioListener]
     * pauses the player so ExoPlayer does not advance a silent clock.
     */
    private fun warnIfNoDecodableAudioTrack(tracks: Tracks) {
        if (!AudioDecoderPolicy.hasUnsupportedAudio(tracks)) return
        val mediaItem = (mediaSession?.player ?: engine.masterPlayer).currentMediaItem ?: return
        // onTracksChanged fires repeatedly for the same item; warn once per track.
        if (unsupportedFormatWarnedMediaId == mediaItem.mediaId) return
        unsupportedFormatWarnedMediaId = mediaItem.mediaId

        val format = tracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .firstNotNullOfOrNull { group ->
                (0 until group.length).firstNotNullOfOrNull { group.getTrackFormat(it).sampleMimeType }
            }
        val trackTitle = mediaItem.mediaMetadata.title?.toString()?.takeIf(String::isNotBlank)
            ?: getString(R.string.unknown_song_title)
        Timber.tag(TAG).e(
            "No renderer can decode the audio track of '%s' (format=%s); playback paused",
            trackTitle, format
        )
        Toast.makeText(
            this,
            getString(
                R.string.player_unsupported_format,
                trackTitle,
                format ?: getString(R.string.player_unsupported_format_unknown)
            ),
            Toast.LENGTH_LONG
        ).show()
    }

    /**
     * Applies the user's playback speed to [player], preserving pitch (time-stretch): the playing
     * song's own speed while it has one, otherwise the default speed.
     */
    private fun applyPlaybackSpeed(player: Player) {
        val speed = songPlaybackSpeedOverride
            ?.takeIf { it.first == player.currentMediaItem?.mediaId }
            ?.second
            ?: userPlaybackSpeed
        if (abs(player.playbackParameters.speed - speed) > 0.001f) {
            player.setPlaybackSpeed(speed)
        }
    }

    private fun registerHeadsetReconnectMonitor() {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!addedDevices.any(::isReconnectableHeadsetOutput)) return
                maybeResumeAfterHeadsetReconnect()
            }
        }

        audioManager.registerAudioDeviceCallback(callback, null)
        headsetReconnectCallback = callback
    }

    private fun unregisterHeadsetReconnectMonitor() {
        headsetReconnectCallback?.let { callback ->
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
        headsetReconnectCallback = null
        clearHeadsetReconnectResume()
    }

    private fun executeWidgetPlaybackAction(player: Player, action: String, intent: Intent) {
        when (action) {
            PlayerActions.PLAY_PAUSE -> {
                if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                    player.prepare()
                }
                if (player.playWhenReady) {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_ENDED && player.mediaItemCount > 0) {
                        player.seekToDefaultPosition()
                    }
                    player.play()
                }
                requestWidgetFullUpdate(force = true)
            }
            PlayerActions.NEXT -> {
                player.seekToNext()
                requestWidgetFullUpdate(force = true)
            }
            PlayerActions.PREVIOUS -> {
                player.seekToPrevious()
                requestWidgetFullUpdate(force = true)
            }
            PlayerActions.PLAY_FROM_QUEUE -> {
                val songId = intent.getLongExtra("song_id", -1L)
                if (songId != -1L) {
                    val timeline = player.currentTimeline
                    if (!timeline.isEmpty) {
                        val window = Timeline.Window()
                        for (i in 0 until timeline.windowCount) {
                            timeline.getWindow(i, window)
                            if (window.mediaItem.mediaId.toLongOrNull() == songId) {
                                player.seekTo(i, C.TIME_UNSET)
                                player.prepare()
                                player.play()
                                break
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Handles widget playback commands when the service started cold and the saved queue has not
     * finished restoring yet (or no saved queue exists yet, e.g. app was never opened).
     */
    private fun launchWidgetPlaybackAction(
        action: String,
        intent: Intent,
        startId: Int,
        holdsForeground: Boolean,
    ) {
        mediaSession?.let { session -> if (!isSessionAdded(session)) addSession(session) }
        launchPendingPlayback(startId, holdsForeground) {
            playbackRestoreJob?.join()
            if (engine.masterPlayer.mediaItemCount == 0) {
                restorePlaybackQueueSnapshotIfNeeded()
            }
            val player = mediaSession?.player ?: engine.masterPlayer
            if (action == PlayerActions.PLAY_PAUSE && player.mediaItemCount == 0) {
                // App has no saved queue yet (for example first launch from the home widget):
                // populate from the library so Play actually starts music.
                playAutoPlaySource(AutoPlaySource.ShuffleAll)
                requestWidgetFullUpdate(force = true)
            } else if (player.mediaItemCount > 0) {
                executeWidgetPlaybackAction(player, action, intent)
            } else {
                requestWidgetFullUpdate(force = true)
            }
        }
    }

    /**
     * Keeps the foreground of a media button start until Media3, which already has the key, plays
     * the saved queue. Leaving it earlier stops the service while the queue still loads, and
     * Android 15+ ignores audio focus requests from background apps without a foreground service.
     */
    private fun awaitMediaButtonPlayback(startId: Int) {
        launchPendingPlayback(startId, holdsForeground = true) {
            playbackRestoreJob?.join()
            withTimeoutOrNull(MEDIA_BUTTON_PLAYBACK_TIMEOUT_MS) {
                while (mediaSession?.player?.hasForegroundPlaybackIntent() != true) {
                    delay(MEDIA_BUTTON_PLAYBACK_POLL_MS)
                }
            }
        }
    }

    /**
     * Runs a playback command that has to wait for the player and, when this start
     * [holdsForeground], keeps the temporary foreground until it ends. A newer command replaces a
     * running one.
     */
    private fun launchPendingPlayback(
        startId: Int,
        holdsForeground: Boolean,
        command: suspend () -> Unit,
    ) {
        if (holdsForeground) {
            pendingPlaybackHoldsForeground = true
            pendingPlaybackStartId = startId
        }
        pendingPlaybackJob?.cancel()
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                command()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Pending playback command failed")
            } finally {
                if (pendingPlaybackJob === coroutineContext[Job]) {
                    pendingPlaybackJob = null
                    finishPendingPlaybackForeground()
                }
            }
        }
        pendingPlaybackJob = job
        job.start()
    }

    private fun finishPendingPlaybackForeground() {
        if (!pendingPlaybackHoldsForeground) return
        pendingPlaybackHoldsForeground = false
        val startId = pendingPlaybackStartId
        pendingPlaybackStartId = null
        val session = mediaSession
        if (session?.player?.hasForegroundPlaybackIntent() == true) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        clearTemporaryForegroundNotification()
        session?.let { refreshMediaSessionUi(it, force = true) }
        startId?.let(::stopSelfResult)
    }

    /**
     * Runs an auto play ([AutoPlayTrigger]) and, when this start [holdsForeground], keeps the
     * temporary foreground until playback starts: Android 15+ ignores audio focus requests from
     * background apps without a foreground service. A newer auto play replaces a running one.
     */
    private fun launchAutoPlay(
        trigger: AutoPlayTrigger,
        startId: Int?,
        holdsForeground: Boolean,
        args: Bundle,
    ): Job {
        // Media3 learns about a session when a controller connects; with the app closed none
        // has, and without this no media notification would show.
        mediaSession?.let { session -> if (!isSessionAdded(session)) addSession(session) }
        if (holdsForeground) {
            autoPlayHoldsForeground = true
            autoPlayStartId = startId
        }
        autoPlayJob?.cancel()
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                when (trigger) {
                    AutoPlayTrigger.BLUETOOTH -> runBluetoothAutoPlay()
                    AutoPlayTrigger.QS_TILE -> runTileAutoPlay()
                    AutoPlayTrigger.AUTOMATION -> runAutomationCommand(args)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Auto play (%s) failed", trigger)
            } finally {
                if (autoPlayJob === coroutineContext[Job]) {
                    autoPlayJob = null
                    finishAutoPlayForeground()
                }
            }
        }
        autoPlayJob = job
        job.start()
        return job
    }

    private fun finishAutoPlayForeground() {
        if (!autoPlayHoldsForeground) return
        autoPlayHoldsForeground = false
        val startId = autoPlayStartId
        autoPlayStartId = null
        // Playing: Media3 promotes the media notification and onUpdateNotification clears the
        // placeholder. Otherwise drop the foreground this start took.
        val session = mediaSession
        if (session?.player?.hasForegroundPlaybackIntent() == true) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        clearTemporaryForegroundNotification()
        // Updates held back while waiting (onUpdateNotification) catch up.
        session?.let { refreshMediaSessionUi(it, force = true) }
        startId?.let(::stopSelfResult)
    }

    /**
     * Plays the Bluetooth auto play source once Android routes audio to the device (the ACL
     * broadcast comes first), unless something already plays: resume-on-reconnect or the
     * device's own play command win.
     */
    private suspend fun runBluetoothAutoPlay() {
        val deadline = SystemClock.elapsedRealtime() + AUTO_PLAY_ROUTE_TIMEOUT_MS
        while (!hasBluetoothAudioOutput()) {
            if (SystemClock.elapsedRealtime() >= deadline) {
                Timber.tag(TAG).d("Bluetooth auto play: no Bluetooth audio route")
                return
            }
            delay(AUTO_PLAY_ROUTE_POLL_MS)
        }
        if (!userPreferencesRepository.bluetoothAutoPlayFlow.first()) return
        delay(AUTO_PLAY_SETTLE_MS)
        if ((mediaSession?.player ?: engine.masterPlayer).hasForegroundPlaybackIntent()) return
        playAutoPlaySource(userPreferencesRepository.bluetoothAutoPlaySourceFlow.first())
    }

    /** The Play music tile: pauses what plays, otherwise plays the tile's source. */
    private suspend fun runTileAutoPlay() {
        val player = mediaSession?.player ?: engine.masterPlayer
        if (player.hasForegroundPlaybackIntent()) {
            player.pause()
            return
        }
        playAutoPlaySource(userPreferencesRepository.qsTilePlaySourceFlow.first())
    }

    /** A command from an automation app, parsed and checked again: this service is exported. */
    private suspend fun runAutomationCommand(args: Bundle) {
        val command = AutomationCommand.fromBundle(args) ?: run {
            Timber.tag(TAG).w("Ignored an invalid automation command")
            return
        }
        automationCommandRunner.run(command, automationPlaybackHost)
    }

    private val automationPlaybackHost = object : AutomationPlaybackHost {
        override val player: Player get() = mediaSession?.player ?: engine.masterPlayer

        override suspend fun playCurrentOrSavedQueue(): Boolean {
            if (engine.masterPlayer.mediaItemCount == 0 && !loadAutoPlaySource(AutoPlaySource.LastQueue)) {
                return false
            }
            startLoadedQueue()
            return true
        }

        override suspend fun playSongs(songs: List<Song>, playlistId: String?) {
            if (setAutoPlayQueue(songs, playlistId)) startLoadedQueue()
        }

        override fun setSleepTimer(minutes: Int) = sleepTimerController.setDurationTimer(minutes)

        override fun cancelSleepTimer() = sleepTimerController.cancelTimer()
    }

    private suspend fun playAutoPlaySource(source: AutoPlaySource) {
        val loaded = source.fallbackChain().any { candidate -> loadAutoPlaySource(candidate) }
        if (!loaded) {
            Timber.tag(TAG).d("Auto play: nothing to play")
            return
        }
        startLoadedQueue()
    }

    private fun startLoadedQueue() {
        val player = mediaSession?.player ?: engine.masterPlayer
        when (player.playbackState) {
            Player.STATE_IDLE -> player.prepare()
            Player.STATE_ENDED -> player.seekToDefaultPosition()
            Player.STATE_BUFFERING, Player.STATE_READY -> Unit
        }
        player.play()
    }

    /** Puts [source] in the player; false when it has nothing to play. */
    private suspend fun loadAutoPlaySource(source: AutoPlaySource): Boolean {
        val songs = when (source) {
            AutoPlaySource.LastQueue -> {
                // The queue in the player, or the saved one (the restore started in onCreate).
                playbackRestoreJob?.join()
                restorePlaybackQueueSnapshotIfNeeded()
                return engine.masterPlayer.mediaItemCount > 0
            }
            AutoPlaySource.ShuffleAll -> musicRepository.getRandomSongs(AUTO_PLAY_SHUFFLE_LIMIT)
            is AutoPlaySource.Playlist -> {
                val playlist = playlistPreferencesRepository.getPlaylistsOnce()
                    .firstOrNull { it.id == source.playlistId } ?: return false
                val songsById = musicRepository.getSongsByIdsOnce(playlist.songIds).associateBy { it.id }
                playlist.songIds.mapNotNull(songsById::get)
            }
        }
        return setAutoPlayQueue(songs, (source as? AutoPlaySource.Playlist)?.playlistId)
    }

    /** Replaces the queue with [songs], prepared from the first; false when there are none. */
    private suspend fun setAutoPlayQueue(songs: List<Song>, playlistId: String?): Boolean {
        if (songs.isEmpty()) return false
        val items = songs.mapTo(ArrayList(songs.size)) { song ->
            MediaItemBuilder.withPlaylistId(MediaItemBuilder.build(song), playlistId)
        }
        runCatching { engine.resolveMediaItem(items[0]) }.getOrNull()?.let { items[0] = it }
        val player = mediaSession?.player ?: engine.masterPlayer
        player.setMediaItems(items, 0, 0L)
        player.prepare()
        return true
    }

    private fun hasBluetoothAudioOutput(): Boolean =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { AutoPlayPolicy.isBluetoothAudioOutput(it.type) }

    private fun maybeResumeAfterHeadsetReconnect() {
        if (!resumeOnHeadsetReconnectEnabled || !shouldResumeAfterHeadsetReconnect) return

        val elapsedSinceNoisyPause = SystemClock.elapsedRealtime() - lastNoisyPauseRealtimeMs
        if (elapsedSinceNoisyPause > HEADSET_RECONNECT_RESUME_WINDOW_MS) {
            clearHeadsetReconnectResume()
            return
        }

        if (!hasReconnectableHeadsetOutput()) {
            return
        }

        val player = engine.masterPlayer
        if (
            player.currentMediaItem == null ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) {
            clearHeadsetReconnectResume()
            return
        }

        Timber.tag(TAG).d("Resuming playback after headset reconnect")
        clearHeadsetReconnectResume()
        player.play()
    }

    private fun hasReconnectableHeadsetOutput(): Boolean {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any(::isReconnectableHeadsetOutput)
    }

    private fun isReconnectableHeadsetOutput(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
            else -> false
        }
    }

    private fun clearHeadsetReconnectResume() {
        shouldResumeAfterHeadsetReconnect = false
        lastNoisyPauseRealtimeMs = 0L
    }

    /**
     * Puts the song a live station announces (ICY StreamTitle, HLS ID3) on the station's queue
     * item. Replacing the item keeps the same stream playing, and the new title and artist reach
     * the notification, connected controllers and the in-app player like any metadata change.
     */
    private fun showRadioNowPlaying(metadata: Metadata) {
        if (engine.isTransitionRunning() || engine.isUsingWindowedQueue()) return
        val player = engine.masterPlayer
        val item = player.currentMediaItem ?: return
        if (!RadioStationMedia.isStation(item.mediaId)) return
        val track = RadioNowPlaying.trackFrom(metadata, item.mediaMetadata.albumTitle?.toString())
        val updated = RadioNowPlaying.itemWithTrack(item, track) ?: return
        player.replaceMediaItem(player.currentMediaItemIndex, updated)
    }

    private fun schedulePlaybackSnapshotPersist(immediate: Boolean = false) {
        if (isPlaybackUnloadInProgress) {
            return
        }
        playbackSnapshotPersistJob?.cancel()
        playbackSnapshotPersistJob = serviceScope.launch {
            if (!immediate) {
                delay(PLAYBACK_SNAPSHOT_DEBOUNCE_MS)
            }
            persistPlaybackSnapshot()
        }
    }

    private suspend fun persistPlaybackSnapshot(playWhenReadyOverride: Boolean? = null) {
        if (isRestoringPlaybackSnapshot) return
        val snapshot = capturePlaybackSnapshot(playWhenReadyOverride)
        runCatching {
            userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
        }.onFailure { e ->
            Timber.tag(TAG).w(e, "Failed to persist playback snapshot")
        }
    }

    private data class RawPlayerSnapshotState(
        val cachedItems: List<PlaybackQueueItemSnapshot>?,
        val mediaItemsToBuild: List<MediaItem>?,
        val currentMediaId: String?,
        val playerIndex: Int,
        val currentPositionMs: Long,
        val playWhenReady: Boolean,
        val repeatMode: Int,
        val shuffleEnabled: Boolean,
    )

    private suspend fun capturePlaybackSnapshot(playWhenReadyOverride: Boolean? = null): PlaybackQueueSnapshot? {
        val raw = withContext(Dispatchers.Main.immediate) {
            captureRawPlayerSnapshotState(playWhenReadyOverride)
        } ?: return null

        val snapshotItems = raw.cachedItems ?: withContext(Dispatchers.Default) {
            val items = raw.mediaItemsToBuild ?: return@withContext emptyList()
            buildPlaybackSnapshotItems(items.size) { index -> items[index] }
        }.also { built ->
            if (built.isNotEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    // Populate the cache only if the queue wasn't mutated while building off-main.
                    if (playbackSnapshotItemCache.peek() == null) {
                        playbackSnapshotItemCache.put(built)
                    }
                }
            }
        }

        if (snapshotItems.isEmpty()) {
            return null
        }

        val currentMediaId = raw.currentMediaId
        // Fast-path O(1) index match before scanning the full queue linearly.
        val safeCurrentIndex = when {
            raw.playerIndex in snapshotItems.indices &&
                (currentMediaId == null || snapshotItems[raw.playerIndex].mediaId == currentMediaId) -> raw.playerIndex
            currentMediaId != null -> snapshotItems.indexOfFirst { it.mediaId == currentMediaId }
                .takeIf { it >= 0 }
                ?: raw.playerIndex.takeIf { it in snapshotItems.indices }
                ?: 0
            raw.playerIndex in snapshotItems.indices -> raw.playerIndex
            else -> 0
        }

        return PlaybackQueueSnapshot(
            items = snapshotItems,
            currentMediaId = currentMediaId,
            currentIndex = safeCurrentIndex,
            currentPositionMs = raw.currentPositionMs,
            playWhenReady = raw.playWhenReady,
            repeatMode = raw.repeatMode,
            shuffleEnabled = raw.shuffleEnabled,
        )
    }

    private fun captureRawPlayerSnapshotState(
        playWhenReadyOverride: Boolean? = null
    ): RawPlayerSnapshotState? {
        val player = engine.masterPlayer
        val isWindowed = engine.isUsingWindowedQueue()
        val fullQueue = if (isWindowed) engine.getFullQueue() else null
        val mediaItemCount = fullQueue?.size ?: player.mediaItemCount
        if (mediaItemCount <= 0) {
            return null
        }

        val cached = playbackSnapshotItemCache.peek()
        val mediaItemsToBuild = if (cached == null) {
            if (fullQueue != null) {
                ArrayList(fullQueue)
            } else {
                ArrayList<MediaItem>(mediaItemCount).apply {
                    for (index in 0 until mediaItemCount) {
                        add(player.getMediaItemAt(index))
                    }
                }
            }
        } else {
            null
        }

        val currentMediaId = player.currentMediaItem?.mediaId
        val playerIndex = if (isWindowed) engine.getCurrentAbsoluteIndex() else player.currentMediaItemIndex
        val safeRepeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ONE,
            Player.REPEAT_MODE_ALL -> player.repeatMode
            else -> Player.REPEAT_MODE_OFF
        }

        return RawPlayerSnapshotState(
            cachedItems = cached,
            mediaItemsToBuild = mediaItemsToBuild,
            currentMediaId = currentMediaId,
            playerIndex = playerIndex,
            currentPositionMs = if (RadioStationMedia.isStation(currentMediaId)) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
            playWhenReady = playWhenReadyOverride ?: player.playWhenReady,
            repeatMode = safeRepeatMode,
            shuffleEnabled = isManualShuffleEnabled,
        )
    }

    private fun capturePlaybackSnapshotFromPlayer(
        playWhenReadyOverride: Boolean? = null
    ): PlaybackQueueSnapshot? {
        val player = engine.masterPlayer
        // A crossfade prepares the incoming player with only a window of the queue. If we
        // persist while that player is master, its timeline is not the queue; persisting it
        // would shrink the restored queue to the window. Use the engine's full queue instead.
        val isWindowed = engine.isUsingWindowedQueue()
        val fullQueue = if (isWindowed) engine.getFullQueue() else null
        val mediaItemCount = fullQueue?.size ?: player.mediaItemCount
        if (mediaItemCount <= 0) {
            return null
        }

        val snapshotItems = playbackSnapshotItemCache.getOrBuild {
            buildPlaybackSnapshotItems(mediaItemCount) { index ->
                fullQueue?.get(index) ?: player.getMediaItemAt(index)
            }
        }

        if (snapshotItems.isEmpty()) {
            return null
        }

        val currentMediaId = player.currentMediaItem?.mediaId
        // player.currentMediaItemIndex is window-relative while a crossfade window is in
        // place, so only trust it when the timeline really is the whole queue.
        val playerIndex = if (isWindowed) engine.getCurrentAbsoluteIndex() else player.currentMediaItemIndex
        val safeCurrentIndex = when {
            playerIndex in snapshotItems.indices &&
                (currentMediaId == null || snapshotItems[playerIndex].mediaId == currentMediaId) -> playerIndex
            currentMediaId != null -> snapshotItems.indexOfFirst { it.mediaId == currentMediaId }
                .takeIf { it >= 0 }
                ?: playerIndex.takeIf { it in snapshotItems.indices }
                ?: 0
            playerIndex in snapshotItems.indices -> playerIndex
            else -> 0
        }

        val safeRepeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF,
            Player.REPEAT_MODE_ONE,
            Player.REPEAT_MODE_ALL -> player.repeatMode
            else -> Player.REPEAT_MODE_OFF
        }

        return PlaybackQueueSnapshot(
            items = snapshotItems,
            currentMediaId = currentMediaId,
            currentIndex = safeCurrentIndex,
            // A live stream has no position to come back to.
            currentPositionMs = if (RadioStationMedia.isStation(currentMediaId)) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
            playWhenReady = playWhenReadyOverride ?: player.playWhenReady,
            repeatMode = safeRepeatMode,
            shuffleEnabled = isManualShuffleEnabled,
        )
    }

    private fun buildPlaybackSnapshotItems(
        mediaItemCount: Int,
        mediaItemAt: (Int) -> MediaItem,
    ): List<PlaybackQueueItemSnapshot> {
        val snapshotItems = ArrayList<PlaybackQueueItemSnapshot>(mediaItemCount)
        for (index in 0 until mediaItemCount) {
            val mediaItem = mediaItemAt(index)
            val metadata = mediaItem.mediaMetadata
            val playerUri = mediaItem.localConfiguration?.uri?.toString()
            val originalContentUri = metadata.extras
                ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
            // Persist the provider URI for cloud items. Proxy ports die with the process and an
            // app-private offline file can be removed while this item remains in the queue.
            val uri = selectCanonicalCloudPlaybackUri(playerUri, originalContentUri)
            if (mediaItem.mediaId.isBlank() || uri.isNullOrBlank()) continue

            snapshotItems += PlaybackQueueItemSnapshot(
                mediaId = mediaItem.mediaId,
                uri = uri,
                title = metadata.title?.toString(),
                artist = metadata.artist?.toString(),
                albumTitle = metadata.albumTitle?.toString(),
                artworkUri = resolveStoredArtworkUriString(metadata),
                durationMs = metadata.extras
                    ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
                    ?.takeIf { it > 0L },
                playlistId = MediaItemBuilder.playlistIdOf(mediaItem),
            )
        }
        return snapshotItems
    }

    private suspend fun restorePlaybackQueueSnapshotIfNeeded() {
        val alreadyHasQueue = withContext(Dispatchers.Main.immediate) {
            engine.masterPlayer.mediaItemCount > 0
        }
        if (alreadyHasQueue) return

        val snapshot = runCatching {
            userPreferencesRepository.getPlaybackQueueSnapshotOnce()
        }.getOrNull() ?: return

        if (snapshot.items.isEmpty()) {
            return
        }

        val allowBackgroundPlayback = runCatching {
            userPreferencesRepository.keepPlayingInBackgroundFlow.first()
        }.getOrDefault(keepPlayingInBackground)
        val shouldRestorePlaying = snapshot.playWhenReady && allowBackgroundPlayback

        val restoredItems = withContext(Dispatchers.Default) { restorableSnapshotItems(snapshot) }
        if (restoredItems.isEmpty()) {
            userPreferencesRepository.setPlaybackQueueSnapshot(null)
            return
        }

        val resolvedIndex = snapshotStartIndex(snapshot, restoredItems)

        val preparedItems = restoredItems.toMutableList()
        preparedItems.getOrNull(resolvedIndex)?.let { currentItem ->
            val resolvedCurrentItem = runCatching { engine.resolveMediaItem(currentItem) }.getOrNull()
            if (resolvedCurrentItem != null && resolvedCurrentItem != currentItem) {
                preparedItems[resolvedIndex] = resolvedCurrentItem
            }
        }

        var restoreFailed = false
        withContext(Dispatchers.Main.immediate) {
            val player = engine.masterPlayer
            if (player.mediaItemCount > 0) {
                return@withContext
            }

            val safeRepeatMode = when (snapshot.repeatMode) {
                Player.REPEAT_MODE_OFF,
                Player.REPEAT_MODE_ONE,
                Player.REPEAT_MODE_ALL -> snapshot.repeatMode
                else -> Player.REPEAT_MODE_OFF
            }

            isRestoringPlaybackSnapshot = true
            try {
                player.setMediaItems(
                    preparedItems,
                    resolvedIndex,
                    snapshot.currentPositionMs.coerceAtLeast(0L)
                )
                if (shouldRestorePlaying || preparedItems.size <= PAUSED_RESTORE_PREPARE_QUEUE_LIMIT) {
                    player.prepare()
                }
                player.repeatMode = safeRepeatMode
                player.shuffleModeEnabled = false
                isManualShuffleEnabled = snapshot.shuffleEnabled
                if (shouldRestorePlaying) {
                    player.playWhenReady = true
                } else {
                    player.playWhenReady = false
                }
            } catch (e: Exception) {
                // A saved queue must never keep the service from starting; it is dropped instead.
                Timber.tag(TAG).e(e, "Could not restore the saved queue; discarding it")
                player.clearMediaItems()
                restoreFailed = true
            } finally {
                isRestoringPlaybackSnapshot = false
            }
        }
        if (restoreFailed) {
            userPreferencesRepository.setPlaybackQueueSnapshot(null)
            return
        }

        Timber.tag(TAG).i(
            "Restored playback snapshot: items=%d index=%d playWhenReady=%s",
            restoredItems.size,
            snapshot.currentIndex,
            shouldRestorePlaying
        )
    }

    private fun snapshotStartIndex(snapshot: PlaybackQueueSnapshot, restoredItems: List<MediaItem>): Int {
        // Items that could not be restored shift the saved index; the saved id finds the song again.
        val currentId = snapshot.currentMediaId?.takeIf { it.isNotBlank() }
        if (currentId == null || restoredItems.getOrNull(snapshot.currentIndex)?.mediaId == currentId) {
            return snapshot.currentIndex.takeIf { it in restoredItems.indices } ?: 0
        }
        return restoredItems.indexOfFirst { it.mediaId == currentId }.takeIf { it >= 0 }
            ?: snapshot.currentIndex.takeIf { it in restoredItems.indices }
            ?: 0
    }

    /**
     * The saved queue as media items this build can play. An item whose source this build cannot
     * prepare (for example an HLS radio stream in a build without the HLS module) is skipped, so a
     * queue saved by another build never stops playback from starting.
     */
    private suspend fun restorableSnapshotItems(snapshot: PlaybackQueueSnapshot): List<MediaItem> {
        val radioStations = knownRadioStationsFor(snapshot)
        val items = snapshot.items.mapNotNull { buildMediaItemFromSnapshot(it, radioStations) }
        val playable = items.filter(::canPrepare)
        if (playable.size != items.size) {
            Timber.tag(TAG).w("Skipped %d saved queue items this build cannot play", items.size - playable.size)
        }
        return playable
    }

    /** Stream types the player can build a source for; progressive is always among them. */
    private val preparableContentTypes: Set<Int> by lazy {
        DefaultMediaSourceFactory(this).supportedTypes.toSet()
    }

    private fun canPrepare(item: MediaItem): Boolean {
        val configuration = item.localConfiguration ?: return false
        return Util.inferContentTypeForUriAndMimeType(configuration.uri, configuration.mimeType) in
            preparableContentTypes
    }

    /** Returns the already-restored live player queue if [playbackRestoreJob] populated it. */
    private suspend fun buildLivePlaybackResumption(): MediaSession.MediaItemsWithStartPosition? =
        withContext(Dispatchers.Main.immediate) {
            val player = engine.masterPlayer
            val count = player.mediaItemCount
            if (count <= 0) return@withContext null
            val items = ArrayList<MediaItem>(count)
            for (index in 0 until count) {
                items.add(player.getMediaItemAt(index))
            }
            val startIndex = player.currentMediaItemIndex.coerceIn(0, count - 1)
            MediaSession.MediaItemsWithStartPosition(
                items,
                startIndex,
                player.currentPosition.coerceAtLeast(0L)
            )
        }

    /** The saved queue, for system media resumption and Play on a stopped session. */
    private suspend fun buildPlaybackResumption(): MediaSession.MediaItemsWithStartPosition? {
        val snapshot = runCatching {
            userPreferencesRepository.getPlaybackQueueSnapshotOnce()
        }.getOrNull() ?: return null
        val restoredItems = restorableSnapshotItems(snapshot)
        if (restoredItems.isEmpty()) return null
        val startIndex = snapshotStartIndex(snapshot, restoredItems)
        val preparedItems = restoredItems.toMutableList()
        preparedItems.getOrNull(startIndex)?.let { currentItem ->
            val resolvedCurrentItem = runCatching { engine.resolveMediaItem(currentItem) }.getOrNull()
            if (resolvedCurrentItem != null && resolvedCurrentItem != currentItem) {
                preparedItems[startIndex] = resolvedCurrentItem
            }
        }
        return MediaSession.MediaItemsWithStartPosition(
            preparedItems,
            startIndex,
            snapshot.currentPositionMs.coerceAtLeast(0L)
        )
    }

    /** Saved stations by uuid when the snapshot holds any, to rebuild them with their stream type. */
    private suspend fun knownRadioStationsFor(snapshot: PlaybackQueueSnapshot): Map<String, RadioStation> {
        if (snapshot.items.none { RadioStationMedia.isStation(it.mediaId) }) return emptyMap()
        return runCatching { radioLibraryStore.knownStations() }.getOrDefault(emptyMap())
    }

    private fun buildMediaItemFromSnapshot(
        snapshotItem: PlaybackQueueItemSnapshot,
        radioStations: Map<String, RadioStation>,
    ): MediaItem? {
        if (snapshotItem.mediaId.isBlank() || snapshotItem.uri.isBlank()) {
            return null
        }
        // A station comes back as the station (name, stream type), not the last song it announced.
        RadioStationMedia.stationUuid(snapshotItem.mediaId)
            ?.let(radioStations::get)
            ?.let { station -> return MediaItemBuilder.build(RadioStationMedia.toSong(station)) }

        val metadataBuilder = MediaMetadata.Builder()
        snapshotItem.title?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setTitle(it) }
        snapshotItem.artist?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setArtist(it) }
        snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let { metadataBuilder.setAlbumTitle(it) }
        val restoredArtworkUri = MediaItemBuilder.externalControllerArtworkUri(
            context = this,
            rawArtworkUri = snapshotItem.artworkUri
        )
        restoredArtworkUri?.let { metadataBuilder.setArtworkUri(it) }

        val extras = Bundle().apply {
            putBoolean(
                MediaItemBuilder.EXTERNAL_EXTRA_FLAG,
                snapshotItem.mediaId.startsWith("external:")
            )
            putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, snapshotItem.uri)
            snapshotItem.albumTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM, it)
            }
            (restoredArtworkUri?.toString() ?: snapshotItem.artworkUri)
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    putString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART, it)
                }
            snapshotItem.durationMs?.takeIf { it > 0L }?.let {
                putLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, it)
            }
            snapshotItem.playlistId?.takeIf { it.isNotBlank() }?.let {
                putString(MediaItemBuilder.EXTRA_PLAYLIST_ID, it)
            }
        }
        metadataBuilder.setExtras(extras)

        return MediaItem.Builder()
            .setMediaId(snapshotItem.mediaId)
            .setUri(MediaItemBuilder.playbackUri(snapshotItem.uri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun getOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            setPackage(packageName)
            action = "com.pixel.player.action.OPEN_PLAYER"
            addCategory(Intent.CATEGORY_DEFAULT)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("ACTION_SHOW_PLAYER", true)
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private var debouncedWidgetUpdateJob: Job? = null
    private var followUpMediaSessionUiRefreshJob: Job? = null
    private var mediaSessionButtonRefreshJob: Job? = null
    private var lastAppliedMediaButtonSignature: String? = null
    private val widgetStateDebounceMs = 300L

    private fun requestWidgetFullUpdate(force: Boolean = false) {
        debouncedWidgetUpdateJob?.cancel()
        debouncedWidgetUpdateJob = serviceScope.launch {
            val debounceMs = if (force) {
                FORCED_WIDGET_STATE_DEBOUNCE_MS
            } else {
                widgetStateDebounceMs
            }
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            processWidgetUpdateInternal()
        }
    }

    private var lastWidgetPlayerInfo: PlayerInfo? = null

    private fun shouldUpdateWidget(old: PlayerInfo, new: PlayerInfo): Boolean {
        if (old.songTitle != new.songTitle) return true
        if (old.artistName != new.artistName) return true
        if (old.isPlaying != new.isPlaying) return true
        if (old.albumArtUri != new.albumArtUri) return true
        if ((old.albumArtBitmapData == null) != (new.albumArtBitmapData == null)) return true
        if (old.isFavorite != new.isFavorite) return true
        if (old.queue != new.queue) return true
        if (old.themeColors != new.themeColors) return true
        if (old.isShuffleEnabled != new.isShuffleEnabled) return true
        if (old.repeatMode != new.repeatMode) return true
        if (old.totalDurationMs != new.totalDurationMs) return true

        val drift = kotlin.math.abs(old.currentPositionMs - new.currentPositionMs)
        return drift > 3000L
    }

    private suspend fun processWidgetUpdateInternal() {
        val activeWidgets = runCatching {
            withContext(Dispatchers.IO) { PlayerInfoWidgets.activeWidgets(applicationContext) }
        }.getOrElse { error ->
            Timber.tag(TAG).e(error, "Error querying active Glance widgets")
            return
        }
        if (activeWidgets.isEmpty) {
            return
        }

        val playerInfo = buildPlayerInfo()
        val oldInfo = lastWidgetPlayerInfo

        val shouldUpdateWidgets = oldInfo == null || shouldUpdateWidget(oldInfo, playerInfo)
        if (shouldUpdateWidgets) {
            lastWidgetPlayerInfo = playerInfo
            updateGlanceWidgets(playerInfo, activeWidgets)
        }
    }

    private suspend fun buildPlayerInfo(): PlayerInfo {
        val player = engine.masterPlayer
        var currentItem: MediaItem? = null
        var isPlaying = false
        var repeatMode = Player.REPEAT_MODE_OFF
        var currentPosition = 0L
        var totalDuration = 0L
        var snapshotTimeline: Timeline = Timeline.EMPTY
        var snapshotNextWindowIndex = C.INDEX_UNSET
        var snapshotShuffleModeEnabled = false
        withContext(Dispatchers.Main) {
            currentItem = player.currentMediaItem
            isPlaying = player.isPlaying
            repeatMode = player.repeatMode
            currentPosition = player.currentPosition
            totalDuration = player.duration.coerceAtLeast(0)
            snapshotTimeline = player.currentTimeline
            snapshotNextWindowIndex = player.nextMediaItemIndex
            snapshotShuffleModeEnabled = player.shuffleModeEnabled
        }

        var shuffleEnabled = isManualShuffleEnabled

        var title = currentItem?.mediaMetadata?.title?.toString().orEmpty()
        var artist = currentItem?.mediaMetadata?.artist?.toString().orEmpty()
        var mediaId = currentItem?.mediaId
        var artworkUri = resolveWidgetArtworkUriCandidates(currentItem?.mediaMetadata).firstOrNull()
        var artworkData = currentItem?.mediaMetadata?.artworkData

        val artworkCandidates = resolveWidgetArtworkUriCandidates(
            metadata = currentItem?.mediaMetadata,
            preferredArtworkUri = artworkUri,
        )
        val (artBytes, artUriString) = getAlbumArtForWidget(
            mediaId = mediaId,
            embeddedArt = artworkData,
            artUris = artworkCandidates,
        )

        val (playerTheme, paletteStyle, colorAccuracyLevel) = withContext(Dispatchers.IO) {
            Triple(
                themePreferencesRepository.playerThemePreferenceFlow.first(),
                AlbumArtPaletteStyle.fromStorageKey(themePreferencesRepository.albumArtPaletteStyleFlow.first().storageKey),
                AlbumArtColorAccuracy.clamp(themePreferencesRepository.albumArtColorAccuracyFlow.first())
            )
        }

        val schemePair: ColorSchemePair? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && playerTheme == ThemePreference.DYNAMIC ->
                ColorSchemePair(
                    light = dynamicLightColorScheme(applicationContext),
                    dark = dynamicDarkColorScheme(applicationContext)
                )
            artUriString != null ->
                if (
                    artUriString == cachedSchemeArtUri &&
                    paletteStyle == cachedSchemePaletteStyle &&
                    colorAccuracyLevel == cachedSchemeColorAccuracy
                ) {
                    cachedColorSchemePair
                } else {
                    colorSchemeProcessor.getOrGenerateColorScheme(
                        albumArtUri = artUriString,
                        paletteStyle = paletteStyle,
                        colorAccuracyLevel = colorAccuracyLevel
                    ).also {
                        cachedSchemeArtUri = artUriString
                        cachedSchemePaletteStyle = paletteStyle
                        cachedSchemeColorAccuracy = colorAccuracyLevel
                        cachedColorSchemePair = it
                    }
                }
            else -> null
        }

        val widgetColors = schemePair?.let {
            WidgetThemeColors(
                lightSurfaceContainer = it.light.surfaceContainer.toArgb(),
                lightSurfaceContainerLowest = it.light.surfaceContainerLowest.toArgb(),
                lightSurfaceContainerLow = it.light.surfaceContainerLow.toArgb(),
                lightSurfaceContainerHigh = it.light.surfaceContainerHigh.toArgb(),
                lightSurfaceContainerHighest = it.light.surfaceContainerHighest.toArgb(),
                lightTitle = it.light.onSurface.toArgb(),
                lightArtist = it.light.onSurfaceVariant.toArgb(),
                lightPlayPauseBackground = it.light.primary.toArgb(),
                lightPlayPauseIcon = it.light.onPrimary.toArgb(),
                lightPrevNextBackground = it.light.onPrimary.toArgb(),
                lightPrevNextIcon = it.light.primary.toArgb(),
                
                darkSurfaceContainer = it.dark.surfaceContainer.toArgb(),
                darkSurfaceContainerLowest = it.dark.surfaceContainerLowest.toArgb(),
                darkSurfaceContainerLow = it.dark.surfaceContainerLow.toArgb(),
                darkSurfaceContainerHigh = it.dark.surfaceContainerHigh.toArgb(),
                darkSurfaceContainerHighest = it.dark.surfaceContainerHighest.toArgb(),
                darkTitle = it.dark.onSurface.toArgb(),
                darkArtist = it.dark.onSurfaceVariant.toArgb(),
                darkPlayPauseBackground = it.dark.primary.toArgb(),
                darkPlayPauseIcon = it.dark.onPrimary.toArgb(),
                darkPrevNextBackground = it.dark.onPrimary.toArgb(),
                darkPrevNextIcon = it.dark.primary.toArgb()
            )
        }
        val isFavorite = isSongFavorite(mediaId)
        val queueItems = mutableListOf<com.lostf1sh.pixelplayeross.data.model.QueueItem>()
        // Follow the player's actual navigation order so shuffle and repeat-all previews match.
        if (!snapshotTimeline.isEmpty) {
            val window = Timeline.Window()
            val previewIndices = widgetQueuePreviewIndices(
                firstIndex = snapshotNextWindowIndex,
                limit = 4,
                nextIndex = { currentIndex ->
                    if (currentIndex !in 0 until snapshotTimeline.windowCount) {
                        C.INDEX_UNSET
                    } else {
                        snapshotTimeline.getNextWindowIndex(
                            currentIndex,
                            repeatMode,
                            snapshotShuffleModeEnabled,
                        )
                    }
                },
            )

            for (index in previewIndices) {
                if (index !in 0 until snapshotTimeline.windowCount) continue
                snapshotTimeline.getWindow(index, window)
                val mediaItem = window.mediaItem
                val metadataTitle = mediaItem.mediaMetadata.title?.toString()?.trim().orEmpty()
                val metadataArtist = mediaItem.mediaMetadata.artist?.toString()?.trim().orEmpty()
                val initialQueueArtworkUri = resolveWidgetArtworkUriCandidates(mediaItem.mediaMetadata)
                    .firstOrNull()
                val isProviderArtwork = initialQueueArtworkUri?.scheme?.lowercase() == "content" &&
                    initialQueueArtworkUri.authority == "$packageName.provider"
                val needsRepositoryFallback = metadataTitle.isBlank() ||
                    metadataArtist.isBlank() ||
                    initialQueueArtworkUri == null ||
                    isProviderArtwork
                val repositorySong = if (needsRepositoryFallback) {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            musicRepository.getSong(mediaItem.mediaId).first()
                        }
                    }.getOrNull()
                } else {
                    null
                }
                val queueArtworkUri = when {
                    initialQueueArtworkUri == null -> repositoryArtworkUri(repositorySong)
                    isProviderArtwork -> repositoryArtworkUri(repositorySong) ?: initialQueueArtworkUri
                    else -> initialQueueArtworkUri
                }

                mediaItem.toWidgetQueueItem(
                    fallbackTitle = repositorySong?.title
                        .orEmpty()
                        .ifBlank { getString(R.string.unknown_song_title) },
                    fallbackArtist = repositorySong?.displayArtist.orEmpty(),
                    fallbackArtworkUri = queueArtworkUri?.toString(),
                )?.let(queueItems::add)
            }
        }

        return PlayerInfo(
            songTitle = title,
            artistName = artist,
            isPlaying = isPlaying,
            albumArtUri = artUriString,
            albumArtBitmapData = artBytes,
            currentPositionMs = currentPosition,
            totalDurationMs = totalDuration,
            isFavorite = isFavorite,
            queue = queueItems,
            themeColors = widgetColors,
            isShuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
        )
    }

    private var cachedSchemeArtUri: String? = null
    private var cachedSchemePaletteStyle: AlbumArtPaletteStyle? = null
    private var cachedSchemeColorAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var cachedColorSchemePair: ColorSchemePair? = null
    private var cachedWidgetArtSourceKey: String? = null
    private var cachedWidgetArtResolvedUri: String? = null
    private var cachedWidgetArtBytes: ByteArray? = null
    private var cachedWidgetArtLoadFailureKey: String? = null
    private var cachedWidgetArtLoadFailureAtMs: Long = 0L

    private suspend fun getAlbumArtForWidget(
        mediaId: String?,
        embeddedArt: ByteArray?,
        artUris: List<Uri>,
    ): Pair<ByteArray?, String?> = withContext(Dispatchers.IO) {
        val sanitizedFromEmbedded = embeddedArt?.takeIf { it.isNotEmpty() }?.let { bytes ->
            runCatching {
                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                    data = bytes,
                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                )
            }.getOrNull()
        }
        val candidateUriStrings = LinkedHashSet<String>().apply {
            artUris.forEach { candidate ->
                candidate.toString()
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }.toList()
        val preferredUriString = candidateUriStrings.firstOrNull()
        val sourceKey = buildWidgetArtworkSourceKey(
            mediaId = mediaId,
            candidateUriStrings = candidateUriStrings,
        )

        if (sanitizedFromEmbedded != null) {
            cachedWidgetArtSourceKey = sourceKey
            cachedWidgetArtResolvedUri = preferredUriString
            cachedWidgetArtBytes = sanitizedFromEmbedded
            cachedWidgetArtLoadFailureKey = null
            cachedWidgetArtLoadFailureAtMs = 0L
            return@withContext sanitizedFromEmbedded to preferredUriString
        }

        if (sourceKey != null && sourceKey == cachedWidgetArtSourceKey && cachedWidgetArtBytes != null) {
            return@withContext cachedWidgetArtBytes to (cachedWidgetArtResolvedUri ?: preferredUriString)
        }
        if (sourceKey != null && sourceKey == cachedWidgetArtLoadFailureKey) {
            val failureAgeMs = SystemClock.elapsedRealtime() - cachedWidgetArtLoadFailureAtMs
            if (failureAgeMs < WIDGET_ART_FAILURE_RETRY_MS) {
                return@withContext null to preferredUriString
            }
        }

        val repositoryArtUriString = if (mediaId.isNullOrBlank()) {
            null
        } else {
            resolveRepositoryArtworkUri(mediaId)?.toString()
        }
        val resolvedUriStrings = LinkedHashSet<String>().apply {
            addAll(candidateUriStrings)
            repositoryArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let(::add)
        }

        for (candidateUriString in resolvedUriStrings) {
            val candidateUri = parseArtworkUriString(candidateUriString) ?: continue
            val loadedBytes = loadArtworkBytesForWidget(candidateUri)
            if (loadedBytes != null) {
                cachedWidgetArtSourceKey = sourceKey
                cachedWidgetArtResolvedUri = candidateUriString
                cachedWidgetArtBytes = loadedBytes
                cachedWidgetArtLoadFailureKey = null
                cachedWidgetArtLoadFailureAtMs = 0L
                return@withContext loadedBytes to candidateUriString
            }
        }

        cachedWidgetArtLoadFailureKey = sourceKey
        cachedWidgetArtLoadFailureAtMs = SystemClock.elapsedRealtime()
        return@withContext null to (repositoryArtUriString ?: preferredUriString)
    }

    private fun resolveStoredArtworkUriString(metadata: MediaMetadata?): String? {
        metadata ?: return null
        return metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.artworkUri
                ?.toString()
                ?.takeIf { it.isNotBlank() }
    }

    private fun resolveWidgetArtworkUriCandidates(
        metadata: MediaMetadata?,
        preferredArtworkUri: Uri? = null,
    ): List<Uri> {
        val candidates = LinkedHashSet<String>()
        preferredArtworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        resolveStoredArtworkUriString(metadata)?.let(candidates::add)
        metadata?.artworkUri
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(candidates::add)
        return candidates.mapNotNull(::parseArtworkUriString)
    }

    private fun parseArtworkUriString(rawArtworkUri: String?): Uri? {
        if (rawArtworkUri.isNullOrBlank()) {
            return null
        }

        return MediaItemBuilder.artworkUri(rawArtworkUri)
            ?: if (rawArtworkUri.startsWith("/")) {
                Uri.fromFile(java.io.File(rawArtworkUri))
            } else {
                runCatching { rawArtworkUri.toUri() }.getOrNull()
            }
    }

    private fun buildWidgetArtworkSourceKey(
        mediaId: String?,
        candidateUriStrings: List<String>,
    ): String? {
        val normalizedMediaId = mediaId?.takeIf { it.isNotBlank() }
        if (normalizedMediaId == null && candidateUriStrings.isEmpty()) {
            return null
        }
        return buildString {
            normalizedMediaId?.let {
                append("mediaId=")
                append(it)
            }
            if (candidateUriStrings.isNotEmpty()) {
                if (isNotEmpty()) append('|')
                append(candidateUriStrings.joinToString(separator = ","))
            }
        }
    }

    private fun resolveArtworkUri(metadata: MediaMetadata?): Uri? {
        metadata ?: return null
        metadata.artworkUri?.let { return it }
        val extrasUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return parseArtworkUriString(extrasUri)
    }

    private suspend fun resolveRepositoryArtworkUri(mediaId: String?): Uri? {
        val songId = mediaId?.takeIf { it.isNotBlank() } ?: return null
        val song = withContext(Dispatchers.IO) {
            musicRepository.getSong(songId).first()
        }
        return repositoryArtworkUri(song)
    }

    private fun repositoryArtworkUri(song: Song?): Uri? {
        song ?: return null
        return MediaItemBuilder.artworkUri(song.albumArtUriString)
            ?: song.albumArtUriString
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    if (raw.startsWith("/")) Uri.fromFile(java.io.File(raw))
                    else runCatching { Uri.parse(raw) }.getOrNull()
                }
    }

    public suspend fun loadArtworkBytesForWidget(uri: Uri): ByteArray? {
        val uriString = uri.toString()
        val scheme = uri.scheme?.lowercase()
        val isLocalArtworkUri = com.lostf1sh.pixelplayeross.utils.LocalArtworkUri.isLocalArtworkUri(uriString)
        return when {
            isLocalArtworkUri || scheme == "content" || scheme == "file" || scheme == "android.resource" -> {
                runCatching {
                    AlbumArtUtils.openArtworkInputStream(applicationContext, uri)?.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Widget artwork read failed for local uri=%s", uri)
                    null
                }
            }
            scheme == "http" || scheme == "https" -> {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(uriString).openConnection() as? HttpURLConnection)
                        ?: return null
                    connection.connectTimeout = 4_000
                    connection.readTimeout = 6_000
                    connection.instanceFollowRedirects = true
                    connection.doInput = true
                    connection.inputStream.use { input ->
                        readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
                            ?.let { bytes ->
                                ArtworkTransportSanitizer.sanitizeEncodedBytes(
                                    data = bytes,
                                    config = ArtworkTransportSanitizer.WIDGET_CONFIG,
                                )
                            }
                    }
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Widget artwork read failed for remote uri=%s", uri)
                    null
                } finally {
                    connection?.disconnect()
                }
            }
            else -> loadArtworkBytesViaCoil(applicationContext, uri)
        }
    }

    private fun readBytesCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream(DEFAULT_STREAM_BUFFER_SIZE * 4)
        val buffer = ByteArray(DEFAULT_STREAM_BUFFER_SIZE)
        var totalRead = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalRead += read
            if (totalRead > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    private suspend fun updateGlanceWidgets(
        playerInfo: PlayerInfo,
        activeWidgets: PlayerInfoWidgets.ActiveWidgets
    ) = withContext(Dispatchers.IO) {
        try {
            val updated = PlayerInfoWidgets.updateAll(
                applicationContext,
                playerInfo.toWidgetTransportState(),
                activeWidgets
            )
            if (updated > 0) {
                Timber.tag(TAG).d("Widgets updated: %s (%d widgets)", playerInfo.songTitle, updated)
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Error updating the widget")
        }
    }

    private fun PlayerInfo.toWidgetTransportState(): PlayerInfo {
        return copy(
            lyrics = null,
            isLoadingLyrics = false,
            queue = queue.take(WIDGET_QUEUE_PREVIEW_LIMIT),
        )
    }

    fun isSongFavorite(songId: String?): Boolean {
        return songId != null && favoriteSongIds.contains(songId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val hasPlaybackIntent = session.player.hasForegroundPlaybackIntent()
        // A paused update would make Media3 leave the foreground an auto play, cold widget action
        // or media button still waits in; finishAutoPlayForeground() /
        // finishPendingPlaybackForeground() settle it.
        if ((autoPlayHoldsForeground || pendingPlaybackHoldsForeground) && !hasPlaybackIntent) return

        val shouldStartInForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startInForegroundRequired || hasPlaybackIntent
        } else {
            startInForegroundRequired
        }

        try {
            super.onUpdateNotification(session, shouldStartInForeground)
            if (session.player.mediaItemCount > 0) {
                clearTemporaryForegroundNotification()
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "onUpdateNotification suppressed: ${e.message}")
        }
    }

    override fun startForegroundService(serviceIntent: Intent?): ComponentName? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                super.startForegroundService(serviceIntent)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService not allowed; ignoring redundant self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            } catch (e: BackgroundServiceStartNotAllowedException) {
                Timber.tag(TAG).w(
                    e,
                    "startForegroundService blocked (app in background); ignoring self-start request"
                )
                serviceIntent?.component ?: ComponentName(this, javaClass)
            }
        }
        return super.startForegroundService(serviceIntent)
    }

    private fun refreshMediaSessionUi(session: MediaSession, force: Boolean = false) {
        val pendingSignature = buildMediaButtonPreferencesSignature(session)
        if (!force && pendingSignature == lastAppliedMediaButtonSignature) {
            return
        }

        mediaSessionButtonRefreshJob?.cancel()
        mediaSessionButtonRefreshJob = serviceScope.launch {
            if (!force) {
                delay(MEDIA_SESSION_BUTTON_DEBOUNCE_MS)
            }
            if (mediaSession !== session) {
                return@launch
            }

            val latestSignature = buildMediaButtonPreferencesSignature(session)
            if (latestSignature == lastAppliedMediaButtonSignature) {
                return@launch
            }

            val buttons = buildMediaButtonPreferences(session)
            session.setMediaButtonPreferences(buttons)
            lastAppliedMediaButtonSignature = latestSignature
        }
    }

    private fun closeNotificationPlayer() {
        stopPlaybackAndUnload(
            reason = "notification_close_button",
            preservePlaybackSnapshot = false
        )
    }

    private fun stopPlaybackAndUnload(
        reason: String,
        preservePlaybackSnapshot: Boolean = true,
    ) {
        Timber.tag(TAG).d(
            "Stopping playback and unloading service. reason=%s",
            reason
        )
        isPlaybackUnloadInProgress = true
        followUpMediaSessionUiRefreshJob?.cancel()
        mediaSessionButtonRefreshJob?.cancel()
        debouncedWidgetUpdateJob?.cancel()
        playbackSnapshotPersistJob?.cancel()

        // Closing during a crossfade must silence both engine players, not just the one
        // the session presents. Cancel before reading the session player: when the incoming
        // player was presented, cancelling republishes the master, which is the player the
        // stop and clear below must reach. The raw-master fallback has no wrapper to do it.
        engine.cancelTransitionOnPauseOrStop()

        val sessionToRelease = mediaSession
        val player = sessionToRelease?.player ?: engine.masterPlayer

        clearHeadsetReconnectResume()
        sleepTimerController.cancelTimer()
        sleepTimerController.stopCountedPlay(restoreRepeatMode = false)

        if (preservePlaybackSnapshot) {
            persistPlaybackSnapshotOnUnload()
        } else {
            clearPlaybackSnapshotOnUnload()
        }

        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()

        requestWidgetFullUpdate(force = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        clearTemporaryForegroundNotification()

        stopSelf()
    }

    private fun persistPlaybackSnapshotOnUnload() {
        val snapshot = capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
        writePlaybackSnapshotOnUnload(snapshot)
    }

    private fun clearPlaybackSnapshotOnUnload() {
        writePlaybackSnapshotOnUnload(null)
    }

    private fun writePlaybackSnapshotOnUnload(snapshot: PlaybackQueueSnapshot?) {
        playbackSnapshotUnloadWriteJob?.cancel()
        playbackSnapshotUnloadWriteJob = appScope.launch {
            runCatching {
                userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
            }.onFailure { e ->
                Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
            }
        }
    }

    /**
     * A debounced snapshot persist that is still pending at [onDestroy] would be
     * silently cancelled, leaving a stale "playing" snapshot behind — reopening the
     * app would then fake-resume playback that the system already tore down. Flush
     * it now, forced to a paused state, so the next restore comes back paused at
     * the correct position.
     */
    private fun flushPendingPlaybackSnapshotOnDestroy() {
        if (isPlaybackUnloadInProgress || isRestoringPlaybackSnapshot) return
        if (playbackSnapshotPersistJob?.isActive != true) return
        playbackSnapshotPersistJob?.cancel()
        val snapshot = capturePlaybackSnapshotFromPlayer(playWhenReadyOverride = false)
            ?: return
        writePlaybackSnapshotOnUnload(snapshot)
    }

    private fun refreshMediaSessionUiWithFollowUp(
        session: MediaSession,
        delayMs: Long = 250L
    ) {
        refreshMediaSessionUi(session, force = true)
        followUpMediaSessionUiRefreshJob?.cancel()
        followUpMediaSessionUiRefreshJob = serviceScope.launch {
            delay(delayMs)
            if (mediaSession === session) {
                refreshMediaSessionUi(session)
            }
        }
    }

    private fun updateManualShuffleState(
        session: MediaSession,
        enabled: Boolean,
        broadcast: Boolean
    ) {
        val changed = isManualShuffleEnabled != enabled
        isManualShuffleEnabled = enabled
        session.player.shuffleModeEnabled = enabled
        
        if (persistentShuffleEnabled) {
            serviceScope.launch {
                userPreferencesRepository.setShuffleOn(enabled)
            }
        }

        if (broadcast && changed) {
            val args = Bundle().apply {
                putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
            }
            session.broadcastCustomCommand(
                SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle.EMPTY),
                args
            )
        }
        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)
    }

    private fun setCurrentSongFavoriteState(
        session: MediaSession,
        targetFavoriteState: Boolean
    ): ListenableFuture<SessionResult> {
        val songId = session.player.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))

        val isCurrentlyFavorite = favoriteSongIds.contains(songId)
        if (isCurrentlyFavorite == targetFavoriteState) {
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        favoriteSongIds = if (targetFavoriteState) {
            favoriteSongIds + songId
        } else {
            favoriteSongIds - songId
        }

        refreshMediaSessionUi(session)
        requestWidgetFullUpdate(force = true)

        serviceScope.launch {
            Timber.tag("MusicService")
                .d("Applying favorite=$targetFavoriteState for songId: $songId")
            musicRepository.setFavoriteStatus(songId, targetFavoriteState)
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate(force = true)
        }

        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /**
     * @param exposeInternalArtwork the request comes from this app's own controller. Its items
     *   also keep their playlist tag: the rebuilt items come from the library and would
     *   otherwise drop it, turning off the playlist's transitions. Only the app itself is
     *   trusted to set it.
     */
    private suspend fun resolveMediaItemsByIds(
        requestedItems: List<MediaItem>,
        exposeInternalArtwork: Boolean = false,
    ): TrustedMediaItemsResolution {
        val songIds = requestedItems.map { it.mediaId }
        val songs = musicRepository.getSongsByIds(songIds).first()
        val songMap = songs.associateBy { it.id }

        val resolution = resolveMediaItemsWithTrustedArtworkGrants(requestedItems) { mediaId ->
            songMap[mediaId]?.let { song ->
                if (exposeInternalArtwork) {
                    MediaItemBuilder.build(song)
                } else {
                    MediaItemBuilder.buildForExternalController(this, song)
                }
            }
        }
        if (!exposeInternalArtwork) return resolution
        // One resolved item per requested item, in order.
        return resolution.copy(
            mediaItems = resolution.mediaItems.mapIndexed { index, item ->
                MediaItemBuilder.withPlaylistId(
                    item,
                    requestedItems.getOrNull(index)?.let(MediaItemBuilder::playlistIdOf)
                )
            }.toMutableList()
        )
    }

    /** A browse-tree id or a voice search ("play …"), as opposed to a plain library song id. */
    private fun isLibraryRequest(item: MediaItem): Boolean =
        AutoMediaIds.isTreeId(item.mediaId) ||
            (item.mediaId.isBlank() && item.requestMetadata.searchQuery != null)

    private suspend fun resolveLibraryQueue(item: MediaItem) =
        if (AutoMediaIds.isTreeId(item.mediaId)) {
            autoMediaBrowseTree.queueFor(item.mediaId)
        } else {
            item.requestMetadata.searchQuery?.let { query ->
                autoMediaBrowseTree.voiceQueue(AutoVoiceRequest.from(query, item.requestMetadata.extras))
            }
        }

    private fun buildQueueItems(
        songs: List<Song>,
        exposeInternalArtwork: Boolean,
        playlistId: String? = null,
    ): MutableList<MediaItem> =
        songs.mapTo(ArrayList(songs.size)) { song ->
            val item = if (exposeInternalArtwork) {
                MediaItemBuilder.build(song)
            } else {
                MediaItemBuilder.buildForExternalController(this, song)
            }
            MediaItemBuilder.withPlaylistId(item, playlistId)
        }

    private fun canBrowseLibrary(controller: MediaSession.ControllerInfo): Boolean =
        AutoLibraryAccess.canBrowseLibrary(
            context = this,
            packageName = controller.packageName,
            uid = controller.uid,
            isTrusted = controller.isTrusted,
        )

    private fun clearStaleSongPlaybackSpeedOverride(currentMediaId: String?) {
        val currentOverride = songPlaybackSpeedOverride ?: return
        if (currentOverride.first != currentMediaId) {
            songPlaybackSpeedOverride = null
            mediaSession?.let(::broadcastSongPlaybackSpeedSync)
        }
    }

    private fun buildSongPlaybackSpeedSyncArgs(): Bundle = Bundle().apply {
        songPlaybackSpeedOverride?.let { (songId, speed) ->
            putString(MusicNotificationProvider.EXTRA_SONG_ID, songId)
            putFloat(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED, speed)
        }
    }

    private fun sendSongPlaybackSpeedSync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ) {
        session.sendCustomCommand(
            controller,
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED, Bundle.EMPTY),
            buildSongPlaybackSpeedSyncArgs()
        )
    }

    private fun broadcastSongPlaybackSpeedSync(session: MediaSession) {
        val command = SessionCommand(
            MusicNotificationProvider.CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED,
            Bundle.EMPTY
        )
        val args = buildSongPlaybackSpeedSyncArgs()
        session.connectedControllers
            .filter { it.packageName == packageName }
            .forEach { controller ->
                session.sendCustomCommand(controller, command, args)
            }
    }

    private fun <T : Any> libraryAccessDenied(): ListenableFuture<LibraryResult<T>> =
        Futures.immediateFuture(LibraryResult.ofError<T>(SessionError.ERROR_PERMISSION_DENIED))

    /**
     * Resolves requested items by id. With [allowLibraryRequests], a song browsed inside a
     * folder resolves to that song alone and a browsed folder or voice request expands to its
     * songs; a request that matches nothing is dropped. Without it, items resolve by plain id only.
     */
    private suspend fun resolveRequestedItems(
        requestedItems: List<MediaItem>,
        exposeInternalArtwork: Boolean,
        allowLibraryRequests: Boolean,
    ): TrustedMediaItemsResolution {
        if (!allowLibraryRequests || requestedItems.none(::isLibraryRequest)) {
            return resolveMediaItemsByIds(requestedItems, exposeInternalArtwork)
        }
        val mediaItems = ArrayList<MediaItem>(requestedItems.size)
        val trustedArtworkGrantItems = ArrayList<MediaItem>(requestedItems.size)
        requestedItems.forEach { item ->
            val browsedSong = (AutoMediaIds.parse(item.mediaId) as? AutoNode.Track)
                ?.takeIf { it.songId != item.mediaId }
            if (browsedSong == null && isLibraryRequest(item)) {
                val queue = resolveLibraryQueue(item) ?: return@forEach
                val queueItems = buildQueueItems(
                    songs = queue.songs,
                    exposeInternalArtwork = exposeInternalArtwork,
                    playlistId = queue.playlistId
                )
                mediaItems += queueItems
                trustedArtworkGrantItems += queueItems
            } else {
                val songItem = browsedSong?.let { item.buildUpon().setMediaId(it.songId).build() } ?: item
                val resolution = resolveMediaItemsByIds(listOf(songItem), exposeInternalArtwork)
                mediaItems += resolution.mediaItems
                trustedArtworkGrantItems += resolution.trustedArtworkGrantItems
            }
        }
        return TrustedMediaItemsResolution(mediaItems, trustedArtworkGrantItems)
    }

    private fun browserKey(browser: MediaSession.ControllerInfo): String =
        "${browser.packageName}:${browser.uid}"

    /**
     * Custom session commands mutate app state, so they are limited to our own controllers
     * (in-app UI, media notification) and controllers the system marks as trusted
     * (System UI and trusted notification listeners).
     */
    private fun isPrivilegedController(controller: MediaSession.ControllerInfo): Boolean {
        return controller.packageName == packageName || controller.isTrusted
    }

    /**
     * Controllers connected before the current item changed need a fresh, narrowly scoped read
     * grant for each new artwork URI. The provider enforces these grants when opening a file.
     */
    private fun grantArtworkUriPermissionsToConnectedControllers(mediaItem: MediaItem) {
        val session = mediaSession ?: return
        val externalPackages = session.connectedControllers
            .asSequence()
            .map { it.packageName }
            .distinct()
            .filter { it.isNotBlank() && it != packageName }
            .toList()
        if (externalPackages.isEmpty()) return
        serviceScope.launch(Dispatchers.IO) {
            externalPackages.forEach { grantArtworkUriPermissions(it, listOf(mediaItem)) }
        }
    }

    private fun grantArtworkUriPermissions(
        targetPackage: String,
        mediaItems: List<MediaItem>
    ) {
        if (targetPackage.isBlank() || targetPackage == packageName) return

        val providerAuthority = "$packageName.provider"
        val artworkAuthority = "$packageName.artwork"
        val uniqueUris = LinkedHashSet<Uri>(mediaItems.size)
        mediaItems.forEach { mediaItem ->
            val storedArtworkUri = resolveStoredArtworkUriString(mediaItem.mediaMetadata)
            val artworkUri = MediaItemBuilder.externalControllerArtworkUri(
                context = this,
                rawArtworkUri = storedArtworkUri
            ) ?: resolveArtworkUri(mediaItem.mediaMetadata) ?: return@forEach
            val authority = artworkUri.authority
            if (artworkUri.scheme?.lowercase() != "content" ||
                (authority != providerAuthority && authority != artworkAuthority)
            ) {
                return@forEach
            }
            uniqueUris.add(artworkUri)
        }
        if (uniqueUris.isEmpty()) return

        val urisToGrant = ArrayList<Uri>(uniqueUris.size)
        val urisToRevoke = ArrayList<Uri>()
        synchronized(grantedArtworkUrisByPackage) {
            val granted = grantedArtworkUrisByPackage.getOrPut(targetPackage) { LinkedHashSet() }
            uniqueUris.forEach { uri ->
                if (granted.remove(uri)) {
                    // Refresh recency without issuing another AMS Binder IPC.
                    granted.add(uri)
                } else {
                    granted.add(uri)
                    urisToGrant.add(uri)
                }
            }
            while (granted.size > MAX_GRANTED_ARTWORK_URIS_PER_PACKAGE) {
                val eldest = granted.iterator().next()
                granted.remove(eldest)
                urisToRevoke.add(eldest)
            }
        }

        urisToGrant.forEach { artworkUri ->
            runCatching {
                grantUriPermission(targetPackage, artworkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onFailure { error ->
                synchronized(grantedArtworkUrisByPackage) {
                    grantedArtworkUrisByPackage[targetPackage]?.remove(artworkUri)
                }
                Timber.tag(TAG).w(
                    error,
                    "Failed to grant artwork URI permission to package=%s uri=%s",
                    targetPackage,
                    artworkUri
                )
            }
        }
        urisToRevoke.forEach { staleUri ->
            runCatching {
                revokeUriPermission(targetPackage, staleUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onFailure { error ->
                Timber.tag(TAG).v(
                    error,
                    "Failed to revoke stale artwork URI permission for package=%s uri=%s",
                    targetPackage,
                    staleUri
                )
            }
        }
    }

    private fun buildMediaButtonPreferencesSignature(session: MediaSession): String {
        val player = session.player
        return buildString {
            append(player.currentMediaItem?.mediaId.orEmpty())
            append('|')
            append(isSongFavorite(player.currentMediaItem?.mediaId))
            append('|')
            append(isManualShuffleEnabled)
            append('|')
            append(player.repeatMode)
        }
    }

    private fun buildMediaButtonPreferences(session: MediaSession): List<CommandButton> {
        val player = session.player
        val songId = player.currentMediaItem?.mediaId
        val isFavorite = isSongFavorite(songId)
        val likeButton = CommandButton.Builder(
            if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName("Like")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_LIKE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleOn = isManualShuffleEnabled
        val shuffleCommandAction = if (shuffleOn) {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF
        } else {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON
        }
        val shuffleButton = CommandButton.Builder(
            if (shuffleOn) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
        )
            .setDisplayName("Shuffle")
            .setSessionCommand(SessionCommand(shuffleCommandAction, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatButton = CommandButton.Builder(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                else -> CommandButton.ICON_REPEAT_OFF
            }
        )
            .setDisplayName("Repeat")
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.rounded_close_24)
            .setDisplayName(getString(R.string.close_notification_player))
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        return listOf(likeButton, closeButton, shuffleButton, repeatButton)
    }

    /**
     * Bridges a suspend block into a [ListenableFuture] for Media3 callback methods.
     */
    private fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        launch(Dispatchers.IO) {
            try {
                future.set(block())
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }
}
