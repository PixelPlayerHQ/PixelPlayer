package com.pixel.player.data.service

import android.app.ActivityManager
import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.MessageQueue
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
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
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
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
import com.pixel.player.PixelPlayerApplication
import com.pixel.player.MainActivity
import com.pixel.player.R
import com.pixel.player.data.automation.AutomationCommand
import com.pixel.player.data.automation.AutomationCommandRunner
import com.pixel.player.data.automation.AutomationPlaybackHost
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnostics
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.data.media.MediaControllerFactory
import com.pixel.player.data.media.MediaMapper
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.navidrome.playback.NavidromePlaybackReporter
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.model.newIdOf
import com.pixel.player.data.preferences.PlayPauseFadeDurations
import com.pixel.player.data.preferences.AutoPlaySource
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.radio.RadioNowPlaying
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.service.auto.AutoChange
import com.pixel.player.data.service.auto.AutoLibraryAccess
import com.pixel.player.data.service.auto.AutoMediaBrowseTree
import com.pixel.player.data.service.auto.AutoMediaIds
import com.pixel.player.data.service.auto.AutoNode
import com.pixel.player.data.service.auto.AutoPage
import com.pixel.player.data.service.auto.AutoSearchCache
import com.pixel.player.data.service.auto.AutoVoiceRequest
import com.pixel.player.data.service.auto.isAffectedBy
import com.pixel.player.data.service.player.AudioDecoderPolicy
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.service.player.FadingPlayer
import com.pixel.player.data.service.player.MappingPlayer
import com.pixel.player.data.service.player.ChapterPlayer
import com.pixel.player.data.service.player.CircularQueuePlayer
import com.pixel.player.data.service.player.CurrentCoverUpdater
import com.pixel.player.data.service.player.PreviousButtonPlayer
import com.pixel.player.data.service.player.SongStartMonitor
import com.pixel.player.data.service.player.TransitionController
import com.pixel.player.data.service.player.isCanonicalCloudPlaybackUri
import com.pixel.player.data.service.player.selectCanonicalCloudPlaybackUri
import com.pixel.player.data.stream.CloudAccountCleanup
import com.pixel.player.data.stream.CloudAccountRef
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.playback.youTubeFailureOf
import com.pixel.player.data.youtube.playback.youTubeFailureText
import com.pixel.player.data.worker.SongIdMoves
import com.pixel.player.data.worker.withMediaId
import com.pixel.player.data.worker.withNewId
import com.pixel.player.ui.glancewidget.LyricsWidgetUpdater
import com.pixel.player.ui.glancewidget.PlayerActions
import com.pixel.player.ui.glancewidget.PlayerInfoWidgets
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.equalizer.PlaylistEqController
import com.pixel.player.data.equalizer.ExternalAudioEffectSession
import com.pixel.player.presentation.viewmodel.ColorSchemeProcessor
import com.pixel.player.utils.AppLocaleManager
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.PlaybackSpeedUtils
import com.pixel.player.utils.QueueEntries
import com.pixel.player.utils.ShuffleQueuePlayerOps
import com.pixel.player.utils.queuedByHandNext
import com.pixel.player.utils.readQueue
import com.pixel.player.utils.shouldUseNativeShuffle
import com.pixel.player.utils.shuffledPlayOrder
import com.pixel.player.data.navidrome.playqueue.NavidromePlayQueueSync
import com.pixel.player.data.navidrome.playqueue.navidromeSongId
import com.pixel.player.data.navidrome.playqueue.navidromeSongRef
import com.pixel.player.di.AppScope
import com.pixel.player.presentation.viewmodel.ListeningStatsTracker
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.QueueOrigin
import com.pixel.player.presentation.viewmodel.QueueStateHolder
import com.pixel.player.presentation.viewmodel.originalPositions
import com.pixel.player.utils.titleLabel
import com.pixel.player.utils.withNextBehind
import kotlin.coroutines.resume
import kotlin.math.abs
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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

/** Whether music plays or is about to, so that the service stays. */
internal fun Player.hasForegroundPlaybackIntent(): Boolean =
    playWhenReady &&
        mediaItemCount > 0 &&
        playbackState != Player.STATE_IDLE &&
        playbackState != Player.STATE_ENDED

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicService : MediaLibraryService() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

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
    lateinit var playlistContentsProvider: dagger.Lazy<PlaylistContents>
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
    lateinit var replayGainManager: com.pixel.player.data.media.ReplayGainManager
    @Inject
    lateinit var songMetadataEditor: SongMetadataEditor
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
    lateinit var keepPlayingController: com.pixel.player.data.keepplaying.KeepPlayingController
    @Inject
    lateinit var radioLibraryStoreProvider: dagger.Lazy<RadioLibraryStore>
    @Inject
    lateinit var cloudOfflineRepositoryProvider: dagger.Lazy<CloudOfflineRepository>
    @Inject
    lateinit var youTubeLibraryProvider: dagger.Lazy<YouTubeLibrary>
    @Inject
    lateinit var youTubePreferences: YouTubeMusicPreferences
    @Inject
    lateinit var mediaMapperProvider: dagger.Lazy<MediaMapper>
    @Inject
    lateinit var cloudAccountCleanup: CloudAccountCleanup
    @Inject
    lateinit var songIdMoves: SongIdMoves
    @Inject
    lateinit var queueStateHolder: QueueStateHolder

    private val autoMediaBrowseTree: AutoMediaBrowseTree
        get() = autoMediaBrowseTreeProvider.get()
    private val automationCommandRunner: AutomationCommandRunner
        get() = automationCommandRunnerProvider.get()
    private val radioLibraryStore: RadioLibraryStore
        get() = radioLibraryStoreProvider.get()
    @Inject
    lateinit var abLoopController: com.pixel.player.data.abloop.AbLoopController
    @Inject
    lateinit var longAudioResumeController: com.pixel.player.data.resume.LongAudioResumeController
    @Inject
    lateinit var chapterController: com.pixel.player.data.chapters.ChapterController
    @Inject
    lateinit var rhythmHapticsController: com.pixel.player.data.haptics.RhythmHapticsController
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
            sessionPlayer = { mediaSession?.player ?: engine.masterPlayer },
        )
    }

    private var favoriteSongIds = emptySet<String>()
    private val favoritesLoaded = Job()
    private var mediaSession: MediaLibrarySession? = null
    private val autoSearchCache = AutoSearchCache<MediaItem>()

    /** Library folders that a car screen or another media browser has open. */
    private val openLibraryFolders = MutableStateFlow<Set<String>>(emptySet())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queueRestore = QueueRestore(serviceScope)
    private val playbackRestoreJob: Job? get() = queueRestore.firstStage
    private val playbackCommands = PlaybackCommandQueue(serviceScope, ::finishCommandForeground)
    /** A cold widget action or media button that waits for the player. */
    private var pendingPlaybackJob: Job? = null
    /** Commands from outside the app keep the temporary foreground until they play or give up. */
    private var commandsHoldForeground = false
    /** The newest start of those commands. */
    private var commandStartId: Int? = null
    private val headsetButtonPresses =
        HeadsetButtonPresses(serviceScope, ViewConfiguration.getDoubleTapTimeout().toLong(), ::onHeadsetButton)
    private val startRefusedNotification = PlaybackStartRefusedNotification(this)
    private var keepPlayingInBackground = true
    private var isManualShuffleEnabled = false
    private var persistentShuffleEnabled = false
    private var previousButtonBehavior = PreviousButtonBehavior.DEFAULT
    private var playPauseFadeDurations = PlayPauseFadeDurations()
    @Volatile
    private var circularQueuePlayback = false
    private val sleepTimerController by lazy {
        SleepTimerController(
            engine = engine,
            session = sleepTimerSession,
            scope = serviceScope,
            alarmScheduler = AlarmManagerSleepTimerScheduler(this),
            sessionPlayer = { mediaSession?.player ?: engine.masterPlayer },
            onDurationChosen = { minutes ->
                serviceScope.launch {
                    userPreferencesRepository.setLastSleepTimerMinutes(minutes)
                    userPreferencesRepository.setSleepTimerRequest(null)
                }
            },
            onTimerRequested = { request ->
                // The service may end with the command that asked for it.
                appScope.launch { userPreferencesRepository.setSleepTimerRequest(request) }
            },
        )
    }
    private val sleepTimerNotifier by lazy {
        SleepTimerNotifier(context = this, session = sleepTimerSession, scope = serviceScope)
    }
    private val widgetPlaybackReader by lazy {
        WidgetPlaybackReader(this, musicRepository, themePreferencesRepository)
    }
    private val playerWidgets by lazy {
        val artworkLoader = WidgetArtworkLoader(applicationContext, musicRepository, colorSchemeProcessor)
        PlayerWidgetUpdater(
            scope = serviceScope,
            appScope = appScope,
            board = PlayerInfoWidgets(applicationContext),
            awaitPlayer = {
                playbackRestoreJob?.join()
                favoritesLoaded.join()
            },
            readPlayer = ::readWidgetPlayback,
            loadArtwork = artworkLoader::load,
        )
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
    private var positionSaveJob: Job? = null
    private val playbackSnapshotItemCache = PlaybackSnapshotItemCache<SavedQueue>()
    /** Set while the player holds only part of the queue being restored. */
    private var stagedQueueRestore: StagedQueueRestore? = null
        set(value) {
            field = value
            queueStateHolder.setRestoringQueue(value?.let { it::completion })
        }
    /**
     * What this service last set ExoPlayer's own shuffle to. When the player reports something
     * else, a controller used the standard shuffle command.
     */
    private var isNativeShuffleOn = false
    /** Whether the restored queue was playing until a moment before the process ended. */
    private var wasPlaybackInterrupted = false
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
        private const val EXTRA_COMMAND_TOKEN = "com.pixel.player.extra.COMMAND_TOKEN"

        /**
         * The service is exported for media browsers, so any app can start it with any action.
         * Only starts that carry this process's token run the app's own commands. Whatever sends
         * them (widget callbacks, tiles, receivers) builds its intent in this process, when it runs.
         */
        private val commandToken = UUID.randomUUID().toString()

        fun commandIntent(context: Context, action: String): Intent =
            Intent(context, MusicService::class.java)
                .setAction(action)
                .putExtra(EXTRA_COMMAND_TOKEN, commandToken)

        private fun isOwnCommand(intent: Intent): Boolean = try {
            intent.getStringExtra(EXTRA_COMMAND_TOKEN) == commandToken
        } catch (_: RuntimeException) {
            // Extras of another app that this one cannot unpack.
            false
        }

        private const val PLAYBACK_SNAPSHOT_DEBOUNCE_MS = 1500L
        /** How much of a long track is lost at most when the process is killed while it plays. */
        private const val POSITION_SAVE_INTERVAL_MS = 30_000L
        private const val MAIN_THREAD_IDLE_TIMEOUT_MS = 1_000L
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

        private const val HEADSET_RECONNECT_RESUME_WINDOW_MS = 15_000L
        /** How long Bluetooth auto play waits for Android to route audio to the device. */
        private const val AUTO_PLAY_ROUTE_TIMEOUT_MS = 10_000L
        /** Lets resume-on-reconnect or the device's own play command land first. */
        private const val AUTO_PLAY_SETTLE_MS = 1_000L
        private const val AUTO_PLAY_SHUFFLE_LIMIT = 500
        /** How long a media button start waits for playback once the saved queue is back. */
        private const val MEDIA_BUTTON_PLAYBACK_TIMEOUT_MS = 3_000L
        private const val MEDIA_BUTTON_PLAYBACK_POLL_MS = 100L

        /** What the buttons of [buildMediaButtonPreferences] do. */
        private val MEDIA_BUTTON_COMMANDS = setOf(
            MusicNotificationProvider.CUSTOM_COMMAND_LIKE,
            MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER,
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
            MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
        )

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
        syncLocalListeningStatsFromPlayer(newPlayer)
        clearStaleSongPlaybackSpeedOverride(newPlayer.currentMediaItem?.mediaId)
        applyPlaybackSpeed(newPlayer)
    }

    /** [songStartMonitor] then reports the song this player brings. */
    private val transitionDisplayPlayerListener: (Player) -> Unit = { displayPlayer ->
        publishMediaSessionPlayer(
            displayPlayer,
            "Published incoming crossfade player to MediaSession."
        )
        // It started before [playerListener] was attached, possibly after the last song had ended.
        PlaybackActivityTracker.setPlaybackActive(displayPlayer.isPlaying)
        updatePeriodicPositionSaves(displayPlayer.isPlaying)
        navidromePlayQueueSync.onIsPlayingChanged(displayPlayer.isPlaying)
    }

    private val songStartMonitor by lazy { SongStartMonitor(engine, ::onSongStarted) }

    private val currentCoverUpdater by lazy {
        CurrentCoverUpdater(engine, serviceScope, packageName) { songId ->
            musicRepository.getSong(songId).map { it?.albumArtUriString }
        }
    }

    private val transitionFinishedListener: () -> Unit = {
        replayGainProcessor.onTransitionFinished()
        currentCoverUpdater.onTransitionFinished()
        keepPlayingController.onPlaybackChanged()
        navidromePlayQueueSync.onQueueChanged()
        schedulePlaybackSnapshotPersist()
    }

    private fun Player.unwrapChapterPlayer(): Player {
        return (this as? ChapterPlayer)?.innerPlayer ?: this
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

    /**
     * Wraps an engine player for the session, in place of [replacedPlayer] when it presents
     * another one; [unwrapSessionPlayer] is its inverse.
     */
    private fun wrapSessionPlayer(player: Player, replacedPlayer: Player? = null): ChapterPlayer {
        val fadingPlayer = FadingPlayer(
            innerPlayer = player,
            scope = serviceScope,
            fadeDurationMsProvider = { toPause ->
                if (toPause) playPauseFadeDurations.pauseMs else playPauseFadeDurations.playMs
            },
            onFadeChanged = engine::onSessionFadeChanged,
            onPlaybackParametersRequested = engine::onPlaybackParametersRequested,
            // The session presents only one of the engine's players during a crossfade;
            // a pause/stop must end the transition so the other one stops too.
            onPauseOrStopRequested = { engine.cancelTransitionOnPauseOrStop() },
            onPlayRequested = engine::finishSettlingTransition
        )
        engine.sessionPauseFadeCanceller = fadingPlayer::cancelPauseFade
        val mappingPlayer = MappingPlayer(
            innerPlayer = fadingPlayer,
            context = this,
            previous = replacedPlayer?.unwrapChapterPlayer()?.unwrapCircularQueuePlayer()
                ?.unwrapPreviousButtonPlayer() as? MappingPlayer
        )
        val previousButtonPlayer = PreviousButtonPlayer(
            innerPlayer = mappingPlayer,
            behaviorProvider = { previousButtonBehavior }
        )
        val circularQueuePlayer = CircularQueuePlayer(
            innerPlayer = previousButtonPlayer,
            enabledProvider = { circularQueuePlayback }
        )
        // Outermost: the last song of a circular queue goes through its chapters before it wraps.
        return ChapterPlayer(
            innerPlayer = circularQueuePlayer,
            chapterController = chapterController,
            previousBehaviorProvider = { previousButtonBehavior },
            untitledName = { index -> getString(R.string.chapter_numbered, index + 1) }
        )
    }

    private fun Player.unwrapToFadingPlayer(): Player =
        unwrapChapterPlayer().unwrapCircularQueuePlayer().unwrapPreviousButtonPlayer().unwrapMappingPlayer()

    private fun Player.unwrapSessionPlayer(): Player = unwrapToFadingPlayer().unwrapFadingPlayer()

    private fun publishMediaSessionPlayer(player: Player, logMessage: String) {
        val session = mediaSession ?: return
        val oldPlayer = session.player
        val unwrappedOld = oldPlayer.unwrapSessionPlayer()
        if (unwrappedOld !== player) {
            oldPlayer.removeListener(playerListener)
            unwrappedOld.removeListener(playerListener)
            val wrappedPlayer = wrapSessionPlayer(player, replacedPlayer = oldPlayer)
            session.player = wrappedPlayer
            wrappedPlayer.addListener(playerListener)
            (oldPlayer.unwrapToFadingPlayer() as? FadingPlayer)?.abandonFade()
            wrappedPlayer.onChaptersChanged()
        }

        Timber.tag("MusicService").d(logMessage)
        requestWidgetFullUpdate()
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
        syncLocalListeningStatsFromPlayer(engine.masterPlayer)

        engine.setOnPlayerAboutToBeReleasedListener { oldPlayer ->
            oldPlayer.removeListener(playerListener)
        }
        engine.addPlayerSwapListener(playerSwapListener)
        engine.addTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
        engine.addTransitionFinishedListener(transitionFinishedListener)
        engine.setSongSpeedProvider(::songPlaybackSpeed)
        engine.setOnWaitingForServerListener(::tellThatPlaybackWaitsForServer)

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
        playerWidgets.attach()
        keepPlayingController.attach(engine, serviceScope)
        abLoopController.attach(
            onRestartInterrupted = {
                reportNavidromePlayingChange(mediaSession?.player ?: engine.masterPlayer, isPlaying = false)
                updatePeriodicPositionSaves(isPlaying = false)
                schedulePlaybackSnapshotPersist()
            }
        )
        longAudioResumeController.attach(serviceScope)
        chapterController.attach(serviceScope)
        serviceScope.launch {
            chapterController.chapters.collect { (mediaSession?.player as? ChapterPlayer)?.onChaptersChanged() }
        }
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
            youTubePreferences.enabled.drop(1).collect { enabled -> if (!enabled) stopYouTubeStream() }
        }

        cloudAccountCleanup.playingQueueCleaner = { account ->
            // In this service's scope, which ends with its players.
            serviceScope.launch {
                // A saved queue that is just being restored still holds the songs.
                playbackRestoreJob?.join()
                queueStateHolder.awaitRestoredQueue()
                removeFromPlayingQueue(account)
            }.join()
        }
        songIdMoves.playingQueueMover = { batches ->
            serviceScope.launch {
                playbackRestoreJob?.join()
                queueStateHolder.awaitRestoredQueue()
                moveSongsInPlayingQueue(batches)
            }.join()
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
            userPreferencesRepository.playPauseFadeDurationsFlow.collect { durations ->
                playPauseFadeDurations = durations
            }
        }

        serviceScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                replayGainProcessor.setEnabled(enabled)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                replayGainProcessor.setUseAlbumGain(useAlbum)
            }
        }
        serviceScope.launch {
            userPreferencesRepository.loudnessAnalysisEnabledFlow.collect { enabled ->
                replayGainManager.useMeasuredLoudness = enabled
                replayGainProcessor.refresh()
            }
        }
        serviceScope.launch {
            replayGainManager.changes.collect { replayGainProcessor.refresh() }
        }
        serviceScope.launch { songMetadataEditor.rewrittenSongs.collect(engine::reloadSong) }

        serviceScope.launch {
            userPreferencesRepository.skipSilenceEnabledFlow.collect { enabled ->
                engine.setSkipSilenceEnabled(enabled)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.isCrossfadeEnabledFlow.collect { enabled ->
                engine.setCrossfadeEnabled(enabled)
            }
        }

        serviceScope.launch {
            userPreferencesRepository.playbackSpeedFlow.collect { speed ->
                userPlaybackSpeed = speed
                applyPlaybackSpeed(mediaSession?.player ?: engine.masterPlayer)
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
                if (controllerPackage != packageName) {
                    PerformanceMetrics.recordControllerConnected(controllerPackage, SystemClock.elapsedRealtime())
                }
                val defaultResult = super.onConnect(session, controller)
                val sessionCommandsBuilder = SessionCommands.Builder()
                    .addSessionCommands(defaultResult.availableSessionCommands.commands)
                val mayBrowseLibrary = canBrowseLibrary(controller)
                if (!mayBrowseLibrary) {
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
                        MusicNotificationProvider.CUSTOM_COMMAND_GET_SHUFFLE_STATE,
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
                } else if (mayBrowseLibrary) {
                    MEDIA_BUTTON_COMMANDS.forEach { sessionCommandsBuilder.add(SessionCommand(it, Bundle.EMPTY)) }
                }
                if (mayBrowseLibrary && controllerPackage != packageName) {
                    val currentItem = session.player.currentMediaItem
                    serviceScope.launch(Dispatchers.IO) {
                        grantLibraryArtwork(controllerPackage)
                        currentItem?.let { grantFileArtwork(it, listOf(controllerPackage)) }
                    }
                }

                // Only the app's own controllers see the whole queue. Media3 publishes it to the
                // platform session (lock screen, Bluetooth, cars) only while the controller of
                // its media notification has this command, and then sends every song over Binder
                // from the main thread each time the timeline changes, song changes included.
                val seesQueue = controller.packageName == packageName &&
                    !session.isMediaNotificationController(controller)
                val availablePlayerCommands = if (seesQueue) {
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

            override fun onDisconnected(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ) {
                super.onDisconnected(session, controller)
                forgetClosedLibraryFolders()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                Timber.tag("MusicService")
                    .d("onCustomCommand received: ${customCommand.customAction}")
                if (!mayUseCustomCommand(controller, customCommand.customAction)) {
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
                                broadcastSongPlaybackSpeedSync(
                                    session,
                                    turnedOffSongId = songId.takeIf { nextOverride == null }
                                )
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
                    MusicNotificationProvider.CUSTOM_COMMAND_GET_SHUFFLE_STATE -> {
                        val restoreJob = playbackRestoreJob
                        return serviceScope.future {
                            restoreJob?.join()
                            withContext(Dispatchers.Main) {
                                applyNativeShuffleToQueue()
                                val state = Bundle().apply {
                                    putBoolean(
                                        MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED,
                                        isManualShuffleEnabled
                                    )
                                }
                                SessionResult(SessionResult.RESULT_SUCCESS, state)
                            }
                        }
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
                        requestWidgetFullUpdate()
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

            override fun onMediaButtonEvent(
                session: MediaSession,
                controllerInfo: MediaSession.ControllerInfo,
                intent: Intent
            ): Boolean {
                // The media notification and starts of the service come as Media3 controllers;
                // each of their events is one press.
                if (controllerInfo.controllerVersion != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION) {
                    return false
                }
                val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                if (event == null || event.action != KeyEvent.ACTION_DOWN) return false
                if (!isHeadsetButton(event.keyCode)) {
                    headsetButtonPresses.flush()
                    return false
                }
                if (event.repeatCount == 0) headsetButtonPresses.onPress()
                return true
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

            override fun onSubscribe(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                if (!canBrowseLibrary(browser)) return libraryAccessDenied()
                openLibraryFolders.update { it + parentId }
                return super.onSubscribe(session, browser, parentId, params)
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
                        LibraryResult.ofItemList(AutoPage.of(page, pageSize).slice(results), params)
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
                    // The restore started in onCreate also brings back repeat and shuffle. Media3
                    // sets the queue returned here again, so all of it has to be in the player.
                    restoreJob?.join()
                    // The media card stays in Quick Settings after the player was closed, and its
                    // button plays. Android asking what could be resumed must not bring it back.
                    if (isForPlayback) {
                        withContext(Dispatchers.Main) { restorePlaybackQueueSnapshotIfNeeded(includeClosed = true) }
                    }
                    queueStateHolder.awaitRestoredQueue()
                    val liveResumption = buildLivePlaybackResumption()
                    val resumption = liveResumption ?: buildPlaybackResumption()
                        ?: throw UnsupportedOperationException("No saved queue to resume")
                    if (isForPlayback) {
                        withContext(Dispatchers.Main) {
                            engine.songWithOwnPosition =
                                resumption.mediaItems.getOrNull(resumption.startIndex)?.mediaId
                        }
                    }
                    resumption
                }
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return serviceScope.future {
                    // The app waits before it edits the queue; other controllers don't know about it.
                    if (controller.packageName != packageName) queueStateHolder.awaitRestoredQueue()
                    val resolvedItems = resolveRequestedItems(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = controller.packageName == packageName,
                        allowLibraryRequests = canBrowseLibrary(controller)
                    )
                    playableItems(resolvedItems).items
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
                        val queue = resolveLibraryQueue(libraryRequest) ?: run {
                            reportNothingFound(mediaSession, controller, libraryRequest)
                            throw IllegalArgumentException("Nothing to play for this request")
                        }
                        val queueItems = buildQueueItems(
                            songs = queue.songs,
                            exposeInternalArtwork = exposeInternalArtwork,
                            playlistId = queue.playlistId
                        )
                        val ordered = applyShuffleToExternalQueue(queueItems, queue.startIndex)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            ordered.items,
                            ordered.startIndex,
                            startPositionMs
                        )
                    }
                    val resolvedItems = resolveRequestedItems(
                        requestedItems = mediaItems,
                        exposeInternalArtwork = exposeInternalArtwork,
                        allowLibraryRequests = allowLibraryRequests
                    )
                    val playable = playableItems(resolvedItems, startIndex)
                    if (controller.packageName != packageName) {
                        val ordered = applyShuffleToExternalQueue(playable.items, playable.startIndex)
                        return@future MediaSession.MediaItemsWithStartPosition(
                            ordered.items,
                            ordered.startIndex,
                            startPositionMs
                        )
                    }
                    MediaSession.MediaItemsWithStartPosition(
                        playable.items,
                        playable.startIndex,
                        startPositionMs
                    )
                }
            }
        }

        val initialSessionPlayer = wrapSessionPlayer(engine.masterPlayer).also {
            it.addListener(playerListener)
        }
        mediaSession = buildMediaLibrarySession(initialSessionPlayer, callback)
        songStartMonitor.attach()
        navidromePlayQueueSync.attach(serviceScope, engine)

        val localOnlyProvider = LocalOnlyMediaNotificationProvider(this).also {
            it.setSmallIcon(R.drawable.monochrome_player)
        }
        setMediaNotificationProvider(localOnlyProvider)
        if (temporaryForegroundStartedInOnCreate) {
            serviceScope.launch {
                delay(2_000L)
                // A command that still runs ends its foreground itself, and without the
                // placeholder Media3's notification is in charge.
                if (temporaryForegroundNotificationVisible &&
                    !commandsHoldForeground &&
                    mediaSession?.player?.hasForegroundPlaybackIntent() != true
                ) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    clearTemporaryForegroundNotification()
                }
            }
        }
        startQueueRestore()

        serviceScope.launch {
            musicRepository.getFavoriteSongIdsFlow().collect { ids ->
                Timber.tag("MusicService")
                    .d("favoriteSongIdsFlow(Room) collected. New ids size: ${ids.size}")
                val oldIds = favoriteSongIds
                favoriteSongIds = ids
                favoritesLoaded.complete()
                val currentSongId = mediaSession?.player?.currentMediaItem?.mediaId
                if (currentSongId != null) {
                    val wasFavorite = oldIds.contains(currentSongId)
                    val isFavorite = ids.contains(currentSongId)
                    if (wasFavorite != isFavorite) {
                        Timber.tag("MusicService")
                            .d("Favorite status changed for current song. Updating notification.")
                        mediaSession?.let { refreshMediaSessionUi(it) }
                        requestWidgetFullUpdate()
                    }
                }
            }
        }

        serviceScope.launch { keepOpenLibraryFoldersCurrent() }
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
            isForegroundServiceActive = isInForeground(),
            hasForegroundPlaybackIntent = player.hasForegroundPlaybackIntent()
        )
    }

    /**
     * Asked from the system: Media3's isPlaybackOngoing() stays true once the service has been in
     * the foreground, and up to Android 13 so does the type in getForegroundServiceType().
     */
    @Suppress("DEPRECATION") // Still lists the app's own services.
    private fun isInForeground(): Boolean =
        getSystemService(ActivityManager::class.java)
            .getRunningServices(Int.MAX_VALUE)
            .any { it.foreground && it.service.className == MusicService::class.java.name }

    /**
     * Media3 learns about the session when a controller connects. With the app closed none has,
     * and without this no media notification would show.
     */
    private fun ensureSessionAdded() {
        mediaSession?.let { session -> if (!isSessionAdded(session)) addSession(session) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedTemporaryForegroundInOnCreate = temporaryForegroundStartedInOnCreate
        temporaryForegroundStartedInOnCreate = false
        val pendingTemporaryForegroundStart = consumePendingTemporaryForegroundStart()
        val command = intent?.takeIf { isOwnCommand(it) }
        val forcedForegroundStart =
            command?.getBooleanExtra(EXTRA_FORCE_FOREGROUND_ON_START, false) == true
        val isMediaButtonIntent = intent?.action == Intent.ACTION_MEDIA_BUTTON
        val autoPlayTrigger = AutoPlayTrigger.fromAction(command?.action)
        val serviceAlreadyForeground =
            (autoPlayTrigger != null || isMediaButtonIntent) && isServiceAlreadyForeground()
        // Already playing in the foreground (e.g. the tile pausing): no placeholder flash.
        val needsTemporaryForeground = !(autoPlayTrigger != null && serviceAlreadyForeground) &&
            requiresTemporaryForegroundForStart(
            forcedForegroundStart = forcedForegroundStart,
            pendingTemporaryForegroundStart = pendingTemporaryForegroundStart,
            isMediaButtonIntent = isMediaButtonIntent,
            startedTemporaryForegroundInOnCreate = startedTemporaryForegroundInOnCreate,
            serviceAlreadyForeground = serviceAlreadyForeground
        )
        if (needsTemporaryForeground && !startedTemporaryForegroundInOnCreate) {
            startTemporaryForegroundForCommand()
        }

        if (intent == null) resumeAfterSystemRestart(startId)
        var deferredWidgetAction = false
        command?.action?.let { action ->
            Timber.tag(TAG).d("onStartCommand action: %s", action)
            val player = mediaSession?.player ?: engine.masterPlayer
            val needsColdQueueRestore = player.mediaItemCount == 0 ||
                playbackRestoreJob?.isActive == true || stagedQueueRestore != null
            when (action) {
                PlayerActions.PLAY_PAUSE,
                PlayerActions.NEXT,
                PlayerActions.PREVIOUS,
                PlayerActions.PLAY_FROM_QUEUE -> {
                    if (needsColdQueueRestore) {
                        deferredWidgetAction = true
                        launchWidgetPlaybackAction(
                            action = action,
                            intent = command,
                            startId = startId,
                            holdsForeground = needsTemporaryForeground || startedTemporaryForegroundInOnCreate,
                        )
                    } else {
                        executeWidgetPlaybackAction(player, action, command)
                    }
                }
                PlayerActions.FAVORITE,
                PlayerActions.SHUFFLE,
                PlayerActions.REPEAT -> {
                    if (needsColdQueueRestore) {
                        deferredWidgetAction = true
                        launchColdWidgetToggle(
                            action = action,
                            startId = startId,
                            holdsForeground = needsTemporaryForeground || startedTemporaryForegroundInOnCreate,
                        )
                    } else {
                        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) { toggleFromWidget(action) }
                    }
                }
            }
        }
        if (autoPlayTrigger != null) {
            launchAutoPlay(
                autoPlayTrigger,
                startId = startId,
                holdsForeground = needsTemporaryForeground || startedTemporaryForegroundInOnCreate,
                args = command?.extras ?: Bundle.EMPTY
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
                commandsHoldForeground -> commandStartId = startId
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
            if (!isInForeground()) {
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
                com.pixel.player.data.provider.SharedArtworkContentProvider.clearPublishedSessionArtwork()
            }
            runDestroyStep("finalize listening session") {
                listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)
            }
            runDestroyStep("report Navidrome stop") {
                val player = engine.presentedPlayer
                navidromePlaybackReporter.onPlaybackStopped(player.currentPosition, player.playbackParameters.speed)
            }
            runDestroyStep("save Navidrome play queue") { navidromePlayQueueSync.detach() }
            stopNavidromePlaybackReporting()
            runDestroyStep("flush playback snapshot") { flushPlaybackSnapshotOnDestroy() }
            stagedQueueRestore = null
            playbackSnapshotPersistJob?.cancel()
            mediaSessionButtonRefreshJob?.cancel()
            runDestroyStep("release player widgets") { playerWidgets.release() }
            runDestroyStep("unregister headset monitor") { unregisterHeadsetReconnectMonitor() }
            replayGainProcessor.cancel()

            // It outlives the activity, and would build a new player once the engine is released.
            runDestroyStep("stop attaching the queue") { queueStateHolder.cancelQueueAttach() }
            runDestroyStep("detach sleep timer handlers") { sleepTimerSession.detachCommandHandlers() }
            runDestroyStep("release sleep timer") { sleepTimerController.release() }
            runDestroyStep("remove sleep timer notification") { sleepTimerNotifier.release() }
            runDestroyStep("release lyrics widget updater") { lyricsWidgetUpdater.release() }
            runDestroyStep("detach Keep playing") { keepPlayingController.detach() }
            runDestroyStep("detach long audio resume") { longAudioResumeController.detach() }
            runDestroyStep("detach chapters") { chapterController.detach() }
            runDestroyStep("detach A-B loop") { abLoopController.detach() }
            runDestroyStep("release rhythm haptics") { rhythmHapticsController.detach() }
            runDestroyStep("detach song start monitor") { songStartMonitor.detach() }
            cloudAccountCleanup.playingQueueCleaner = null
            songIdMoves.playingQueueMover = null
            engine.removePlayerSwapListener(playerSwapListener)
            engine.removeTransitionDisplayPlayerListener(transitionDisplayPlayerListener)
            engine.removeTransitionFinishedListener(transitionFinishedListener)
            engine.setOnPlayerAboutToBeReleasedListener {}
            engine.setOnWaitingForServerListener {}
            engine.setSongSpeedProvider { PlaybackSpeedUtils.DEFAULT_SPEED }
            runDestroyStep("remove session player listener") { mediaSession?.player?.removeListener(playerListener) }
            runDestroyStep("remove engine player listener") { engine.masterPlayer.removeListener(playerListener) }
        } finally {
            // Whatever failed above, the session is released: a leaked one blocks the next
            // service instance from creating its own.
            mediaSession?.let { session ->
                val sessionPlayer = session.player
                mediaSession = null
                activeMediaSession.compareAndSet(session, null)
                runDestroyStep("release media session") { session.release() }
                // The engine serves the next service instance too, and must not go on believing
                // that a ramp owns the volume.
                runDestroyStep("end play/pause fade") {
                    (sessionPlayer.unwrapToFadingPlayer() as? FadingPlayer)?.abandonFade()
                }
            }
            runDestroyStep("close audio effect session") { externalAudioEffectSession.close() }
            runDestroyStep("release playlist EQ") { playlistEqController.release() }
            runDestroyStep("release engine") { engine.release() }
            runDestroyStep("release controller") { controller.release() }
            runDestroyStep("clear temporary foreground notification") { clearTemporaryForegroundNotification() }
            serviceScope.cancel()
            super.onDestroy()
        }
    }

    @Suppress("DEPRECATION") // TRIM_MEMORY_RUNNING_LOW: the threshold also covers every higher level.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The next widget update loads the covers again.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) playerWidgets.trimMemory()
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
                val player = engine.presentedPlayer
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

    /**
     * Tells the song's Navidrome server that playback started or stopped, and saves the queue there.
     * An A-B loop jumping back to A is neither: only the time listened is counted.
     */
    private fun reportNavidromePlayingChange(player: Player, isPlaying: Boolean) {
        val isLoopRestart = abLoopController.isRestarting
        if (!isLoopRestart) navidromePlayQueueSync.onIsPlayingChanged(isPlaying)
        if (player.playbackState != Player.STATE_ENDED) {
            navidromePlaybackReporter.onPlayingChanged(
                isPlaying = isPlaying,
                positionMs = player.currentPosition,
                playbackRate = player.playbackParameters.speed,
                durationMs = navidromeDurationMs(player, player.currentMediaItem),
                song = player.currentMediaItem?.navidromeSongRef(),
                reportState = !isLoopRestart
            )
        }
        if (isLoopRestart) return
        if (isPlaying) startNavidromePlaybackReporting() else stopNavidromePlaybackReporting()
    }

    private var consecutivePlaybackErrors = 0

    /** Whether the user was told that playback waits for the server, since it last played. */
    private var hasToldAboutServer = false

    /** The YouTube song that [rememberYouTubeSong] has already saved for the current play. */
    private var rememberedYouTubeMediaId: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = mediaSession?.player ?: engine.masterPlayer
            Timber.tag(TAG).d("onIsPlayingChanged: $isPlaying. Duration: ${player.duration}, Seekable: ${player.isCurrentMediaItemSeekable}")
            PlaybackActivityTracker.setPlaybackActive(isPlaying)
            syncLocalListeningStatsFromPlayer(player)
            if (isPlaying) rememberYouTubeSong(player)
            reportNavidromePlayingChange(player, isPlaying)
            if (isPlaying) {
                startRefusedNotification.cancel()
                serviceScope.launch { startRequestedSleepTimer() }
            }

            lyricsWidgetUpdater.onPlaybackChanged()
            requestWidgetFullUpdate()
            mediaSession?.let { refreshMediaSessionUi(it) }
            if (!abLoopController.isRestarting) {
                schedulePlaybackSnapshotPersist()
                updatePeriodicPositionSaves(isPlaying)
            }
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
            keepPlayingController.onPlaybackChanged()
            if (playWhenReady) {
                // Their gains were not asked for while the queue was paused.
                val player = engine.presentedPlayer
                if (isYouTubeItem(player.currentMediaItem)) replayGainProcessor.refresh()
                prefetchNextReplayGain(player)
            }
            requestWidgetFullUpdate()
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val canSeek = availableCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            val player = engine.presentedPlayer
            Timber.tag(TAG).w("onAvailableCommandsChanged. Can Seek Command? $canSeek. IsSeekable? ${player.isCurrentMediaItemSeekable}. Duration: ${player.duration}")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            Timber.tag(TAG).d("Playback state changed: $playbackState")
            if (playbackState == Player.STATE_READY) {
                consecutivePlaybackErrors = 0
                hasToldAboutServer = false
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
            // An A-B loop buffering at A again changes nothing worth saving.
            val isLoopRestart = abLoopController.isRestarting &&
                (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY)
            if (!isLoopRestart) schedulePlaybackSnapshotPersist(immediate = playbackState == Player.STATE_IDLE)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Source timeline updates (for example, a newly prepared next item) do not change
            // the queue metadata persisted here. Rebuilding hundreds of items for those updates
            // puts the same work back on the next/previous transition hot path.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                // Songs that join a queue ExoPlayer shuffles get random places in its order.
                if (isNativeShuffleOn) shuffleBehindHandQueue()
                queueRestore.onQueueChanged(isEmpty = timeline.isEmpty)
                playbackSnapshotItemCache.invalidate()
                keepPlayingController.onPlaybackChanged()
                navidromePlayQueueSync.onQueueChanged()
            }
            requestWidgetFullUpdate()
            schedulePlaybackSnapshotPersist(immediate = timeline.isEmpty)
            prefetchNextReplayGain(engine.presentedPlayer)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) lyricsWidgetUpdater.onPlaybackChanged()
            // The server follows the user's seeks, not every turn of an A-B loop.
            val isUserSeek = reason == Player.DISCONTINUITY_REASON_SEEK &&
                !abLoopController.isLoopSeek(oldPosition, newPosition)
            if (isUserSeek) navidromePlayQueueSync.onQueueChanged()
            if (isUserSeek && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                val player = engine.presentedPlayer
                navidromePlaybackReporter.onSeek(newPosition.positionMs, player.isPlaying, player.playbackParameters.speed)
            }
        }

        override fun onMetadata(metadata: Metadata) {
            showRadioNowPlaying(metadata)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            lyricsWidgetUpdater.onPlaybackChanged()
            requestWidgetFullUpdate()
            mediaSession?.let { refreshMediaSessionUi(it) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            warnIfNoDecodableAudioTrack(tracks)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            Timber.tag("MusicService")
                .d("playerListener.onShuffleModeEnabledChanged: $shuffleModeEnabled")
            // The queue is saved in the order it plays in.
            playbackSnapshotItemCache.invalidate()
            if (shuffleModeEnabled != isNativeShuffleOn) {
                mediaSession?.let { updateManualShuffleState(it, enabled = shuffleModeEnabled, broadcast = true) }
            }
            requestWidgetFullUpdate()
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            sleepTimerController.onRepeatModeChanged(repeatMode)
            // Counted play repeats the song only until it has played often enough.
            if (sleepTimerSession.countedPlay.value == null) {
                serviceScope.launch { userPreferencesRepository.setRepeatMode(repeatMode) }
            }
            keepPlayingController.onPlaybackChanged()
            requestWidgetFullUpdate()
            mediaSession?.let { refreshMediaSessionUi(it) }
            schedulePlaybackSnapshotPersist()
        }

        override fun onPlayerError(error: PlaybackException) {
            // The engine is rebuilding the player to retry this item with another decoder.
            if (engine.isRecoveringFrom(error)) return
            val player = mediaSession?.player ?: engine.masterPlayer
            val failedPeriod = (error as? ExoPlaybackException)?.mediaPeriodId
            if (player.unwrapSessionPlayer().currentTimeline.noLongerHas(failedPeriod)) {
                // The new queue's own prepare() did nothing, as the player did not know yet that
                // the old one had stopped it.
                Timber.tag(TAG).w(error, "A song of the replaced queue failed; preparing the new queue")
                player.prepare()
                return
            }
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
            val youTubeFailure = youTubeFailureOf(error)
            // The queue stays where the user left it until they press play, which tries again.
            if (youTubeFailure != null && !player.playWhenReady) return
            val step = playbackErrorStep(
                error = error,
                isCloudSong = isCanonicalCloudPlaybackUri(
                    player.currentMediaItem?.localConfiguration?.uri?.toString()
                ),
                // Repeat all and circular playback lead a single song back to itself.
                hasOtherNextSong = player.mediaItemCount > 1 && player.hasNextMediaItem(),
                consecutiveErrors = consecutivePlaybackErrors
            )
            when (step) {
                PlaybackErrorStep.RELOAD -> {
                    consecutivePlaybackErrors++
                    player.prepare()
                }
                PlaybackErrorStep.SKIP -> {
                    consecutivePlaybackErrors++
                    showPlaybackMessage(
                        youTubeFailure
                            ?.let { resources.youTubeFailureText(it, titleOf(player.currentMediaItem), isSkipped = true) }
                            ?: getString(R.string.player_error_skipped, titleOf(player.currentMediaItem))
                    )
                    player.seekToNextMediaItem()
                    player.prepare()
                }
                PlaybackErrorStep.STOP -> {
                    consecutivePlaybackErrors = 0
                    showPlaybackMessage(
                        youTubeFailure
                            ?.let { resources.youTubeFailureText(it, titleOf(player.currentMediaItem), isSkipped = false) }
                            ?: getString(R.string.player_error_stopped, titleOf(player.currentMediaItem))
                    )
                    player.pause()
                }
                PlaybackErrorStep.STAY -> {
                    val failedItem = player.currentMediaItem
                    val stopMessage = if (isYouTubeItem(failedItem)) {
                        R.string.youtube_playback_unreachable
                    } else {
                        R.string.player_server_unreachable
                    }
                    serviceScope.launch { goOnWithoutSource(failedItem, getString(stopMessage), ::offlineCandidatesAfter) }
                }
                PlaybackErrorStep.LEAVE_YOUTUBE -> {
                    val failedItem = player.currentMediaItem
                    val stopMessage = resources.youTubeFailureText(
                        checkNotNull(youTubeFailure),
                        titleOf(failedItem),
                        isSkipped = false
                    )
                    serviceScope.launch { goOnWithoutSource(failedItem, stopMessage, ::candidatesOutsideYouTubeAfter) }
                }
            }
        }
    }

    /**
     * What the current song comes from fails for now: goes on with the next song that plays without
     * it, one of [candidatesAfter], or stops here with [stopMessage], where play tries again from
     * the same position.
     */
    private suspend fun goOnWithoutSource(
        failedItem: MediaItem?,
        stopMessage: String,
        candidatesAfter: (index: Int, timeline: Timeline, shuffled: Boolean) -> List<OfflineCandidate>,
    ) {
        val queue = engine.presentedPlayer
        val candidates = candidatesAfter(
            queue.currentMediaItemIndex,
            queue.currentTimeline,
            queue.shuffleModeEnabled
        )
        val cloudUris = candidates.filter(OfflineCandidate::isCloudSong).map(OfflineCandidate::uri)
        val downloaded = if (cloudUris.isEmpty()) {
            emptySet()
        } else {
            cloudOfflineRepositoryProvider.get().downloadedAmong(cloudUris)
        }
        val next = candidates.firstOrNull { !it.isCloudSong || it.uri in downloaded }

        // Something else may have been started, or the queue changed, while the downloads were read.
        val player = mediaSession?.player ?: engine.masterPlayer
        if (player.playerError == null || player.currentMediaItem?.mediaId != failedItem?.mediaId) return
        if (next != null && next.index < player.mediaItemCount &&
            player.getMediaItemAt(next.index).localConfiguration?.uri?.toString() == next.uri
        ) {
            showPlaybackMessage(getString(R.string.player_error_skipped, titleOf(player.currentMediaItem)))
            player.seekTo(next.index, 0L)
            player.prepare()
        } else {
            hasToldAboutServer = false
            showPlaybackMessage(stopMessage)
            player.pause()
        }
    }

    private fun tellThatPlaybackWaitsForServer() {
        if (hasToldAboutServer) return
        hasToldAboutServer = true
        val isYouTube = isYouTubeItem(engine.presentedPlayer.currentMediaItem)
        showPlaybackMessage(
            getString(if (isYouTube) R.string.youtube_playback_waiting else R.string.player_server_waiting)
        )
    }

    private fun isYouTubeItem(mediaItem: MediaItem?): Boolean =
        YouTubeIds.isSongUri(mediaItem?.localConfiguration?.uri?.toString())

    /** The user turned YouTube Music off. A download plays on, and play goes on with the next song from elsewhere. */
    private suspend fun stopYouTubeStream() {
        val item = engine.presentedPlayer.currentMediaItem ?: return
        if (!isYouTubeItem(item)) return
        val uri = item.localConfiguration?.uri?.toString() ?: return
        if (cloudOfflineRepositoryProvider.get().resolveLocalUri(uri) != null) return
        val player = mediaSession?.player ?: engine.masterPlayer
        if (player.currentMediaItem?.mediaId != item.mediaId) return
        engine.cancelNext()
        player.pause()
        player.stop()
    }

    /** Keeps what is known of a played YouTube song, which the history and the queue need later on. */
    private fun rememberYouTubeSong(player: Player) {
        val mediaItem = player.currentMediaItem ?: return
        if (mediaItem.mediaId == rememberedYouTubeMediaId || !isYouTubeItem(mediaItem)) return
        val song = mediaMapperProvider.get().resolveSongFromMediaItem(mediaItem) ?: return
        // Not every page tells how long a song is.
        val durationMs = song.duration.takeIf { it > 0L } ?: player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        rememberedYouTubeMediaId = mediaItem.mediaId
        appScope.launch { youTubeLibraryProvider.get().remember(song.copy(duration = durationMs)) }
    }

    private fun titleOf(mediaItem: MediaItem?): String =
        resources.titleLabel(mediaItem?.mediaMetadata?.title?.toString().orEmpty())

    private fun showPlaybackMessage(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /**
     * Everything a new play needs once: reported by [songStartMonitor] for a skip, a song that
     * follows or repeats by itself, one played again after the queue ended, and a crossfade, whose
     * player had started the song before [playerListener] was attached to it.
     */
    private fun onSongStarted(player: Player, mediaItem: MediaItem?, reason: Int) {
        unsupportedFormatWarnedMediaId = null
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.PLAYBACK,
            name = "media_item_transition",
        ) {
            mapOf("reason" to reason.toString())
        }
        mediaItem?.let(::grantFileArtworkToConnectedControllers)
        // A queue that is only restored has not played yet.
        if (player.isPlaying) rememberYouTubeSong(player)
        syncLocalListeningStatsFromPlayer(player, forceNewSession = true)
        navidromePlayQueueSync.onQueueChanged()
        // Every song start (skip, auto-advance, repeat of the same song) ends the previous
        // play, which still counts if it was listened to long enough.
        navidromePlaybackReporter.onTrackChanged(
            song = mediaItem?.navidromeSongRef(),
            durationMs = navidromeDurationMs(player, mediaItem),
            positionMs = player.currentPosition,
            isPlaying = player.isPlaying,
            playbackRate = player.playbackParameters.speed
        )
        if (isNavidromeMediaItem(mediaItem) && player.isPlaying) {
            startNavidromePlaybackReporting()
        } else if (!isNavidromeMediaItem(mediaItem)) {
            stopNavidromePlaybackReporting()
        }

        currentCoverUpdater.onSongStarted(mediaItem?.mediaId)
        sleepTimerController.onMediaItemTransition(mediaItem, reason)
        lyricsWidgetUpdater.onPlaybackChanged()
        keepPlayingController.onPlaybackChanged()
        clearStaleSongPlaybackSpeedOverride(mediaItem?.mediaId)
        // The song before may have had its own speed or been a live station, and the incoming
        // player of a crossfade still has the speed of the song it last played.
        applyPlaybackSpeed(player)
        replayGainProcessor.apply(player.currentMediaItem)
        prefetchNextReplayGain(player)
        requestWidgetFullUpdate()
        mediaSession?.let { refreshMediaSessionUi(it) }
        schedulePlaybackSnapshotPersist()
    }

    private fun prefetchNextReplayGain(player: Player) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex != C.INDEX_UNSET) replayGainProcessor.prefetch(player.getMediaItemAt(nextIndex))
    }

    /** MediaId already reported by [warnIfNoDecodableAudioTrack], to avoid repeat toasts. */
    private var unsupportedFormatWarnedMediaId: String? = null

    /**
     * Tells the user when no renderer (platform or FFmpeg) can decode the current item's audio.
     * The engine's [com.pixel.player.data.service.player.UnsupportedAudioListener]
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

    private fun songPlaybackSpeed(mediaId: String?): Float = playbackSpeedFor(
        mediaId = mediaId,
        songOverride = songPlaybackSpeedOverride,
        defaultSpeed = userPlaybackSpeed,
    )

    /** Gives [player] the speed its song plays at ([playbackSpeedFor]), preserving pitch (time-stretch). */
    private fun applyPlaybackSpeed(player: Player) {
        val speed = songPlaybackSpeed(player.currentMediaItem?.mediaId)
        val parameters = player.playbackParameters
        engine.onPlaybackParametersRequested(parameters.withSpeed(speed))
        if (abs(parameters.speed - speed) > 0.001f) {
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
                Util.handlePlayPauseButtonAction(player)
                requestWidgetFullUpdate()
            }
            PlayerActions.NEXT -> {
                player.seekToNext()
                requestWidgetFullUpdate()
            }
            PlayerActions.PREVIOUS -> {
                player.seekToPrevious()
                requestWidgetFullUpdate()
            }
            PlayerActions.PLAY_FROM_QUEUE -> {
                val target = intent.getStringExtra("media_id")
                    ?.let { player.indexOfNextCopy(it, copy = intent.getIntExtra("copy", 0)) }
                if (target != null) {
                    player.seekTo(target, C.TIME_UNSET)
                    player.prepare()
                    player.play()
                }
            }
        }
    }

    /**
     * Handles widget playback commands when the service started cold and the saved queue has not
     * finished restoring yet (or no saved queue exists yet, e.g. app was never opened). Every tap
     * counts, in order: Play and then Next plays the next song, and Next twice skips two.
     */
    private fun launchWidgetPlaybackAction(
        action: String,
        intent: Intent,
        startId: Int,
        holdsForeground: Boolean,
    ) {
        ensureSessionAdded()
        // Decided now: what the button shows is what the user answers to.
        val startsPlayback = action == PlayerActions.PLAY_PAUSE &&
            Util.shouldShowPlayButton(mediaSession?.player ?: engine.masterPlayer)
        holdForegroundForCommand(startId, holdsForeground)
        playbackCommands.submit(PlaybackCommandQueue.Kind.CONTINUES) {
            playbackRestoreJob?.join()
            restorePlaybackQueueSnapshotIfNeeded(includeClosed = action == PlayerActions.PLAY_PAUSE)
            // Next, Previous and a song from the queue can lead to one that is not in the player yet.
            if (action != PlayerActions.PLAY_PAUSE) queueStateHolder.awaitRestoredQueue()
            val player = mediaSession?.player ?: engine.masterPlayer
            if (action == PlayerActions.PLAY_PAUSE && player.mediaItemCount == 0) {
                // App has no saved queue yet (for example first launch from the home widget):
                // populate from the library so Play actually starts music.
                playAutoPlaySource(AutoPlaySource.ShuffleAll)
                requestWidgetFullUpdate()
            } else if (startsPlayback) {
                startLoadedQueue()
                requestWidgetFullUpdate()
            } else if (player.mediaItemCount > 0) {
                executeWidgetPlaybackAction(player, action, intent)
            } else {
                requestWidgetFullUpdate()
            }
        }
    }

    /**
     * A like, shuffle or repeat tap that started the service. The restored queue brings its own
     * modes, so the tap waits for it, and for playback that a headset button is starting.
     */
    private fun launchColdWidgetToggle(action: String, startId: Int, holdsForeground: Boolean) {
        holdForegroundForCommand(startId, holdsForeground)
        playbackCommands.submitToggle(
            awaitQueue = {
                pendingPlaybackJob?.join()
                restorePlaybackQueueSnapshotIfNeeded(includeClosed = false)
                queueStateHolder.awaitRestoredQueue()
            },
            toggle = { toggleFromWidget(action) },
            save = {
                persistPlaybackSnapshot()
                playerWidgets.updateNow()
            }
        )
    }

    private suspend fun toggleFromWidget(action: String) {
        val player = mediaSession?.player ?: engine.masterPlayer
        when (action) {
            PlayerActions.FAVORITE -> {
                val songId = player.currentMediaItem?.mediaId?.takeIf(::canLike) ?: return
                favoriteSongIds = if (musicRepository.toggleFavoriteStatus(songId)) {
                    favoriteSongIds + songId
                } else {
                    favoriteSongIds - songId
                }
                mediaSession?.let { refreshMediaSessionUi(it) }
            }
            PlayerActions.SHUFFLE -> mediaSession?.let { session ->
                updateManualShuffleState(session, enabled = !isManualShuffleEnabled, broadcast = true)
            }
            PlayerActions.REPEAT -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
                else -> Player.REPEAT_MODE_OFF
            }
        }
        requestWidgetFullUpdate()
    }

    /**
     * Android starts the service again by itself, without an intent, after ending its process for
     * memory. Music that played until then goes on; every other start leaves the queue paused.
     */
    private fun resumeAfterSystemRestart(startId: Int) {
        launchPendingPlayback(startId, holdsForeground = false) {
            playbackRestoreJob?.join()
            if ((mediaSession?.player ?: engine.masterPlayer).playWhenReady) return@launchPendingPlayback
            if (!wasPlaybackInterrupted || !userPreferencesRepository.keepPlayingInBackgroundFlow.first()) {
                stopSelfResult(startId)
                return@launchPendingPlayback
            }
            ensureSessionAdded()
            // Android 15+ refuses audio focus to a background app without a foreground service.
            startTemporaryForegroundForCommand()
            holdForegroundForCommand(startId, holdsForeground = true)
            startLoadedQueue()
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
            queueStateHolder.awaitRestoredQueue()
            withTimeoutOrNull(MEDIA_BUTTON_PLAYBACK_TIMEOUT_MS) {
                while (mediaSession?.player?.hasForegroundPlaybackIntent() != true) {
                    delay(MEDIA_BUTTON_PLAYBACK_POLL_MS)
                }
            }
        }
    }

    /**
     * Runs what a media button or a restart by Android has to wait for and, when this start
     * [holdsForeground], keeps the temporary foreground until it ends. A newer one replaces a
     * running one, unlike the [playbackCommands].
     */
    private fun launchPendingPlayback(
        startId: Int,
        holdsForeground: Boolean,
        command: suspend () -> Unit,
    ) {
        holdForegroundForCommand(startId, holdsForeground)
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
                    finishCommandForeground()
                }
            }
        }
        pendingPlaybackJob = job
        job.start()
    }

    private fun holdForegroundForCommand(startId: Int?, holdsForeground: Boolean) {
        if (holdsForeground) commandsHoldForeground = true
        if (startId != null) commandStartId = startId
    }

    /** Ends the temporary foreground once no command needs it any more. */
    private fun finishCommandForeground() {
        if (!commandsHoldForeground || pendingPlaybackJob != null || !playbackCommands.isEmpty) return
        commandsHoldForeground = false
        val startId = commandStartId
        commandStartId = null
        // Playing: Media3 promotes the media notification and onUpdateNotification clears the
        // placeholder. Otherwise drop the foreground these starts took.
        val session = mediaSession
        if (session?.player?.hasForegroundPlaybackIntent() == true) return
        if (session != null && isSessionAdded(session)) {
            // The placeholder took the place of a paused player's notification. Media3 puts it
            // back, and keeps the foreground for music paused a short time ago. That has to come
            // before the placeholder goes: Android may refuse a new foreground.
            triggerNotificationUpdate()
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        clearTemporaryForegroundNotification()
        startId?.let(::stopSelfResult)
    }

    /**
     * Runs an auto play ([AutoPlayTrigger]) and, when this start [holdsForeground], keeps the
     * temporary foreground until playback starts: Android 15+ ignores audio focus requests from
     * background apps without a foreground service.
     */
    private fun launchAutoPlay(
        trigger: AutoPlayTrigger,
        startId: Int?,
        holdsForeground: Boolean,
        args: Bundle,
    ): Job {
        ensureSessionAdded()
        holdForegroundForCommand(startId, holdsForeground)
        return when (trigger) {
            AutoPlayTrigger.BLUETOOTH ->
                playbackCommands.submit(PlaybackCommandQueue.Kind.BLUETOOTH) { runBluetoothAutoPlay(args) }
            AutoPlayTrigger.QS_TILE ->
                playbackCommands.submit(PlaybackCommandQueue.Kind.STARTS_OVER) { runTileAutoPlay() }
            AutoPlayTrigger.AUTOMATION -> {
                val command = AutomationCommand.fromBundle(args)
                playbackCommands.submit(command?.queueKind ?: PlaybackCommandQueue.Kind.CONTINUES) {
                    if (command != null) {
                        automationCommandRunner.run(command, automationPlaybackHost)
                    } else {
                        Timber.tag(TAG).w("Ignored an invalid automation command")
                    }
                }
            }
        }
    }

    /**
     * Plays the Bluetooth auto play source once Android routes audio to the device (the ACL
     * broadcast comes first), unless something already plays: resume-on-reconnect, the device's
     * own play command, an automation app that reacts to the same connection, and another app
     * whose podcast or video moves over to the device all win.
     */
    private suspend fun runBluetoothAutoPlay(args: Bundle) {
        val target = BluetoothAutoPlayTarget.fromBundle(args)
        if (!target.awaitRoute(AUTO_PLAY_ROUTE_TIMEOUT_MS) { audioManager.bluetoothOutputs() }) {
            Timber.tag(TAG).d("Bluetooth auto play: no audio route to the device")
            return
        }
        if (!userPreferencesRepository.bluetoothAutoPlayFlow.first()) return
        delay(AUTO_PLAY_SETTLE_MS)
        playbackCommands.startFromBluetooth {
            val plays = (mediaSession?.player ?: engine.masterPlayer).hasForegroundPlaybackIntent()
            if (!plays && !audioManager.isMusicActive) {
                playAutoPlaySource(userPreferencesRepository.bluetoothAutoPlaySourceFlow.first())
            }
        }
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

    /** [presses] of a wired headset's only button: play or pause, next, previous. */
    private fun onHeadsetButton(presses: Int) {
        serviceScope.launch {
            playbackRestoreJob?.join()
            if (presses == 1) {
                val player = mediaSession?.player ?: engine.masterPlayer
                if (!Util.shouldShowPlayButton(player)) {
                    player.pause()
                } else {
                    ensureSessionAdded()
                    automationPlaybackHost.playCurrentOrSavedQueue()
                }
                return@launch
            }
            queueStateHolder.awaitRestoredQueue()
            val player = mediaSession?.player ?: engine.masterPlayer
            if (presses == 2) player.seekToNext() else player.seekToPrevious()
        }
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

        override suspend fun playSongs(songs: List<Song>, playlistId: String?, shuffle: Boolean) {
            if (setAutoPlayQueue(songs, playlistId, shuffle)) startLoadedQueue()
        }

        override fun setSleepTimer(minutes: Int) = sleepTimerController.startTimerWithMusic(minutes)

        override suspend fun cancelSleepTimer() {
            sleepTimerController.cancelTimer()
            userPreferencesRepository.setSleepTimerRequest(null)
        }
    }

    /** Music plays: a timer asked for while nothing did begins to count, unless there is one by now. */
    private suspend fun startRequestedSleepTimer() {
        val request = userPreferencesRepository.takeSleepTimerRequest() ?: return
        if (request.isValid(System.currentTimeMillis()) && sleepTimerSession.timer.value == null) {
            sleepTimerController.setDurationTimer(request.minutes)
        }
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
        // Without audio focus the engine has already paused again.
        if (!player.playWhenReady && !engine.isWaitingForAudioFocus) startRefusedNotification.show()
    }

    /** Puts [source] in the player; false when it has nothing to play. */
    private suspend fun loadAutoPlaySource(source: AutoPlaySource): Boolean {
        val songs = when (source) {
            AutoPlaySource.LastQueue -> {
                // The queue in the player, or the saved one (the restore started in onCreate).
                restorePlaybackQueueSnapshotIfNeeded(includeClosed = true)
                return engine.masterPlayer.mediaItemCount > 0
            }
            AutoPlaySource.ShuffleAll -> musicRepository.getRandomSongs(AUTO_PLAY_SHUFFLE_LIMIT)
            is AutoPlaySource.Playlist -> {
                playlistContentsProvider.get().songsOf(source.playlistId)?.songs ?: return false
            }
        }
        return setAutoPlayQueue(
            songs = songs,
            playlistId = (source as? AutoPlaySource.Playlist)?.playlistId,
            shuffle = source == AutoPlaySource.ShuffleAll
        )
    }

    /**
     * Replaces the queue with [songs], prepared from the first, or mixed when asked to [shuffle];
     * false when there are none.
     */
    private suspend fun setAutoPlayQueue(songs: List<Song>, playlistId: String?, shuffle: Boolean): Boolean {
        if (songs.isEmpty()) return false
        val queue = applyShuffleToExternalQueue(
            items = songs.map { MediaItemBuilder.withPlaylistId(MediaItemBuilder.build(it), playlistId) },
            chosenIndex = if (shuffle) null else 0
        )
        val items = queue.items.toMutableList()
        val startIndex = queue.startIndex
        runCatching { engine.resolveMediaItem(items[startIndex]) }.getOrNull()?.let { items[startIndex] = it }
        val player = mediaSession?.player ?: engine.masterPlayer
        player.setMediaItems(items, startIndex, 0L)
        player.prepare()
        return true
    }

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
        if (engine.isTransitionRunning()) return
        val player = engine.masterPlayer
        val item = player.currentMediaItem ?: return
        if (!RadioStationMedia.isStation(item.mediaId)) return
        val announcement =
            RadioNowPlaying.announcementFrom(metadata, item.mediaMetadata.albumTitle?.toString()) ?: return
        val updated = RadioNowPlaying.itemWithTrack(item, announcement.track) ?: return
        player.replaceMediaItem(player.currentMediaItemIndex, updated)
    }

    private fun removeFromPlayingQueue(account: CloudAccountRef) {
        val isOwned = { item: MediaItem ->
            selectCanonicalCloudPlaybackUri(
                playerUri = item.localConfiguration?.uri?.toString(),
                originalContentUri = item.mediaMetadata.extras
                    ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
            )?.let(account::owns) == true
        }
        val player = engine.masterPlayer
        if ((0 until player.mediaItemCount).none { isOwned(player.getMediaItemAt(it)) }) return
        // During a crossfade two players hold the queue, and the incoming one would keep the songs.
        engine.cancelNext()
        ShuffleQueuePlayerOps.removeItems(engine.masterPlayer, isOwned)
    }

    /** Gives the queued songs that got new ids their new entries, so none of them plays another file. */
    private suspend fun moveSongsInPlayingQueue(batches: List<SongIdMoveBatch>) {
        fun newIdOf(item: MediaItem): String = batches.newIdOf(
            songId = item.mediaId,
            title = item.mediaMetadata.title?.toString(),
            durationMs = item.mediaMetadata.extras
                ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
                ?.takeIf { it > 0L }
        )
        fun newIdOf(song: Song): String = batches.newIdOf(song.id, song.title, song.duration)
        fun queuedItems(): List<MediaItem> =
            engine.masterPlayer.let { player -> List(player.mediaItemCount) { player.getMediaItemAt(it) } }

        val newIds = HashSet<String>()
        queuedItems().forEach { item -> newIdOf(item).let { if (it != item.mediaId) newIds += it } }
        queueStateHolder.originalQueueOrder.forEach { song -> newIdOf(song).let { if (it != song.id) newIds += it } }
        if (newIds.isEmpty()) return
        val library = musicRepository.getSongsByIdsOnce(newIds).associateBy { it.id }

        queueStateHolder.setOriginalQueueOrder(
            queueStateHolder.originalQueueOrder.map { song ->
                val newId = newIdOf(song)
                if (newId == song.id) song else song.withNewId(newId, library)
            },
            queueStateHolder.originalQueuePlaylistIds
        )
        // During a crossfade two players hold the queue, and the incoming one would keep the old ids.
        engine.cancelNext()
        val index = engine.masterPlayer.currentMediaItemIndex
        val queue = QueueEntries(queuedItems(), index)
        val playing = queue.items.getOrNull(index) ?: return
        val items = queue.items.map { item ->
            val newId = newIdOf(item)
            if (newId == item.mediaId) item else item.withNewSongId(newId, library[newId])
        }
        ShuffleQueuePlayerOps.replaceAroundCurrent(
            queue = queue,
            before = items.subList(0, index),
            after = items.subList(index + 1, items.size)
        ) { engine.presentedPlayer }
        if (items[index].mediaId != playing.mediaId) {
            // A long queue is replaced in steps, and another song can have started in between.
            val player = engine.masterPlayer
            val playedIndex = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it) === playing }
                ?: return
            val isCurrent = playedIndex == player.currentMediaItemIndex
            val positionMs = player.currentPosition
            player.replaceMediaItem(playedIndex, items[index])
            if (isCurrent) player.seekTo(playedIndex, positionMs)
        }
    }

    /** This entry for [song], or with only its id replaced when the library doesn't have the song. */
    private fun MediaItem.withNewSongId(newId: String, song: Song?): MediaItem {
        val moved = song?.let(MediaItemBuilder::build)
            ?: buildUpon()
                .setMediaId(newId)
                .setUri(localConfiguration?.uri?.toString()?.let { withMediaId(it, newId) })
                .build()
        // The playlist and the place in the original order belong to the entry, not to the song.
        val extras = Bundle(mediaMetadata.extras ?: Bundle.EMPTY)
        moved.mediaMetadata.extras?.let(extras::putAll)
        extras.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)?.let {
            extras.putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, withMediaId(it, newId))
        }
        return moved.buildUpon()
            .setMediaMetadata(moved.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    private fun schedulePlaybackSnapshotPersist(immediate: Boolean = false) {
        playbackSnapshotPersistJob?.cancel()
        playbackSnapshotPersistJob = serviceScope.launch {
            if (!immediate) {
                delay(PLAYBACK_SNAPSHOT_DEBOUNCE_MS)
            }
            persistPlaybackSnapshot()
        }
    }

    /**
     * Saves the position every so often while a song plays: a long track raises no events, and a
     * process that is killed runs no code to save it.
     */
    private fun updatePeriodicPositionSaves(isPlaying: Boolean) {
        positionSaveJob?.cancel()
        if (!isPlaying) return
        positionSaveJob = serviceScope.launch {
            while (true) {
                delay(POSITION_SAVE_INTERVAL_MS)
                persistPlaybackSnapshot()
            }
        }
    }

    private suspend fun persistPlaybackSnapshot() {
        val maySave = queueRestore.maySave(
            isPlayerEmpty = engine.presentedPlayer.mediaItemCount == 0,
            isQueueIncomplete = queueStateHolder.isQueueIncomplete
        )
        if (!maySave) return
        val snapshot = capturePlaybackSnapshot()
        try {
            saveQueue(snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to persist playback snapshot")
        }
    }

    /** The songs of YouTube Music in the queue are stored with it: nothing else knows one not played yet. */
    private suspend fun saveQueue(snapshot: PlaybackQueueSnapshot?) {
        userPreferencesRepository.setPlaybackQueueSnapshot(snapshot)
        val items = snapshot?.items ?: return
        withContext(Dispatchers.Default) {
            if (items.any { YouTubeIds.isSongUri(it.uri) }) youTubeLibraryProvider.get().rememberQueue(items)
        }
    }

    private suspend fun capturePlaybackSnapshot(): PlaybackQueueSnapshot? {
        val player = engine.presentedPlayer
        if (player.mediaItemCount == 0) return null
        val playback = readPlayback(player)
        val queue = playbackSnapshotItemCache.peek() ?: run {
            val revision = playbackSnapshotItemCache.revision
            val buildQueue = readQueue(player)
            withContext(Dispatchers.Default) { buildQueue() }
                .also { playbackSnapshotItemCache.put(it, revision) }
        }
        return playback.withQueue(queue)
    }

    /** The snapshot to leave behind when the service goes away, without waiting for anything. */
    private fun capturePausedPlaybackSnapshot(): PlaybackQueueSnapshot? {
        val player = engine.presentedPlayer
        if (player.mediaItemCount == 0) return null
        val playback = readPlayback(player).copy(playWhenReady = false)
        stagedQueueRestore?.takeIf { it.isStillIn(player) }?.let { restore ->
            return restore.wholeQueueAt(player.currentMediaItem, playback)
        }
        return playback.withQueue(playbackSnapshotItemCache.getOrBuild { readQueue(player)() })
    }

    /** What a snapshot holds besides its songs; the index is the player's until [withQueue]. */
    private fun readPlayback(player: Player): PlaybackQueueSnapshot {
        val currentMediaId = player.currentMediaItem?.mediaId
        return PlaybackQueueSnapshot(
            items = emptyList(),
            currentMediaId = currentMediaId,
            currentIndex = player.currentMediaItemIndex,
            // A live stream has no position to come back to.
            currentPositionMs = if (RadioStationMedia.isStation(currentMediaId)) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
            playWhenReady = player.playWhenReady,
            repeatMode = sleepTimerController.userRepeatMode,
            shuffleEnabled = isManualShuffleEnabled,
            radioSeedId = keepPlayingController.radioSeedOf(player),
        )
    }

    private fun PlaybackQueueSnapshot.withQueue(queue: SavedQueue): PlaybackQueueSnapshot? {
        if (queue.items.isEmpty()) return null
        return copy(items = queue.items, currentIndex = queue.indexOf(currentIndex) ?: 0)
    }

    /** Reads the queue on the player's thread. The returned function builds it on any thread. */
    private fun readQueue(player: Player): () -> SavedQueue {
        val entries = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val playOrder = if (player.shuffleModeEnabled) player.currentTimeline.shuffledPlayOrder() else null
        val isShuffledByApp = isManualShuffleEnabled && playOrder == null
        val originalOrder = queueStateHolder.originalQueueOrder.takeIf { isShuffledByApp }
        val originalPlaylistIds = queueStateHolder.originalQueuePlaylistIds
        return {
            val positions = originalOrder?.let { original ->
                originalPositionsOf(entries, original, originalPlaylistIds)
            }
            savedQueueOf(entries, playOrder, positions, ::snapshotItemOf)
        }
    }

    private fun originalPositionsOf(
        entries: List<MediaItem>,
        original: List<Song>,
        originalPlaylistIds: List<String?>?,
    ): List<Int?> = originalPositions(
        original = original,
        originalPlaylistIds = originalPlaylistIds,
        queued = entries.map { it.mediaId to MediaItemBuilder.playlistIdOf(it) },
        savedPositions = entries.map(MediaItemBuilder::originalPositionOf),
        queuedByHand = entries.map(MediaItemBuilder::isQueuedByHand)
    )

    private fun snapshotItemOf(mediaItem: MediaItem, originalPosition: Int?): PlaybackQueueItemSnapshot? {
        val metadata = mediaItem.mediaMetadata
        val playerUri = mediaItem.localConfiguration?.uri?.toString()
        val originalContentUri = metadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
        // Persist the provider URI for cloud items. Proxy ports die with the process and an
        // app-private offline file can be removed while this item remains in the queue.
        val uri = selectCanonicalCloudPlaybackUri(playerUri, originalContentUri)
        if (mediaItem.mediaId.isBlank() || uri.isNullOrBlank()) return null

        return PlaybackQueueItemSnapshot(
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
            originalPosition = originalPosition,
            filePath = metadata.extras
                ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH)
                ?.takeIf { it.isNotBlank() },
            cueStartMs = metadata.extras
                ?.takeIf { it.containsKey(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS) }
                ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS),
            cueEndMs = metadata.extras
                ?.takeIf { it.containsKey(MediaItemBuilder.EXTERNAL_EXTRA_CUE_END_MS) }
                ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_END_MS),
            queuedByHandAtMs = MediaItemBuilder.queuedByHandAtOf(mediaItem),
        )
    }

    /** The repeat and shuffle modes the user left on; a restored queue then brings its own. */
    private suspend fun restorePlaybackModes() {
        engine.masterPlayer.repeatMode = userPreferencesRepository.repeatModeFlow.first()
        if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
            isManualShuffleEnabled = userPreferencesRepository.isShuffleOnFlow.first()
        }
    }

    /** Puts the saved queue back into the player; see [QueueRestore]. */
    private fun startQueueRestore(includeClosed: Boolean = false) {
        val restore = queueRestore.start(
            restoreFirstSongs = {
                restorePlaybackModes()
                restoreFirstSongs(includeClosed)
                mediaSession?.let { refreshMediaSessionUi(it) }
                requestWidgetFullUpdate()
                stagedQueueRestore?.let { staged -> suspend { restoreRestOfQueue(staged) } }
            },
            onFinished = { schedulePlaybackSnapshotPersist() }
        )
        queueStateHolder.trackQueueRestore(restore)
    }

    /**
     * Restores the saved queue into an empty player; returns once its first songs are in. With
     * [includeClosed], for a request to play, also one the user closed.
     */
    private suspend fun restorePlaybackQueueSnapshotIfNeeded(includeClosed: Boolean) {
        playbackRestoreJob?.join()
        if (engine.masterPlayer.mediaItemCount > 0) return
        startQueueRestore(includeClosed)
        playbackRestoreJob?.join()
    }

    /** Puts the songs around the current one in the player, and sets [stagedQueueRestore] when more follow. */
    private suspend fun restoreFirstSongs(includeClosed: Boolean) {
        playbackSnapshotUnloadWriteJob?.join()
        val saved = runCatching {
            if (includeClosed) {
                userPreferencesRepository.getLastPlaybackQueueSnapshotOnce()
            } else {
                userPreferencesRepository.getPlaybackQueueSnapshotOnce()
            }
        }.getOrNull()?.takeIf { it.items.isNotEmpty() } ?: return
        val (snapshot, originalOrder) = withContext(Dispatchers.Default) {
            val snapshot = if (saved.shuffleEnabled) saved.withOriginalPositionsAsIndices() else saved
            val originalOrder = if (saved.shuffleEnabled) snapshot.items.inOriginalOrder() else emptyList()
            snapshot to originalOrder.toOriginalQueueOrder()
        }

        val radioStations = knownRadioStationsFor(snapshot.items.map { it.mediaId })
        val wholeQueue = snapshot.items.indices
        val firstStage = firstRestoreStage(snapshot.items.size, snapshot.startIndex())
        val (stage, queue) = listOf(firstStage, wholeQueue).distinct().firstNotNullOfOrNull { range ->
            restorableQueue(snapshot, range, radioStations)?.let { range to it }
        } ?: run {
            userPreferencesRepository.setPlaybackQueueSnapshot(null)
            return
        }

        var restoreFailed = false
        queueRestore.addFirstSongs {
            val player = engine.masterPlayer
            try {
                engine.songWithOwnPosition = queue.items.getOrNull(queue.startIndex)?.value?.mediaId
                player.setMediaItems(queue.items.map { it.value }, queue.startIndex, queue.positionMs)
                // Preparing loads the current song and what follows it; YouTube has to wait for play.
                val mayPrepare = snapshot.items.size <= PAUSED_RESTORE_PREPARE_QUEUE_LIMIT &&
                    queue.items.none { isYouTubeItem(it.value) }
                if (mayPrepare) player.prepare()
                player.repeatMode = snapshot.repeatMode
                setNativeShuffle(player, false)
                isManualShuffleEnabled = snapshot.shuffleEnabled
                queueStateHolder.setOriginalQueueOrder(originalOrder.songs, originalOrder.playlistIds)
                if (stage != wholeQueue) {
                    stagedQueueRestore = StagedQueueRestore(snapshot, queue.items) {
                        withContext(Dispatchers.Default) {
                            RestOfQueue(
                                before = restorableItems(snapshot, 0 until stage.first, radioStations),
                                after = restorableItems(snapshot, stage.last + 1..wholeQueue.last, radioStations)
                            )
                        }
                    }
                }
                // After the staged restore, which tells that the seed can still be missing.
                snapshot.radioSeedId?.let(keepPlayingController::restoreRadio)
                wasPlaybackInterrupted = snapshot.wasInterruptedRecently(System.currentTimeMillis())
            } catch (e: Exception) {
                // A saved queue must never keep the service from starting; it is dropped instead.
                Timber.tag(TAG).e(e, "Could not restore the saved queue; discarding it")
                stagedQueueRestore = null
                player.clearMediaItems()
                restoreFailed = true
            }
        }
        if (restoreFailed) {
            userPreferencesRepository.setPlaybackQueueSnapshot(null)
            return
        }

        Timber.tag(TAG).i(
            "Restored playback snapshot: items=%d of %d index=%d",
            queue.items.size,
            snapshot.items.size,
            snapshot.currentIndex
        )
    }

    /** Adds the songs still missing once the main thread has had time for the first frames. */
    private suspend fun restoreRestOfQueue(restore: StagedQueueRestore) {
        try {
            awaitMainThreadIdle()
            restore.addRest { engine.presentedPlayer }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Could not add the rest of the saved queue")
        } finally {
            stagedQueueRestore = null
        }
    }

    private suspend fun awaitMainThreadIdle() {
        withTimeoutOrNull(MAIN_THREAD_IDLE_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val messageQueue = Looper.getMainLooper().queue
                val idleHandler = MessageQueue.IdleHandler {
                    continuation.resume(Unit)
                    false
                }
                messageQueue.addIdleHandler(idleHandler)
                continuation.invokeOnCancellation { messageQueue.removeIdleHandler(idleHandler) }
            }
        }
    }

    /** Songs of a saved queue as the player takes them, with their index in it, and where to start. */
    private class RestorableQueue(
        val items: List<IndexedValue<MediaItem>>,
        val startIndex: Int,
        val positionMs: Long,
    )

    /**
     * The songs of [snapshot] in [range], which holds its current one. When that one cannot be
     * played any more, the next one that can starts instead. Null when none can.
     */
    private suspend fun restorableQueue(
        snapshot: PlaybackQueueSnapshot,
        range: IntRange,
        radioStations: Map<String, RadioStation>,
    ): RestorableQueue? {
        val savedStart = snapshot.startIndex()
        val (before, rest) = withContext(Dispatchers.Default) {
            restorableItems(snapshot, range.first until savedStart, radioStations) to
                restorableItems(snapshot, savedStart..range.last, radioStations)
        }
        val items = (before + rest).toMutableList()
        if (items.isEmpty()) return null
        val startIndex = before.size.coerceAtMost(items.lastIndex)
        val start = items[startIndex]
        // That would already ask YouTube for the song. It plays from the address it was saved with.
        if (!isYouTubeItem(start.value)) {
            runCatching { engine.resolveMediaItem(start.value) }.getOrNull()
                ?.let { items[startIndex] = IndexedValue(start.index, it) }
        }
        val startsAtSavedSong =
            snapshot.currentMediaId.isNullOrBlank() || start.value.mediaId == snapshot.currentMediaId
        return RestorableQueue(
            items = items,
            startIndex = startIndex,
            positionMs = if (startsAtSavedSong) snapshot.currentPositionMs.coerceAtLeast(0L) else 0L
        )
    }

    /**
     * The songs of [snapshot] in [range] as media items this build can play, with their index in
     * it. An item whose source this build cannot prepare (for example an HLS radio stream in a
     * build without the HLS module) is skipped, so a queue saved by another build never stops
     * playback from starting.
     */
    private fun restorableItems(
        snapshot: PlaybackQueueSnapshot,
        range: IntRange,
        radioStations: Map<String, RadioStation>,
    ): List<IndexedValue<MediaItem>> {
        val items = range.mapNotNull { index ->
            buildMediaItemFromSnapshot(snapshot.items[index], radioStations)?.let { IndexedValue(index, it) }
        }
        val playable = items.filter { canPrepare(it.value) }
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
        }.getOrNull()?.takeIf { it.items.isNotEmpty() } ?: return null
        val radioStations = knownRadioStationsFor(snapshot.items.map { it.mediaId })
        val queue = restorableQueue(snapshot, snapshot.items.indices, radioStations)
            ?: return null
        snapshot.radioSeedId?.let { seed ->
            withContext(Dispatchers.Main.immediate) { keepPlayingController.restoreRadio(seed) }
        }
        return MediaSession.MediaItemsWithStartPosition(
            queue.items.map { it.value },
            queue.startIndex,
            queue.positionMs
        )
    }

    /** Saved stations by uuid when the snapshot holds any, to rebuild them with their stream type. */
    private suspend fun knownRadioStationsFor(mediaIds: List<String>): Map<String, RadioStation> {
        if (mediaIds.none(RadioStationMedia::isStation)) return emptyMap()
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
            ?.let { station ->
                return MediaItemBuilder.withQueuedByHandAt(
                    MediaItemBuilder.build(RadioStationMedia.toSong(station)),
                    snapshotItem.queuedByHandAtMs
                )
            }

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
            snapshotItem.filePath?.let { putString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH, it) }
            snapshotItem.originalPosition?.let { putInt(MediaItemBuilder.EXTRA_ORIGINAL_POSITION, it) }
            snapshotItem.cueStartMs?.let { putLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS, it) }
            snapshotItem.cueEndMs?.let { putLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_END_MS, it) }
            snapshotItem.queuedByHandAtMs?.let { putLong(MediaItemBuilder.EXTRA_QUEUED_BY_HAND_AT, it) }
        }
        metadataBuilder.setExtras(extras)

        val itemBuilder = MediaItem.Builder()
            .setMediaId(snapshotItem.mediaId)
            .setUri(MediaItemBuilder.playbackUri(snapshotItem.uri))
            .setMediaMetadata(metadataBuilder.build())
        MediaItemBuilder.cueClippingConfiguration(snapshotItem.cueStartMs, snapshotItem.cueEndMs)
            ?.let(itemBuilder::setClippingConfiguration)
        return itemBuilder.build()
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

    private var mediaSessionButtonRefreshJob: Job? = null
    private var lastAppliedMediaButtonSignature: String? = null

    private fun requestWidgetFullUpdate() = playerWidgets.request()

    private fun readWidgetPlayback(): WidgetPlayback {
        val sessionPlayer = mediaSession?.player ?: engine.masterPlayer
        val player = sessionPlayer.unwrapSessionPlayer()
        return widgetPlaybackReader.read(
            player = player,
            // What the play/pause button shows. The session already reports a pause while it
            // still fades out.
            isPlaying = !Util.shouldShowPlayButton(sessionPlayer),
            isShuffleOn = isManualShuffleEnabled,
            isFavorite = isSongFavorite(player.currentMediaItem?.mediaId)
        )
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

    /** Likes are kept by library id, which stations and files opened from other apps don't have. */
    private fun canLike(songId: String?): Boolean = songId?.toLongOrNull() != null

    fun isSongFavorite(songId: String?): Boolean {
        return songId != null && favoriteSongIds.contains(songId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val hasPlaybackIntent = session.player.hasForegroundPlaybackIntent()
        // A paused update would make Media3 leave the foreground that a command still waits in;
        // finishCommandForeground() settles it.
        if (commandsHoldForeground && !hasPlaybackIntent) return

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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The names of the notification's buttons may be in another language now.
        lastAppliedMediaButtonSignature = null
        mediaSession?.let { refreshMediaSessionUi(it) }
    }

    private fun refreshMediaSessionUi(session: MediaSession) {
        val pendingSignature = buildMediaButtonPreferencesSignature(session)
        if (pendingSignature == lastAppliedMediaButtonSignature) {
            return
        }

        mediaSessionButtonRefreshJob?.cancel()
        mediaSessionButtonRefreshJob = serviceScope.launch {
            delay(MEDIA_SESSION_BUTTON_DEBOUNCE_MS)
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
            closesQueue = true
        )
    }

    /** Saves the queue and empties the player; with [closesQueue] the app does not bring it back. */
    private fun stopPlaybackAndUnload(
        reason: String,
        closesQueue: Boolean = false,
    ) {
        Timber.tag(TAG).d(
            "Stopping playback and unloading service. reason=%s",
            reason
        )
        mediaSessionButtonRefreshJob?.cancel()
        playbackSnapshotPersistJob?.cancel()
        queueStateHolder.cancelQueueAttach()

        // Closing during a crossfade must silence both engine players, not just the one the
        // session presents, which is the one the stop and clear below reach. The raw-master
        // fallback has no wrapper to do it.
        engine.cancelTransitionOnPauseOrStop()

        val sessionToRelease = mediaSession
        val player = sessionToRelease?.player ?: engine.masterPlayer

        clearHeadsetReconnectResume()
        sleepTimerController.cancelTimer()
        sleepTimerController.stopCountedPlay()

        saveQueueOnUnload(closesQueue)
        queueRestore.onUnload()

        listeningStatsTracker.finalizeCurrentSession(forceSynchronousPersistence = true)

        playerWidgets.onUnload(closesQueue)
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()

        stopForeground(STOP_FOREGROUND_REMOVE)
        clearTemporaryForegroundNotification()

        stopSelf()
    }

    private fun saveQueueOnUnload(closesQueue: Boolean) {
        val snapshot = capturePausedPlaybackSnapshot()?.copy(isClosed = closesQueue)
        when {
            snapshot != null -> writeQueueOnUnload { saveQueue(snapshot) }
            // The queue on disk was still being restored.
            closesQueue -> writeQueueOnUnload {
                updatePlaybackQueueSnapshot { it.copy(playWhenReady = false, isClosed = true) }
            }
            queueRestore.maySave(isPlayerEmpty = true, isQueueIncomplete = false) ->
                writeQueueOnUnload { setPlaybackQueueSnapshot(null) }
        }
    }

    private fun writeQueueOnUnload(write: suspend UserPreferencesRepository.() -> Unit) {
        playbackSnapshotUnloadWriteJob?.cancel()
        playbackSnapshotUnloadWriteJob = appScope.launch {
            runCatching {
                userPreferencesRepository.write()
            }.onFailure { e ->
                Timber.tag(TAG).w(e, "Failed to persist playback snapshot during unload")
            }
        }
    }

    /**
     * The last save is up to [POSITION_SAVE_INTERVAL_MS] old and may say "playing", which counts
     * as cut off by the end of the process. Save once more on [onDestroy], paused and at the
     * correct position. The player is empty here after [stopPlaybackAndUnload], which has saved.
     */
    private fun flushPlaybackSnapshotOnDestroy() {
        playbackSnapshotPersistJob?.cancel()
        val snapshot = capturePausedPlaybackSnapshot() ?: return
        writeQueueOnUnload { saveQueue(snapshot) }
    }

    /**
     * [broadcast] is false when the app reports a shuffle state it has already applied to the
     * queue, and true for a toggle from outside it (notification, widget, other controllers).
     */
    private fun updateManualShuffleState(
        session: MediaSession,
        enabled: Boolean,
        broadcast: Boolean
    ) {
        val changed = isManualShuffleEnabled != enabled
        val wasShuffledByApp = isManualShuffleEnabled && !isNativeShuffleOn
        val appControllerConnected = session.connectedControllers.any {
            it.packageName == packageName && MediaControllerFactory.reordersQueueForShuffle(it.connectionHints)
        }
        isManualShuffleEnabled = enabled
        val nativeShuffle = shouldUseNativeShuffle(
            shuffleEnabled = enabled,
            appliedByApp = !broadcast || wasShuffledByApp,
            appControllerConnected = appControllerConnected
        )
        setNativeShuffle(session.player, nativeShuffle)
        if (changed) {
            // The original order is only saved with a shuffled queue.
            playbackSnapshotItemCache.invalidate()
            schedulePlaybackSnapshotPersist()
        }
        if (!enabled && wasShuffledByApp && broadcast && !appControllerConnected) unshuffleQueue()

        if (persistentShuffleEnabled) {
            serviceScope.launch {
                userPreferencesRepository.setShuffleOn(enabled)
            }
        }

        if (broadcast && changed) broadcastShuffleState(session, enabled, isApplied = false)
        refreshMediaSessionUi(session)
        requestWidgetFullUpdate()
    }

    private fun setNativeShuffle(player: Player, enabled: Boolean) {
        if (enabled && !isNativeShuffleOn) shuffleBehindHandQueue()
        isNativeShuffleOn = enabled
        if (player.shuffleModeEnabled != enabled) player.shuffleModeEnabled = enabled
    }

    /** Makes ExoPlayer's shuffle play the songs queued by hand that come next before the others. */
    private fun shuffleBehindHandQueue() {
        val player = engine.presentedPlayer as? ExoPlayer ?: return
        val next = player.queuedByHandNext()
        if (next.isEmpty()) return
        val playOrder = player.currentTimeline.shuffledPlayOrder()
        val order = playOrder.withNextBehind(player.currentMediaItemIndex, next.toList())
        if (order != playOrder) {
            player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
        }
    }

    /** [isApplied] tells the app that the queue already is as [enabled] says and stays as it is. */
    private fun broadcastShuffleState(session: MediaSession, enabled: Boolean, isApplied: Boolean) {
        val args = Bundle().apply {
            putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_ENABLED, enabled)
            putBoolean(MusicNotificationProvider.EXTRA_SHUFFLE_APPLIED, isApplied)
        }
        session.broadcastCustomCommand(
            SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SET_SHUFFLE_STATE, Bundle.EMPTY),
            args
        )
    }

    /** Turns shuffle off for a new queue in its own order, which has nothing to go back to. */
    private fun clearShuffleForNewQueue() {
        queueStateHolder.setOriginalQueueOrder(emptyList())
        setNativeShuffle(engine.presentedPlayer, false)
        if (!isManualShuffleEnabled) return
        isManualShuffleEnabled = false
        playbackSnapshotItemCache.invalidate()
        schedulePlaybackSnapshotPersist()
        mediaSession?.let { session ->
            broadcastShuffleState(session, enabled = false, isApplied = true)
            refreshMediaSessionUi(session)
        }
        requestWidgetFullUpdate()
    }

    /**
     * Puts a queue that is about to replace the current one from outside the app's UI in the order
     * it plays in ([orderExternalQueue]), and shows the shuffle state and the source that go with it.
     */
    private suspend fun applyShuffleToExternalQueue(items: List<MediaItem>, chosenIndex: Int?): ExternalQueue {
        // The restore brings back the state that decides here, and its queue must not come later.
        playbackRestoreJob?.join()
        val isPersistent = userPreferencesRepository.persistentShuffleEnabledFlow.first()
        val queue = orderExternalQueue(
            items = items,
            chosenIndex = chosenIndex,
            keepsOn = isPersistent && withContext(Dispatchers.Main) { isManualShuffleEnabled },
            rules = queueStateHolder.shuffleRules()
        ) { item -> snapshotItemOf(item, null)?.toSong() ?: Song.emptySong().copy(id = item.mediaId) }
        val original = if (queue.isShuffled) {
            withContext(Dispatchers.Default) { items.mapNotNull { snapshotItemOf(it, null) }.toOriginalQueueOrder() }
        } else {
            null
        }
        // An album or artist needs no name: the player recognises it by its songs.
        val origin = items.firstOrNull()?.let(MediaItemBuilder::playlistIdOf)?.let { playlistId ->
            QueueOrigin(
                name = playlistPreferencesRepository.observePlaylistName(playlistId).first().orEmpty(),
                source = PlaybackQueueSource.Playlist(playlistId)
            )
        } ?: QueueOrigin()
        withContext(Dispatchers.Main) {
            if (original == null) clearShuffleForNewQueue() else keepShuffleForNewQueue(original)
            queueStateHolder.updateQueueOrigin { origin }
        }
        return queue
    }

    /** Shows shuffle as on for a new queue that is already mixed; [original] is its own order. */
    private fun keepShuffleForNewQueue(original: OriginalQueueOrder) {
        queueStateHolder.setOriginalQueueOrder(original.songs, original.playlistIds)
        setNativeShuffle(engine.presentedPlayer, false)
        if (isManualShuffleEnabled) return
        isManualShuffleEnabled = true
        if (persistentShuffleEnabled) {
            serviceScope.launch { userPreferencesRepository.setShuffleOn(true) }
        }
        mediaSession?.let { session ->
            broadcastShuffleState(session, enabled = true, isApplied = true)
            refreshMediaSessionUi(session)
        }
        requestWidgetFullUpdate()
    }

    /** Puts a queue the app shuffled back in order; the app UI does it itself while it is open. */
    private fun unshuffleQueue() {
        serviceScope.launch {
            queueStateHolder.awaitRestoredQueue()
            while (!isManualShuffleEnabled) {
                val queue = engine.presentedPlayer.readQueue() ?: return@launch
                val order = queueStateHolder.unshuffledOrder(queue.items)
                // The next song can have started meanwhile.
                if (isManualShuffleEnabled || !queue.isStillIn(engine.presentedPlayer)) continue
                ShuffleQueuePlayerOps.arrange(queue, order) { engine.presentedPlayer }
                return@launch
            }
        }
    }

    /**
     * Shuffle turned on while no app UI is open leaves the queue in order and ExoPlayer picks the
     * next song. The UI shows a queue in the order it plays in, so the queue takes the order
     * ExoPlayer chose, and what the user hears next stays the same.
     */
    private suspend fun applyNativeShuffleToQueue() {
        if (!engine.presentedPlayer.shuffleModeEnabled) return
        queueStateHolder.awaitRestoredQueue()
        while (engine.presentedPlayer.shuffleModeEnabled) {
            val player = engine.presentedPlayer
            val timeline = player.currentTimeline
            val queue = player.readQueue() ?: return
            val (originalOrder, taggedItems) = withContext(Dispatchers.Default) {
                val original = queue.items.mapNotNull { snapshotItemOf(it, null) }.toOriginalQueueOrder()
                original to queue.items.withOriginalPositionsOfCopies()
            }
            // The queue can have changed meanwhile, or the next song can have started.
            if (player !== engine.presentedPlayer || player.currentTimeline !== timeline ||
                !queue.isStillIn(player)
            ) {
                continue
            }
            val playOrder = timeline.shuffledPlayOrder()
            queueStateHolder.setOriginalQueueOrder(originalOrder.songs, originalOrder.playlistIds)
            isManualShuffleEnabled = true
            setNativeShuffle(player, false)
            // Only the metadata differs, so the playing song plays on.
            taggedItems?.let { player.replaceMediaItems(0, it.size, it) }
            val entries = QueueEntries(
                items = List(player.mediaItemCount, player::getMediaItemAt),
                currentIndex = player.currentMediaItemIndex
            )
            ShuffleQueuePlayerOps.arrange(entries, playOrder) { engine.presentedPlayer }
            return
        }
    }

    /**
     * These entries, those of songs queued more than once tagged with their place in the original
     * order: nothing else tells the copies apart once the queue is shuffled. Null without any.
     */
    private fun List<MediaItem>.withOriginalPositionsOfCopies(): List<MediaItem>? {
        val copies = groupingBy { it.mediaId }.eachCount()
        if (copies.size == size) return null
        // Entries that cannot be saved are not part of the original order.
        var position = 0
        return map { item ->
            when {
                snapshotItemOf(item, null) == null -> item
                copies.getValue(item.mediaId) == 1 -> item.also { position++ }
                else -> MediaItemBuilder.withOriginalPosition(item, position++)
            }
        }
    }

    private fun setCurrentSongFavoriteState(
        session: MediaSession,
        targetFavoriteState: Boolean
    ): ListenableFuture<SessionResult> {
        val songId = session.player.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))
        if (!canLike(songId)) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))

        val isCurrentlyFavorite = favoriteSongIds.contains(songId)
        if (isCurrentlyFavorite == targetFavoriteState) {
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        favoriteSongIds = if (targetFavoriteState) {
            favoriteSongIds + songId
        } else {
            favoriteSongIds - songId
        }

        refreshMediaSessionUi(session)
        requestWidgetFullUpdate()

        serviceScope.launch {
            Timber.tag("MusicService")
                .d("Applying favorite=$targetFavoriteState for songId: $songId")
            if (!musicRepository.setFavoriteStatus(songId, targetFavoriteState)) favoriteSongIds -= songId
            refreshMediaSessionUi(session)
            requestWidgetFullUpdate()
        }

        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /**
     * @param exposeInternalArtwork the request comes from this app's own controller. Its items
     *   also keep what belongs to their queue entry, such as the playlist tag: the rebuilt items
     *   come from the library and would otherwise drop it, turning off the playlist's
     *   transitions. Only the app itself is trusted to set it.
     */
    private suspend fun resolveMediaItemsByIds(
        requestedItems: List<MediaItem>,
        exposeInternalArtwork: Boolean = false,
    ): List<MediaItem> {
        if (exposeInternalArtwork && requestedItems.all { it.localConfiguration != null }) {
            // The app built these itself. Building thousands again would only take time.
            return requestedItems.mapTo(ArrayList(requestedItems.size), ::withInternalMetadata)
        }
        val songIds = requestedItems.map { it.mediaId }
        val songs = musicRepository.getSongsByIds(songIds).first()
        val songMap = songs.associateBy { it.id }
        // This app sends stations with their stream; other controllers only have the id.
        val radioStations = knownRadioStationsFor(
            requestedItems.filter { it.localConfiguration == null }.map { it.mediaId }
        )

        return requestedItems.map { requested ->
            val mediaId = requested.mediaId
            val song = songMap[mediaId]
                ?: RadioStationMedia.stationUuid(mediaId)?.let(radioStations::get)?.let(RadioStationMedia::toSong)
            when {
                song == null -> requested
                exposeInternalArtwork ->
                    MediaItemBuilder.withEntryTagsOf(entry = requested, item = MediaItemBuilder.build(song))
                else -> MediaItemBuilder.buildForExternalController(this, song)
            }
        }
    }

    /** An item the app read from the session's queue has the artwork and the names the session exposes. */
    private fun withInternalMetadata(exposedItem: MediaItem): MediaItem {
        val item = MediaItemBuilder.withStoredNames(exposedItem)
        val exposed = item.mediaMetadata.artworkUri?.toString() ?: return item
        val internal = SharedArtworkContentProvider.toInternalArtworkUri(exposed, packageName)
        if (internal == exposed) return item
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(internal.toUri()).build())
            .build()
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
            mediaSession?.let { broadcastSongPlaybackSpeedSync(it) }
        }
    }

    private fun buildSongPlaybackSpeedSyncArgs(turnedOffSongId: String? = null): Bundle = Bundle().apply {
        songPlaybackSpeedOverride?.let { (songId, speed) ->
            putString(MusicNotificationProvider.EXTRA_SONG_ID, songId)
            putFloat(MusicNotificationProvider.EXTRA_SONG_PLAYBACK_SPEED, speed)
        } ?: turnedOffSongId?.let { putString(MusicNotificationProvider.EXTRA_SONG_ID, it) }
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

    /** [turnedOffSongId]: the song whose own speed the user just turned off. */
    private fun broadcastSongPlaybackSpeedSync(session: MediaSession, turnedOffSongId: String? = null) {
        val command = SessionCommand(
            MusicNotificationProvider.CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED,
            Bundle.EMPTY
        )
        val args = buildSongPlaybackSpeedSyncArgs(turnedOffSongId)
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
    ): List<MediaItem> {
        if (!allowLibraryRequests || requestedItems.none(::isLibraryRequest)) {
            return resolveMediaItemsByIds(requestedItems, exposeInternalArtwork)
        }
        val mediaItems = ArrayList<MediaItem>(requestedItems.size)
        requestedItems.forEach { item ->
            val browsedSong = (AutoMediaIds.parse(item.mediaId) as? AutoNode.Track)
                ?.takeIf { it.songId != item.mediaId }
            if (browsedSong == null && isLibraryRequest(item)) {
                val queue = resolveLibraryQueue(item) ?: return@forEach
                mediaItems += buildQueueItems(
                    songs = queue.songs,
                    exposeInternalArtwork = exposeInternalArtwork,
                    playlistId = queue.playlistId
                )
            } else {
                val songItem = browsedSong?.let { item.buildUpon().setMediaId(it.songId).build() } ?: item
                mediaItems += resolveMediaItemsByIds(listOf(songItem), exposeInternalArtwork)
            }
        }
        return mediaItems
    }

    /** Media3 drops a request that has nothing to play without a word, so [controller] is told here. */
    private suspend fun reportNothingFound(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        request: MediaItem
    ) {
        val message = request.requestMetadata.searchQuery?.takeIf { it.isNotBlank() }
            ?.let { getString(R.string.search_no_results_for_query, it) }
            ?: getString(R.string.search_no_results_found)
        withContext(Dispatchers.Main) {
            session.sendError(controller, SessionError(SessionError.ERROR_BAD_VALUE, message))
        }
    }

    /** Watches the library only while a browser has a folder of it open. */
    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun keepOpenLibraryFoldersCurrent() {
        openLibraryFolders
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .flatMapLatest { isBrowsed -> if (isBrowsed) autoMediaBrowseTree.changes() else emptyFlow() }
            // Comparing whole playlists is too much for the main thread.
            .flowOn(Dispatchers.Default)
            .collect(::refreshOpenLibraryFolders)
    }

    /** Has the browsers that show a folder [change] affects read it again. */
    private fun refreshOpenLibraryFolders(change: AutoChange) {
        forgetClosedLibraryFolders()
        val session = mediaSession ?: return
        openLibraryFolders.value.forEach { folderId ->
            if (AutoMediaIds.parse(folderId)?.isAffectedBy(change) == true) {
                session.notifyChildrenChanged(folderId, Int.MAX_VALUE, null)
            }
        }
    }

    private fun forgetClosedLibraryFolders() {
        val session = mediaSession ?: return
        openLibraryFolders.update { folderIds ->
            folderIds.filterTo(HashSet()) { session.getSubscribedControllers(it).isNotEmpty() }
        }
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
     * A car screen that Android doesn't trust, because it isn't part of the system, still shows the
     * buttons of [buildMediaButtonPreferences], so those have to work there.
     */
    private fun mayUseCustomCommand(controller: MediaSession.ControllerInfo, action: String): Boolean =
        isPrivilegedController(controller) || (action in MEDIA_BUTTON_COMMANDS && canBrowseLibrary(controller))

    /**
     * Lets an app that may browse the library read every cover of the artwork provider: one grant
     * for all the rows it lists. Other apps get none.
     */
    private fun grantLibraryArtwork(targetPackage: String) {
        val allCovers = "content://${SharedArtworkContentProvider.authority(packageName)}/".toUri()
        grantArtworkAccess(
            targetPackage,
            allCovers,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        )
    }

    private fun grantFileArtworkToConnectedControllers(mediaItem: MediaItem) {
        val controllers = mediaSession?.connectedControllers?.filter { it.packageName != packageName }
        if (controllers.isNullOrEmpty()) return
        serviceScope.launch(Dispatchers.IO) {
            grantFileArtwork(mediaItem, controllers.filter(::canBrowseLibrary).map { it.packageName }.distinct())
        }
    }

    /** The cover of a song opened from another app is a file outside the artwork provider. */
    private fun grantFileArtwork(mediaItem: MediaItem, targetPackages: List<String>) {
        val artworkUri = MediaItemBuilder.externalControllerArtworkUri(
            context = this,
            rawArtworkUri = resolveStoredArtworkUriString(mediaItem.mediaMetadata)
        )
        if (artworkUri?.authority != "$packageName.provider") return
        targetPackages.forEach { grantArtworkAccess(it, artworkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun grantArtworkAccess(targetPackage: String, uri: Uri, flags: Int) {
        try {
            grantUriPermission(targetPackage, uri, flags)
        } catch (error: RuntimeException) {
            // A controller can go by a name that is no installed package.
            Timber.tag(TAG).w(error, "Could not grant artwork access to package=%s uri=%s", targetPackage, uri)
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
            .setDisplayName(
                getString(if (isFavorite) R.string.cd_remove_from_favorites else R.string.cd_add_to_favorites)
            )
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
            .setDisplayName(
                getString(if (shuffleOn) R.string.media_button_shuffle_off else R.string.media_button_shuffle_on)
            )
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
            .setDisplayName(
                getString(
                    when (player.repeatMode) {
                        Player.REPEAT_MODE_ONE -> R.string.media_button_repeat_one
                        Player.REPEAT_MODE_ALL -> R.string.media_button_repeat_all
                        else -> R.string.media_button_repeat_off
                    }
                )
            )
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.rounded_close_24)
            .setDisplayName(getString(R.string.close_notification_player))
            .setSessionCommand(SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        return listOfNotNull(likeButton.takeIf { canLike(songId) }, closeButton, shuffleButton, repeatButton)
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
