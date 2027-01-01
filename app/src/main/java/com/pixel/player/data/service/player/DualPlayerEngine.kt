package com.pixel.player.data.service.player

import android.app.ActivityManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import okhttp3.OkHttpClient
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.flac.FlacExtractor
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.data.equalizer.EqualizerAudioSink
import com.pixel.player.data.service.player.visualizer.VisualizerTap
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.model.AudioOutputMode
import com.pixel.player.data.preferences.SurroundDownmixPreferences
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.model.mediaStoreAudioId
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.service.SleepTimerCommands
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.envelope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.IOException
import java.io.InterruptedIOException
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

import com.pixel.player.data.navidrome.NavidromeStreamProxy
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.playback.YouTubeStreamProxy

data class ActiveDecoderInfo(
    val name: String,
    val isHardware: Boolean
)

internal class TransitionRunTracker {
    private var generation = 0L

    fun start(): Long {
        generation += 1
        return generation
    }

    fun invalidate() {
        generation += 1
    }

    fun isCurrent(runId: Long): Boolean = runId == generation
}

/**
 * Where the engine is in a crossfade. It only moves forward and then back to [IDLE]: once the
 * session presents the incoming player, its song is the current one, and nothing the user or the
 * system does brings the outgoing song back.
 */
internal enum class CrossfadeState {
    /** One player plays. The next song may be prepared on the other one, silent and paused. */
    IDLE,

    /**
     * The crossfade is due and the incoming player still loads. The session presents the
     * outgoing player, so a pause, a skip, a seek or a queue edit there calls the crossfade off.
     */
    WAITING,

    /** Both players sound and the session presents the incoming one. */
    FADING,

    /**
     * The user moved the incoming player to another song, or the system paused it, before the
     * fade was over: the outgoing song goes silent within a moment and the crossfade ends.
     */
    SETTLING,

    /** The incoming player just became the master and the listeners are being told. */
    FINISHING;

    val presentsIncoming: Boolean get() = this == FADING || this == SETTLING
}

/**
 * The pause a scheduled crossfade causes at the end of its outgoing song: ExoPlayer stops there
 * (pauseAtEndOfMediaItems) so it cannot skip ahead of the fade. Nobody asked for that pause, so
 * playback has to go on when the crossfade does not happen after all. A pause by the user, or by
 * the sleep timer at the end of the song, is never held here.
 */
internal class CrossfadeEndHold {
    var isHeld: Boolean = false
        private set

    /** [pauseIsWanted]: the sleep timer pauses here, or the user's pause is still fading out. */
    fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int, pauseIsWanted: Boolean) {
        isHeld = !playWhenReady &&
            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
            !pauseIsWanted
    }

    fun clear() {
        isHeld = false
    }

    /** Ends the hold; true when the player has to resume. */
    fun release(sleepTimerPausesAtEnd: Boolean): Boolean {
        val resume = isHeld && !sleepTimerPausesAtEnd
        isHeld = false
        return resume
    }
}

internal fun shouldResumeAfterTransientAudioFocusLoss(
    masterPlayWhenReady: Boolean,
    masterIsPlaying: Boolean,
    transitionRunning: Boolean,
    auxiliaryPlayWhenReady: Boolean,
    auxiliaryIsPlaying: Boolean
): Boolean {
    return masterPlayWhenReady ||
        masterIsPlaying ||
        (transitionRunning && (auxiliaryPlayWhenReady || auxiliaryIsPlaying))
}

internal fun shouldDisableAudioOffloadByDefaultForDevice(
    manufacturer: String,
    brand: String,
    model: String,
    hardware: String,
    sdkInt: Int
): Boolean {
    val manufacturerName = manufacturer.trim().lowercase()
    val brandName = brand.trim().lowercase()
    val modelName = model.trim().lowercase()
    val hardwareName = hardware.trim().lowercase()

    val isXiaomiFamilyDevice = manufacturerName == "xiaomi" ||
        brandName == "xiaomi" ||
        brandName == "redmi" ||
        brandName == "poco"
    if (isXiaomiFamilyDevice && sdkInt >= 36) return true

    val isGooglePixelDevice = manufacturerName == "google" || brandName == "google"
    if (isGooglePixelDevice && sdkInt >= 37) return true

    val isLavaDevice =
        manufacturerName == "lava" ||
            brandName == "lava"
    val looksLikeMtkHardware =
        hardwareName.startsWith("mt") ||
            hardwareName.contains("mediatek") ||
            hardwareName.contains("mtk")
    val isReportedLxxFamily = modelName.startsWith("lxx") && isLavaDevice
    val isMtkLavaVariant = isLavaDevice && looksLikeMtkHardware

    return sdkInt >= 35 && (isReportedLxxFamily || isMtkLavaVariant)
}

/**
 * Offload is skipped at startup once it has stalled on this exact OS build. Keyed on the
 * build fingerprint so a system update (which may fix the vendor HAL) re-tests offload
 * instead of leaving the battery saving off forever.
 */
internal fun isAudioOffloadMarkedBroken(
    storedBuildFingerprint: String?,
    currentBuildFingerprint: String
): Boolean = !storedBuildFingerprint.isNullOrBlank() && storedBuildFingerprint == currentBuildFingerprint

/**
 * Offloaded audio reaches the DSP still encoded, so any enabled audio effect needs the PCM path.
 *
 * The CPU sleeps while the audio hardware plays an offloaded song: Media3 gives up its wake lock
 * then, whatever the wake mode is. A crossfade and an A-B loop act at a point inside the song and
 * wait for it on a clock that stands still meanwhile, so they need the PCM path too.
 *
 * Offload is also disabled while routing to Bluetooth A2DP / BLE Audio because hardware offload
 * reconfiguration across track transitions crashes the Bluetooth audio HAL on several devices.
 */
internal fun shouldEnableAudioOffloadForMode(
    audioOffloadAvailableForSession: Boolean,
    audioOutputMode: AudioOutputMode,
    audioEffectsEnabled: Boolean,
    crossfadeEnabled: Boolean = false,
    abLoopActive: Boolean = false,
    bluetoothAudioOutputActive: Boolean = false
): Boolean {
    return audioOffloadAvailableForSession &&
        audioOutputMode == AudioOutputMode.SYSTEM_DEFAULT &&
        !audioEffectsEnabled &&
        !crossfadeEnabled &&
        !abLoopActive &&
        !bluetoothAudioOutputActive
}

/**
 * What the players ask of an offload HAL.
 *
 * Gapless support is required, not optional: on a HAL that only advertises plain offload, the
 * data written ahead for the next item is dropped at the automatic transition and the track
 * starts seconds in. With [timeStretched], changing the speed is required as well: a HAL that
 * cannot do it refuses the speed and the song goes on at 1x. Devices without the required support
 * use the regular PCM path instead.
 */
@OptIn(UnstableApi::class)
internal fun audioOffloadPreferences(
    enabled: Boolean,
    timeStretched: Boolean
): TrackSelectionParameters.AudioOffloadPreferences =
    TrackSelectionParameters.AudioOffloadPreferences.Builder()
        .setAudioOffloadMode(
            if (enabled) {
                TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
            } else {
                TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
            }
        )
        .setIsGaplessSupportRequired(true)
        .setIsSpeedChangeSupportRequired(timeStretched)
        .build()

internal fun isBluetoothAudioDeviceType(deviceType: Int): Boolean {
    return deviceType == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        deviceType == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
            deviceType == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET ||
                deviceType == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER
            )) ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            deviceType == android.media.AudioDeviceInfo.TYPE_BLE_BROADCAST)
}

internal fun shouldTriggerAudioOffloadStallFallback(
    audioOffloadEnabled: Boolean,
    transitionRunning: Boolean,
    isCurrentMasterPlayer: Boolean,
    mediaIdMatches: Boolean,
    playbackState: Int,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    playbackSuppressionReason: Int
): Boolean {
    return audioOffloadEnabled &&
        !transitionRunning &&
        isCurrentMasterPlayer &&
        mediaIdMatches &&
        playWhenReady &&
        !isPlaying &&
        playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        playbackState != Player.STATE_IDLE &&
        playbackState != Player.STATE_ENDED
}

/**
 * Decides whether an early STATE_BUFFERING (within ~500ms of audio playing) should be read
 * as a HAL offload reset and trigger disabling offload for the session.
 *
 * The buffering is NOT treated as a HAL reset when it is explained by a recent user seek
 * ([isPostSeekBuffering]), by a just-finished crossfade ([isPostTransitionBuffering]) or by a
 * queue edit ([isPostQueueEditBuffering]), which flushes the renderer when it already reads the
 * next song — in those cases the buffering is expected, and disabling offload would needlessly
 * drop the battery saving and rebuild the player (an audible glitch).
 */
internal fun shouldDisableAudioOffloadOnEarlyBuffering(
    audioOffloadEnabled: Boolean,
    transitionRunning: Boolean,
    lastPlayingAtMs: Long,
    timeSincePlayingMs: Long,
    isPostSeekBuffering: Boolean,
    isPostTransitionBuffering: Boolean,
    isPostMediaItemTransition: Boolean,
    isPostQueueEditBuffering: Boolean
): Boolean {
    return audioOffloadEnabled &&
        !transitionRunning &&
        lastPlayingAtMs > 0L &&
        timeSincePlayingMs < 500L &&
        !isPostSeekBuffering &&
        !isPostTransitionBuffering &&
        !isPostMediaItemTransition &&
        !isPostQueueEditBuffering
}

/**
 * Queue index a crossfade prepares after [currentIndex]: the same song under repeat one, else
 * the next one in the order the player itself follows, shuffled or not. Past the last song the
 * queue starts over when it loops (repeat all, or "Circular queue playback"); otherwise there is
 * nothing to crossfade into.
 */
internal fun nextTransitionIndex(
    timeline: Timeline,
    currentIndex: Int,
    repeatMode: Int,
    shuffleModeEnabled: Boolean,
    circularQueuePlayback: Boolean
): Int? {
    if (repeatMode == Player.REPEAT_MODE_ONE) return currentIndex
    val nextIndex = timeline.getNextWindowIndex(currentIndex, repeatMode, shuffleModeEnabled)
    return when {
        nextIndex != C.INDEX_UNSET -> nextIndex
        circularQueuePlayback && !timeline.isEmpty -> timeline.getFirstWindowIndex(shuffleModeEnabled)
        else -> null
    }
}

/**
 * Whether a queue that just played to its end starts over, as repeat all would: only with
 * "Circular queue playback" on and repeat off (repeat one and all never reach the end), while
 * still meant to play. A sleep-timer hold that stops at the end of the song or a running
 * crossfade keep the end as it is.
 */
internal fun shouldRestartEndedQueue(
    circularQueuePlayback: Boolean,
    repeatMode: Int,
    playWhenReady: Boolean,
    mediaItemCount: Int,
    sleepTimerPausesAtEnd: Boolean,
    transitionRunning: Boolean
): Boolean = circularQueuePlayback &&
    repeatMode == Player.REPEAT_MODE_OFF &&
    playWhenReady &&
    mediaItemCount > 0 &&
    !sleepTimerPausesAtEnd &&
    !transitionRunning

/**
 * Errors the float output path can cause and the standard path may not: a float AudioTrack the
 * route refuses, a decoder that mishandles a float output request, or a format check that only
 * fails at hi-res rates. Source and IO errors are excluded: another sink would not fix them.
 */
internal fun isFloatOutputRecoverableError(errorCode: Int): Boolean = when (errorCode) {
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK -> true
    else -> false
}

/**
 * Errors an offload HAL or compressed offload sink can cause, which standard non-offloaded
 * playback avoids.
 */
internal fun isOffloadRecoverableError(errorCode: Int): Boolean = when (errorCode) {
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> true
    else -> false
}

/**
 * Transient AudioTrack errors (for example `ERROR_DEAD_OBJECT` after a route change, a Bluetooth
 * disconnect or an audioserver restart) that rebuilding the player at the same position can
 * recover from.
 */
@OptIn(UnstableApi::class)
internal fun isTransientAudioTrackRecoverableError(error: PlaybackException): Boolean {
    val cause = error.cause
    if (cause is AudioSink.WriteException && cause.isRecoverable) return true
    if (cause is AudioSink.InitializationException && cause.isRecoverable) return true
    return error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
}

/** Speed or pitch other than 1x, which DefaultAudioSink ignores while it writes float PCM. */
internal fun isTimeStretched(parameters: PlaybackParameters): Boolean =
    parameters.speed != 1f || parameters.pitch != 1f

/**
 * The output mode the players are built with for the [requested] one. Float output falls back
 * to the standard path for the session once it failed, and [AudioOutputMode.PCM_FLOAT] also
 * while speed or pitch is changed: DefaultAudioSink skips time-stretching for float output, so
 * the change would otherwise be silently ignored.
 */
internal fun effectiveAudioOutputModeFor(
    requested: AudioOutputMode,
    floatOutputFailed: Boolean,
    timeStretched: Boolean
): AudioOutputMode = when {
    !requested.usesFloatOutput -> requested
    floatOutputFailed -> AudioOutputMode.SYSTEM_DEFAULT
    requested == AudioOutputMode.PCM_FLOAT && timeStretched -> AudioOutputMode.SYSTEM_DEFAULT
    else -> requested
}

internal enum class PlaybackRecoveryAction {
    NONE,
    FLOAT_FALLBACK,
    FFMPEG_FALLBACK,
    OFFLOAD_FALLBACK,
    TRANSIENT_AUDIO_TRACK
}

/**
 * Coordinates float-output fallback, decoder fallback, offload fallback, and transient AudioTrack
 * retry state so a 16-bit fallback never immediately rebounds into failed float output, and
 * transient retries reset once playback recovers or advances to a different track.
 */
internal class PlaybackErrorRecoveryState {
    var floatOutputFailed: Boolean = false
        private set
    var floatFailureMediaId: String? = null
        private set
    var transientRecoveryMediaId: String? = null
        private set

    fun decideRecovery(
        mediaId: String?,
        builtOutputMode: AudioOutputMode,
        error: PlaybackException,
        audioOffloadActive: Boolean,
        transitionRunning: Boolean,
        tryFallbackToFfmpeg: () -> Boolean
    ): PlaybackRecoveryAction {
        if (builtOutputMode.usesFloatOutput && isFloatOutputRecoverableError(error.errorCode)) {
            floatOutputFailed = true
            floatFailureMediaId = mediaId
            return PlaybackRecoveryAction.FLOAT_FALLBACK
        }

        val shouldClearFloatBlame =
            floatOutputFailed && mediaId != null && mediaId == floatFailureMediaId

        if (tryFallbackToFfmpeg()) {
            return PlaybackRecoveryAction.FFMPEG_FALLBACK
        }

        if (audioOffloadActive && !transitionRunning && isOffloadRecoverableError(error.errorCode)) {
            return PlaybackRecoveryAction.OFFLOAD_FALLBACK
        }

        if (mediaId != null && mediaId != transientRecoveryMediaId &&
            isTransientAudioTrackRecoverableError(error)
        ) {
            transientRecoveryMediaId = mediaId
            return PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK
        }

        if (shouldClearFloatBlame) {
            // The standard path failed too and no recovery rebuild is running right now;
            // clear float of blame so the next rebuild restores float instead of replaying now.
            floatOutputFailed = false
            floatFailureMediaId = null
        }
        return PlaybackRecoveryAction.NONE
    }

    fun onPlaybackStarted() {
        transientRecoveryMediaId = null
    }

    fun onTrackChanged(newMediaId: String?) {
        if (transientRecoveryMediaId != null && newMediaId != transientRecoveryMediaId) {
            transientRecoveryMediaId = null
        }
    }

    fun onOutputModeSelected() {
        floatOutputFailed = false
        floatFailureMediaId = null
    }

    fun resetTransient() {
        transientRecoveryMediaId = null
    }
}

/**
 * Manages two ExoPlayer instances (A and B) to enable seamless transitions.
 *
 * Player A is the "master" player. Player B is the auxiliary one that loads the next track and
 * fades it in. The MediaSession presents Player B from the moment the fade starts, while Player A
 * fades out; when the fade ends they swap roles. [CrossfadeState] names the steps.
 */
@OptIn(UnstableApi::class)
@Singleton
class DualPlayerEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val navidromeStreamProxyProvider: dagger.Lazy<NavidromeStreamProxy>,
    private val jellyfinStreamProxyProvider: dagger.Lazy<com.pixel.player.data.jellyfin.JellyfinStreamProxy>,
    private val youTubeStreamProxyProvider: dagger.Lazy<YouTubeStreamProxy>,
    private val cloudOfflineRepositoryProvider: dagger.Lazy<CloudOfflineRepository>,
    private val equalizerManager: EqualizerManager,
    private val okHttpClientProvider: dagger.Lazy<OkHttpClient>,
    private val surroundDownmix: SurroundDownmixPreferences,
) {
    @Volatile
    private var navidromeProxyCreated = false

    @Volatile
    private var jellyfinProxyCreated = false

    @Volatile
    private var youTubeProxyCreated = false

    /** Counts the data sources of all players, each of which stays with one song. */
    private val lastPlayId = AtomicLong()

    private val navidromeStreamProxy: NavidromeStreamProxy
        get() {
            navidromeProxyCreated = true
            return navidromeStreamProxyProvider.get()
        }

    private val jellyfinStreamProxy: com.pixel.player.data.jellyfin.JellyfinStreamProxy
        get() {
            jellyfinProxyCreated = true
            return jellyfinStreamProxyProvider.get()
        }

    private val youTubeStreamProxy: YouTubeStreamProxy
        get() {
            youTubeProxyCreated = true
            return youTubeStreamProxyProvider.get()
        }

    private val cloudOfflineRepository: CloudOfflineRepository
        get() = cloudOfflineRepositoryProvider.get()
    private companion object {
        // A local file reaches READY in ~100ms with a working output path, so 1.5s of
        // "playWhenReady but not playing" already means the offload stream never started.
        // 4s was exactly the start delay users saw on devices whose offload HAL fails to open.
        private const val AUDIO_OFFLOAD_STALL_FALLBACK_MS = 1_500L
        private const val OFFLOAD_HEALTH_PREFS = "audio_offload_health"
        private const val KEY_OFFLOAD_STALLED_BUILD = "offload_stalled_build_fingerprint"
        private const val POST_TRANSITION_OFFLOAD_GUARD_MS = 2_000L
        private const val POST_QUEUE_EDIT_OFFLOAD_GUARD_MS = 1_500L
        // A speed slider dragged across 1.0x must not flap between float and 16-bit players.
        private const val OUTPUT_MODE_REBUILD_DEBOUNCE_MS = 400L
        /** The same for offload: how long 1.0x has to last before it may be used again. */
        private const val OFFLOAD_RETURN_DELAY_MS = 1_000L
        /** How long the incoming song may still load once its crossfade is due. */
        private const val INCOMING_READY_TIMEOUT_MS = 3_000L
        private const val FADE_STEP_MS = 32L
        /** Ramp that ends a fade early, long enough not to click. */
        private const val SETTLE_RAMP_MS = 160L
        private const val PRE_RESOLUTION_DELAY_MS = 600L
        private const val BUFFER_ROUNDING_MS = 100L
        private val LOCAL_MEDIA_SCHEMES = setOf("content", "file", "android.resource")
        private val CLOUD_PROXY_SCHEMES = setOf("navidrome", "jellyfin", YouTubeIds.SCHEME)
        private val REMOTE_MEDIA_SCHEMES = CLOUD_PROXY_SCHEMES + setOf("http", "https")
    }

    data class TransitionTarget(
        val mediaItem: MediaItem,
        val absoluteIndex: Int,
        val queueSize: Int
    )

    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    var audioOutputMode: AudioOutputMode = AudioOutputMode.SYSTEM_DEFAULT
        private set

    /** Mirrors "Circular queue playback": the end of the queue leads back to its first song. */
    @Volatile
    var circularQueuePlayback: Boolean = false
    private val offloadHealthPrefs by lazy {
        context.getSharedPreferences(OFFLOAD_HEALTH_PREFS, Context.MODE_PRIVATE)
    }
    @Volatile
    private var audioOffloadEnabled = !shouldDisableAudioOffloadByDefault()
    @Volatile
    private var bluetoothAudioOutputActive = false
    private var bluetoothOffloadDeviceCallback: android.media.AudioDeviceCallback? = null
    private var bluetoothRouteCheckJob: Job? = null
    private val audioOffloadEnabledForCurrentMode: Boolean
        get() = shouldEnableAudioOffloadForMode(
            audioOffloadAvailableForSession = audioOffloadEnabled,
            audioOutputMode = audioOutputMode,
            // Skip silence, session effects (rhythm haptics) and the visualizer need decoded PCM.
            audioEffectsEnabled =
                effectsNeedPcm || skipSilenceEnabled || rhythmHapticsActive || visualizerActive,
            crossfadeEnabled = crossfadeEnabled,
            abLoopActive = _abLoopActive.value,
            bluetoothAudioOutputActive = bluetoothAudioOutputActive
        )

    /**
     * An effect is on, or was while an effects screen is still open. Leaving offload and going
     * back to it interrupt the audio, so a slider that passes zero must not do either.
     */
    @Volatile
    private var effectsNeedPcm = equalizerManager.anyEffectOn.value

    @Volatile
    private var crossfadeEnabled = false

    /** The session was asked for a speed or pitch other than 1x; see [onPlaybackParametersRequested]. */
    private var offloadMustTimeStretch = false
    private var offloadTimeStretchJob: Job? = null

    /** Media3 silence skipping, applied to every player the engine builds. */
    @Volatile
    private var skipSilenceEnabled = false

    /** A HapticGenerator is attached to the shared session; it only sees PCM playback. */
    @Volatile
    private var rhythmHapticsActive = false

    @Volatile
    private var visualizerActive = false

    /** What every player sends to the output, for a visualizer on screen. */
    val visualizerTap = VisualizerTap()
    private var hapticChannelsMuted = true
    private var audioEffectsOffloadJob: Job? = null
    private val transitionRunTracker = TransitionRunTracker()
    private var transitionJob: Job? = null
    private var bufferingFallbackJob: Job? = null
    private var crossfade = CrossfadeState.IDLE
    private val transitionRunning: Boolean get() = crossfade != CrossfadeState.IDLE
    private var preResolutionJob: Job? = null
    private var queueSnapshot: List<MediaItem> = emptyList()

    /** What the auxiliary player was last prepared for; null while it holds nothing. */
    private var preparedTarget: TransitionTarget? = null
    /** Queue index of the first item the prepared auxiliary player holds. */
    private var preparedWindowStartIndex = 0

    /** Follows the incoming player from the moment the session presents it until it is the master. */
    private val incomingPlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Moving on by itself leaves the fade alone. So does a queue edit around the song, which
            // is no transition; a new queue is one even when it starts with the same song.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
            ) {
                settle()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) settle()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                lastQueueEditAtMs = SystemClock.elapsedRealtime()
            }
        }

        /** The fade loop picks this up; ending the crossfade swaps listeners, so not in a callback. */
        private fun settle() {
            if (crossfade == CrossfadeState.FADING) crossfade = CrossfadeState.SETTLING
        }
    }

    @Volatile
    private lateinit var playerA: ExoPlayer
    private var playerB: ExoPlayer? = null

    private val onPlayerSwappedListeners = mutableListOf<(Player) -> Unit>()
    private val onTransitionDisplayPlayerListeners = mutableListOf<(Player) -> Unit>()
    private val onTransitionFinishedListeners = mutableListOf<() -> Unit>()
    private val onPausedAtEndOfItemListeners = mutableListOf<() -> Unit>()

    /**
     * Sleep-timer hold, owned by SleepTimerController. Survives player swaps because it is
     * re-applied to whichever player is master: crossfades stay off while it is set, and
     * [SleepTimerHold.pauseAtEndOfCurrentItem] pauses the master when the current item ends
     * whatever the repeat or shuffle mode (ExoPlayer pauses before advancing or looping).
     */
    data class SleepTimerHold(
        val suppressCrossfade: Boolean = false,
        val pauseAtEndOfCurrentItem: Boolean = false,
        val keepCpuAwake: Boolean = false,
    )

    private val _sleepTimerHold = MutableStateFlow(SleepTimerHold())
    val sleepTimerHold: StateFlow<SleepTimerHold> = _sleepTimerHold.asStateFlow()

    /** An A-B loop is running on the current track: no crossfade may cut it short. */
    private val _abLoopActive = MutableStateFlow(false)

    /** True while the current track must play without a crossfade (sleep timer hold, A-B loop). */
    fun isCrossfadeSuppressed(): Boolean = _sleepTimerHold.value.suppressCrossfade || _abLoopActive.value

    /** Emits [isCrossfadeSuppressed] whenever it changes, starting with the current value. */
    val crossfadeSuppressionChanges: Flow<Boolean> =
        combine(_sleepTimerHold, _abLoopActive) { hold, looping -> hold.suppressCrossfade || looping }
            .distinctUntilChanged()

    /** What TransitionController asked for; the effective flag also honours the sleep-timer hold. */
    private var transitionPauseAtEnd = false

    /**
     * TransitionController's last word on how the current song ends: with a crossfade, so that the
     * auxiliary player loads the next song. It stands while playback is paused and until the
     * controller has decided about the song that plays then.
     */
    @Volatile
    var nextSongFadesIn = false

    /**
     * Whether [player] leaves the song after its current one for the other player to load. The
     * auxiliary player always does: how its song ends is decided once it is the master. The load
     * control and the server songs of a player call this on the playback thread.
     */
    internal fun leavesNextSongToOtherPlayer(player: Player): Boolean = player !== playerA || nextSongFadesIn

    private var songSpeedProvider: (mediaId: String?) -> Float = { 1f }
    private val endHold = CrossfadeEndHold()

    private val _sessionFade = MutableStateFlow<PlayPauseFade?>(null)

    /**
     * The play/pause ramp of the session's player, null outside one. It owns the master's volume
     * while it runs, so no crossfade starts and no volume read then is anyone's choice.
     */
    val sessionFade: StateFlow<PlayPauseFade?> = _sessionFade.asStateFlow()

    /** Reported by the [FadingPlayer] the session presents. */
    fun onSessionFadeChanged(fade: PlayPauseFade?) {
        _sessionFade.value = fade
        holdCpuForSleepTimer()
    }

    /** [FadingPlayer.cancelPauseFade] of the player the session presents. */
    var sessionPauseFadeCanceller: (() -> Unit)? = null

    /**
     * Calls off a pause that is still fading out. For a caller about to start something else on
     * [masterPlayer] itself: the fade would go on and pause that instead.
     */
    fun cancelPauseFade() {
        sessionPauseFadeCanceller?.invoke()
    }

    @Volatile
    private var preferredAudioDevice: android.media.AudioDeviceInfo? = null

    private var onPlayerAboutToBeReleasedListener: ((Player) -> Unit)? = null
    private var onWaitingForServerListener: () -> Unit = {}

    /** Last player error the engine is recovering from by rebuilding the players. */
    private val decoderFallbackCoordinator = DecoderFallbackCoordinator()

    /**
     * True when [error] is being recovered internally, so callers must not skip the item or
     * report it. Matches by code and timestamp because media controllers receive a copy.
     */
    fun isRecoveringFrom(error: PlaybackException): Boolean =
        decoderFallbackCoordinator.isRecoveringFrom(error)

    /**
     * Attempts runtime recovery (float fallback, MediaCodec -> FFmpeg, offload fallback, or
     * transient AudioTrack retry) for [error] on an active player.
     * Attached directly in [buildPlayer] so it always runs ahead of MusicService/MediaSession
     * listeners on both [playerA] and crossfade-promoted/presented [playerB].
     */
    private fun handleActivePlayerError(player: ExoPlayer, error: PlaybackException) {
        if (isReleased) return
        val isActivePlayer = (::playerA.isInitialized && player === playerA) ||
            (player === playerB && crossfade.presentsIncoming)
        if (!isActivePlayer) return
        val mediaId = player.currentMediaItem?.mediaId
        val playerOutputMode = if (player === playerB) auxiliaryOutputMode else builtOutputMode
        var fallbackRendererName: String? = null
        var fallbackMimeType: String? = null
        val action = errorRecoveryState.decideRecovery(
            mediaId = mediaId,
            builtOutputMode = playerOutputMode,
            error = error,
            audioOffloadActive = audioOffloadEnabledForCurrentMode,
            transitionRunning = transitionRunning,
            tryFallbackToFfmpeg = {
                val mimeType = decoderFallbackCoordinator.tryRecover(error)
                if (mimeType != null) {
                    fallbackRendererName = (error as? ExoPlaybackException)?.rendererName
                    fallbackMimeType = mimeType
                    true
                } else {
                    false
                }
            }
        )
        when (action) {
            PlaybackRecoveryAction.FLOAT_FALLBACK -> {
                // Float output must never be the reason a track does not play.
                Timber.tag("DualPlayerEngine").w(
                    error,
                    "Float output failed (%s); using the standard output for this session",
                    error.errorCodeName
                )
                recoverByRebuilding(error, "Float output fallback (${error.errorCodeName})")
            }
            PlaybackRecoveryAction.FFMPEG_FALLBACK -> {
                // The platform codec started and then failed, which Media3's decoder fallback
                // does not cover. Rebuild at the same position so FFmpeg decodes this format
                // from now on.
                Timber.tag("DualPlayerEngine").w(
                    error,
                    "Platform decoder (%s) failed for %s (code=%d); falling back to FFmpeg",
                    fallbackRendererName,
                    fallbackMimeType,
                    error.errorCode
                )
                recoverByRebuilding(error, "Platform decoder fallback to FFmpeg for $fallbackMimeType")
            }
            PlaybackRecoveryAction.OFFLOAD_FALLBACK -> {
                Timber.tag("DualPlayerEngine").w(error, "Audio offload failed (%s); falling back", error.errorCodeName)
                decoderFallbackCoordinator.markRecovering(error)
                scope.launch {
                    if (!isReleased) {
                        disableAudioOffloadForSession(
                            reason = "Playback error (${error.errorCodeName})",
                            preserveExactPosition = true
                        )
                    }
                }
            }
            PlaybackRecoveryAction.TRANSIENT_AUDIO_TRACK -> {
                Timber.tag("DualPlayerEngine").w(error, "Transient AudioTrack error (%s); retrying", error.errorCodeName)
                recoverByRebuilding(error, "Transient AudioTrack recovery (${error.errorCodeName})")
            }
            PlaybackRecoveryAction.NONE -> Unit
        }
    }

    /** Output mode the master player was built with; see [effectiveAudioOutputModeFor]. */
    private var builtOutputMode = AudioOutputMode.SYSTEM_DEFAULT
    private var auxiliaryOutputMode = AudioOutputMode.SYSTEM_DEFAULT
    private val errorRecoveryState = PlaybackErrorRecoveryState()
    private var timeStretchRequested = false
    /** Speed/pitch a float player was asked for and could not play; its replacement starts with it. */
    private var pendingTimeStretch: PlaybackParameters? = null
    private var outputModeJob: Job? = null
    private val effectiveAudioOutputMode: AudioOutputMode
        get() = effectiveAudioOutputModeFor(
            audioOutputMode,
            errorRecoveryState.floatOutputFailed,
            timeStretchRequested
        )

    private data class PlayerRebuildState(
        val mediaItems: List<MediaItem>,
        val currentIndex: Int,
        val positionMs: Long,
        val playWhenReady: Boolean,
        val repeatMode: Int,
        val shuffleModeEnabled: Boolean,
        val volume: Float,
        val pauseAtEndOfMediaItems: Boolean,
        val playbackParameters: PlaybackParameters,
        val promotedPresentedAuxiliary: Boolean
    )

    /** Called for each failed try to load the current cloud song while it can't play without it. */
    fun setOnWaitingForServerListener(listener: () -> Unit) {
        onWaitingForServerListener = listener
    }

    fun setOnPlayerAboutToBeReleasedListener(listener: (Player) -> Unit) {
        onPlayerAboutToBeReleasedListener = listener
    }

    /** From the service, which also gives the presented player that speed. */
    fun setSongSpeedProvider(provider: (mediaId: String?) -> Float) {
        songSpeedProvider = provider
    }

    /** The speed the song with this media id is going to play at. */
    fun songSpeed(mediaId: String?): Float = songSpeedProvider(mediaId)
    
    private val _activeAudioSessionId = MutableStateFlow(0)
    val activeAudioSessionId: StateFlow<Int> = _activeAudioSessionId.asStateFlow()

    private val _activeDecoderInfo = MutableStateFlow<ActiveDecoderInfo?>(null)
    val activeDecoderInfo: StateFlow<ActiveDecoderInfo?> = _activeDecoderInfo.asStateFlow()
    private var auxiliaryDecoderInfo: ActiveDecoderInfo? = null

    /**
     * Whether ExoPlayer audio offload is currently enabled for this session. Exposed
     * read-only for the diagnostic performance report.
     */
    val isAudioOffloadEnabled: Boolean
        get() = audioOffloadEnabledForCurrentMode

    /** Lightweight, allocation-cheap snapshot of the live audio format, for diagnostics. */
    data class AudioFormatSnapshot(
        val sampleMimeType: String?,
        val sampleRate: Int,
        val channelCount: Int,
        val pcmEncoding: Int,
        val bitrate: Int
    )

    /** Returns the current master-player audio format, or null when nothing is decoding. */
    fun currentAudioFormatSnapshot(): AudioFormatSnapshot? {
        if (!::playerA.isInitialized) return null
        val format = playerA.audioFormat ?: return null
        fun Int.orZero() = if (this == Format.NO_VALUE) 0 else this
        val bitrate = when {
            format.averageBitrate != Format.NO_VALUE -> format.averageBitrate
            format.peakBitrate != Format.NO_VALUE -> format.peakBitrate
            else -> 0
        }
        return AudioFormatSnapshot(
            sampleMimeType = format.sampleMimeType,
            sampleRate = format.sampleRate.orZero(),
            channelCount = format.channelCount.orZero(),
            pcmEncoding = format.pcmEncoding.orZero(),
            bitrate = bitrate
        )
    }

    private var sharedAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private val audioManager: AudioManager by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var audioFocusRequest: AudioFocusRequest? = null
    /** False from a focus loss until the focus is back, although [audioFocusRequest] still waits for it. */
    private var hasAudioFocus = false
    /** Playback goes on once the focus is back. Only while nobody has paused or started it since. */
    private var isFocusLossPause = false
    private var lastPlayWhenReadyAtMs: Long = 0L
    private var lastPlayingAtMs: Long = 0L
    private var lastSeekAtMs: Long = 0L
    private var lastTransitionFinishedAtMs: Long = 0L
    private var lastMediaItemTransitionAtMs: Long = 0L
    private var lastQueueEditAtMs: Long = 0L

    /**
     * Set by ReplayGainProcessor once the volume of the song that fades in is known, so that the
     * fade ends there without a jump. Reset to null after each transition.
     */
    var incomingTrackReplayGainVolume: Float? = null

    /** Master volume (ReplayGain or user) captured when a crossfade starts; null otherwise. */
    private var volumeBeforeTransition: Float? = null

    /** Where the incoming song's volume ends up: the outgoing one's until it has its own. */
    private val incomingVolume: Float
        get() = (incomingTrackReplayGainVolume ?: volumeBeforeTransition ?: 1f).coerceIn(0f, 1f)

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                Timber.tag("TransitionDebug").d("AudioFocus LOSS. Pausing.")
                isFocusLossPause = false
                endHold.clear()
                playerA.playWhenReady = false
                playerB?.playWhenReady = false
                abandonAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                Timber.tag("TransitionDebug").d("AudioFocus LOSS_TRANSIENT. Pausing.")
                hasAudioFocus = false
                val auxiliaryPlayer = playerB
                // A pause that still fades out has been decided already.
                isFocusLossPause = _sessionFade.value?.toPause != true && shouldResumeAfterTransientAudioFocusLoss(
                    // Held at its end for a crossfade, the master still counts as playing.
                    masterPlayWhenReady = playerA.playWhenReady || endHold.isHeld,
                    masterIsPlaying = playerA.isPlaying,
                    transitionRunning = transitionRunning,
                    auxiliaryPlayWhenReady = auxiliaryPlayer?.playWhenReady == true,
                    auxiliaryIsPlaying = auxiliaryPlayer?.isPlaying == true
                )
                endHold.clear()
                playerA.playWhenReady = false
                auxiliaryPlayer?.playWhenReady = false
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                Timber.tag("TransitionDebug").d("AudioFocus GAIN. Resuming if paused by loss.")
                hasAudioFocus = true
                if (isFocusLossPause) {
                    isFocusLossPause = false
                    playerA.playWhenReady = true
                    // Before it is presented, the incoming player must not start its song unheard.
                    if (crossfade.presentsIncoming) playerB?.playWhenReady = true
                }
            }
        }
    }

    private val masterPlayerListener = object : Player.Listener, AnalyticsListener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            holdCpuForSleepTimer()
            endHold.onPlayWhenReadyChanged(
                playWhenReady,
                reason,
                pauseIsWanted = _sleepTimerHold.value.pauseAtEndOfCurrentItem ||
                    _sessionFade.value?.toPause == true
            )
            if (playWhenReady) {
                lastPlayWhenReadyAtMs = SystemClock.elapsedRealtime()
                isFocusLossPause = false
                requestAudioFocus()
                scheduleAudioOffloadFallbackIfNeeded(playerA)
            } else {
                cancelAudioOffloadFallback()
                // A crossfade's outgoing player also pauses at its end, but by then the
                // incoming one is the track the sleep timer is waiting on.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    _sleepTimerHold.value.pauseAtEndOfCurrentItem &&
                    !transitionRunning
                ) {
                    onPausedAtEndOfItemListeners.toList().forEach { it() }
                }
                // The crossfade was called off while this pause was still on its way from the
                // playback thread, so nothing else is going to resume it.
                if (!transitionPauseAtEnd && !transitionRunning) resumeIfHeldAtEnd()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                lastPlayingAtMs = SystemClock.elapsedRealtime()
                cancelAudioOffloadFallback()
                errorRecoveryState.onPlaybackStarted()
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            // Float players bounce speed requests back to 1x; they report through
            // onFloatTimeStretchRequested instead.
            if (builtOutputMode.usesFloatOutput) return
            val stretched = isTimeStretched(playbackParameters)
            if (timeStretchRequested == stretched) return
            timeStretchRequested = stretched
            scheduleOutputModeRebuild()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != 0 && _activeAudioSessionId.value != audioSessionId) {
                _activeAudioSessionId.value = audioSessionId
                Timber.tag("TransitionDebug").d("Master audio session changed: %d", audioSessionId)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                cancelNext()
            }
            onMasterTrackChanged(mediaItem)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                lastQueueEditAtMs = SystemClock.elapsedRealtime()
                refreshQueueSnapshotFromMaster()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            holdCpuForSleepTimer()
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    val now = SystemClock.elapsedRealtime()
                    val timeSincePlayingMs = now - lastPlayingAtMs
                    val timeSinceSeekMs = now - lastSeekAtMs
                    val timeSinceTransitionMs = now - lastTransitionFinishedAtMs
                    val timeSinceMediaItemTransitionMs = now - lastMediaItemTransitionAtMs
                    val isPostSeekBuffering = lastSeekAtMs > 0L && timeSinceSeekMs < 1_500L
                    val isPostTransitionBuffering = lastTransitionFinishedAtMs > 0L &&
                        timeSinceTransitionMs < POST_TRANSITION_OFFLOAD_GUARD_MS
                    val isPostMediaItemTransition = lastMediaItemTransitionAtMs > 0L &&
                        timeSinceMediaItemTransitionMs < 2_000L
                    val isPostQueueEditBuffering = lastQueueEditAtMs > 0L &&
                        now - lastQueueEditAtMs < POST_QUEUE_EDIT_OFFLOAD_GUARD_MS
                    if (shouldDisableAudioOffloadOnEarlyBuffering(
                            audioOffloadEnabled = audioOffloadEnabledForCurrentMode,
                            transitionRunning = transitionRunning,
                            lastPlayingAtMs = lastPlayingAtMs,
                            timeSincePlayingMs = timeSincePlayingMs,
                            isPostSeekBuffering = isPostSeekBuffering,
                            isPostTransitionBuffering = isPostTransitionBuffering,
                            isPostMediaItemTransition = isPostMediaItemTransition,
                            isPostQueueEditBuffering = isPostQueueEditBuffering
                        )
                    ) {
                        disableAudioOffloadForSession(
                            reason = "HAL offload reset detected: STATE_BUFFERING after ${timeSincePlayingMs}ms of playback"
                        )
                    } else {
                        scheduleAudioOffloadFallbackIfNeeded(playerA)
                    }
                }
                Player.STATE_READY -> scheduleAudioOffloadFallbackIfNeeded(playerA)
                Player.STATE_IDLE -> cancelAudioOffloadFallback()
                Player.STATE_ENDED -> {
                    cancelAudioOffloadFallback()
                    // Posted, so every listener still sees the song that ended (listening
                    // stats, scrobbles) before the queue moves back to its start.
                    if (endedQueueShouldRestart()) scope.launch { restartEndedQueue() }
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                lastSeekAtMs = SystemClock.elapsedRealtime()
            }
            // The song is no longer at the point its crossfade was due.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && crossfade == CrossfadeState.WAITING) {
                cancelNext()
            }
        }
    }

    /** What every new song on the master needs, whether it moved on itself or a crossfade ended. */
    private fun onMasterTrackChanged(mediaItem: MediaItem?) {
        lastMediaItemTransitionAtMs = SystemClock.elapsedRealtime()
        cancelAudioOffloadFallback()
        errorRecoveryState.onTrackChanged(mediaItem?.mediaId)
        applyWakeMode()
        triggerAdjacentPreResolution()
    }

    private fun addMasterPlayerListeners(player: ExoPlayer) {
        player.addListener(masterPlayerListener)
        player.addAnalyticsListener(masterPlayerListener)
    }

    private fun removeMasterPlayerListeners(player: ExoPlayer) {
        player.removeListener(masterPlayerListener)
        player.removeAnalyticsListener(masterPlayerListener)
    }

    fun addPlayerSwapListener(listener: (Player) -> Unit) {
        onPlayerSwappedListeners.add(listener)
    }

    fun removePlayerSwapListener(listener: (Player) -> Unit) {
        onPlayerSwappedListeners.remove(listener)
    }

    fun addTransitionDisplayPlayerListener(listener: (Player) -> Unit) {
        onTransitionDisplayPlayerListeners.add(listener)
    }

    fun removeTransitionDisplayPlayerListener(listener: (Player) -> Unit) {
        onTransitionDisplayPlayerListeners.remove(listener)
    }

    fun addTransitionFinishedListener(listener: () -> Unit) {
        onTransitionFinishedListeners.add(listener)
    }

    /**
     * Notifies the engine that an external caller (UI seek, etc.) is about to issue a
     * seek through the MediaController. Used to mark the upcoming STATE_BUFFERING as
     * seek-driven so the HAL-reset heuristic does not trigger a player rebuild that
     * would race with the in-flight seek command.
     *
     * Setting this here (synchronously, before the seek dispatches) is more reliable
     * than waiting for onPositionDiscontinuity, which is delivered on the next event
     * batch and can race with onPlaybackStateChanged on some Media3 versions.
     */
    fun notifyExternalSeekInitiated() {
        lastSeekAtMs = SystemClock.elapsedRealtime()
    }

    fun removeTransitionFinishedListener(listener: () -> Unit) {
        onTransitionFinishedListeners.remove(listener)
    }

    val masterPlayer: Player
        get() {
            initialize()
            return playerA
        }

    /** The master player, or null before it has been built. Unlike [masterPlayer] this never builds it. */
    val masterPlayerOrNull: Player?
        get() = if (::playerA.isInitialized && !isReleased) playerA else null

    /** The player the session presents: the incoming one from the start of a fade, else the master. */
    val presentedPlayer: Player
        get() {
            initialize()
            return presentedExoPlayer
        }

    private val presentedExoPlayer: ExoPlayer
        get() = playerB?.takeIf { crossfade.presentsIncoming } ?: playerA

    fun isTransitionRunning(): Boolean = transitionRunning

    /**
     * Media id of the song about to be put in the player at a position of its own, even if that is
     * its beginning: a restored queue, a bookmark. LongAudioResumeController leaves its start alone
     * and clears this with the next song.
     */
    var songWithOwnPosition: String? = null

    /** Whether a crossfade got as far as making the incoming song the current one. */
    val isIncomingPresented: Boolean get() = crossfade.presentsIncoming

    /**
     * Opens the file of the song with the MediaStore id [songId] again after it was rewritten. A
     * player that has it open goes on at the old byte positions, which is a jump or noise once the
     * tags in front of the audio have another size, or takes the moment the file was empty for its
     * end. The current song continues from where it is after a short gap; it does not count as
     * started again.
     */
    fun reloadSong(songId: Long) {
        scope.launch {
            // Both players are playing then, and either can be the one that stays.
            while (transitionRunning) delay(50)
            if (!::playerA.isInitialized || isReleased) return@launch
            if (preparedTarget?.mediaItem?.isSong(songId) == true) playerB?.openFileAgain()
            if (playerA.hasOpened(songId)) playerA.openFileAgain()
        }
    }

    /**
     * Whether the song is the current one or one of those already loaded ahead: a song is opened as
     * soon as the one before it is loaded to its end, so several short ones can be open at once.
     */
    private fun Player.hasOpened(songId: Long): Boolean {
        if (currentMediaItem?.isSong(songId) == true) return true
        if (bufferedPosition < duration) return false

        val timeline = currentTimeline
        val window = Timeline.Window()
        var index = currentMediaItemIndex
        var bufferedMs = totalBufferedDuration
        if (duration != C.TIME_UNSET) bufferedMs -= duration - currentPosition
        repeat(timeline.windowCount) {
            index = timeline.getNextWindowIndex(index, repeatMode, shuffleModeEnabled)
            if (index == C.INDEX_UNSET) return false
            timeline.getWindow(index, window)
            if (window.mediaItem.isSong(songId)) return true
            val durationMs = window.durationMs
            // Rounding must not hide an open file; opening one again for nothing is a short gap.
            if (durationMs == C.TIME_UNSET || bufferedMs + BUFFER_ROUNDING_MS < durationMs) return false
            bufferedMs -= durationMs
        }
        return false
    }

    private fun MediaItem.isSong(songId: Long): Boolean =
        mediaId == songId.toString() ||
            mediaStoreAudioId(mediaId.removePrefix(SongSource.EXTERNAL_ID_PREFIX)) == songId

    private fun ExoPlayer.openFileAgain() {
        if (playbackState == Player.STATE_IDLE) return
        val hasEnded = playbackState == Player.STATE_ENDED
        val positionMs = currentPosition
        stop()
        // Stopping goes back to the last position the playback thread reported, which is an old one
        // while audio offload lets it sleep. A song that ended is not sought: that plays it again.
        if (!hasEnded) seekTo(positionMs)
        prepare()
    }

    /** Warms the cloud songs next to the current one, so that a skip to them starts quickly. */
    fun triggerAdjacentPreResolution() {
        if (!::playerA.isInitialized) return
        preResolutionJob?.cancel()
        preResolutionJob = scope.launch {
            delay(PRE_RESOLUTION_DELAY_MS)
            val cloudUris = listOf(playerA.nextMediaItemIndex, playerA.previousMediaItemIndex)
                .filter { it != C.INDEX_UNSET }
                .mapNotNull { playerA.getMediaItemAt(it).localConfiguration?.uri }
                // YouTube is not contacted for a queue that was only restored.
                .filter { it.scheme in CLOUD_PROXY_SCHEMES && (it.scheme != YouTubeIds.SCHEME || playerA.playWhenReady) }
            for (uri in cloudUris) {
                try {
                    resolveCloudUri(uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag("DualPlayerEngine").w(e, "Pre-resolution error")
                }
            }
        }
    }

    fun getAudioSessionId(): Int = if (::playerA.isInitialized) playerA.audioSessionId else 0

    private var isReleased = false

    fun initialize() {
        if (!isReleased && ::playerA.isInitialized && playerA.applicationLooper.thread.isAlive) return
        if (scope.coroutineContext[Job]?.isActive != true) {
            scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        }

        if (::playerA.isInitialized) {
            removeMasterPlayerListeners(playerA)
            onPlayerAboutToBeReleasedListener?.invoke(playerA)
            try { playerA.release() } catch (e: Exception) { }
        }
        playerB?.let { try { it.release() } catch (e: Exception) { } }
        playerB = null
        outputModeJob?.cancel()
        timeStretchRequested = false
        pendingTimeStretch = null
        offloadTimeStretchJob?.cancel()
        offloadMustTimeStretch = false
        errorRecoveryState.resetTransient()

        builtOutputMode = effectiveAudioOutputMode
        playerA = buildPlayer()

        addMasterPlayerListeners(playerA)

        audioEffectsOffloadJob?.cancel()
        audioEffectsOffloadJob = scope.launch {
            // Load persisted offload-broken marker off the main thread so construction never stalls.
            val knownBroken = withContext(Dispatchers.IO) { isAudioOffloadKnownBrokenOnThisBuild() }
            if (knownBroken && audioOffloadEnabled) {
                audioOffloadEnabled = false
                refreshAudioOffloadPreferences()
            }
            combine(equalizerManager.anyEffectOn, equalizerManager.isBeingEdited, ::Pair)
                .collect { (anyEffectOn, isBeingEdited) ->
                    effectsNeedPcm = anyEffectOn || (isBeingEdited && effectsNeedPcm)
                    refreshAudioOffloadPreferences()
                }
        }
        registerBluetoothOffloadMonitor()

        _activeAudioSessionId.value = playerA.audioSessionId
        isReleased = false
        queueSnapshot = emptyList()
        preparedTarget = null
        endHold.clear()
    }

    /** Paused until Android gives the audio focus (back), for example after a call. */
    val isWaitingForAudioFocus: Boolean get() = isFocusLossPause

    private fun requestAudioFocus() {
        if (hasAudioFocus) return

        val request = audioFocusRequest ?: buildAudioFocusRequest()
        val result = audioManager.requestAudioFocus(request)
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                audioFocusRequest = request
                hasAudioFocus = true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                audioFocusRequest = request
                isFocusLossPause = true
                playerA.playWhenReady = false
                if (transitionRunning) playerB?.playWhenReady = false
            }
            else -> {
                Timber.tag("TransitionDebug").w("AudioFocus Request Failed: $result")
                playerA.playWhenReady = false
            }
        }
    }

    private fun buildAudioFocusRequest(): AudioFocusRequest {
        val attributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        return AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .setAcceptsDelayedFocusGain(true)
            .build()
    }

    private fun abandonAudioFocus() {
        hasAudioFocus = false
        audioFocusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
            audioFocusRequest = null
        }
    }

    private fun scheduleAudioOffloadFallbackIfNeeded(player: ExoPlayer) {
        cancelAudioOffloadFallback()
        if (!audioOffloadEnabledForCurrentMode || transitionRunning || !player.playWhenReady || player.isPlaying) return
        if (!isLikelyLocalMedia(player.currentMediaItem)) return

        val watchedMediaId = player.currentMediaItem?.mediaId ?: return
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return
        bufferingFallbackJob = scope.launch {
            delay(AUDIO_OFFLOAD_STALL_FALLBACK_MS)

            val currentMediaId = player.currentMediaItem?.mediaId
            val shouldFallback = shouldTriggerAudioOffloadStallFallback(
                audioOffloadEnabled = audioOffloadEnabledForCurrentMode,
                transitionRunning = transitionRunning,
                isCurrentMasterPlayer = player === playerA,
                mediaIdMatches = currentMediaId == watchedMediaId,
                playbackState = player.playbackState,
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                playbackSuppressionReason = player.playbackSuppressionReason
            )
            if (!shouldFallback) return@launch

            // The offload output never started. Remember it for this OS build so the next
            // app start begins on the PCM path instead of paying the stall again.
            rememberAudioOffloadBrokenOnThisBuild()
            disableAudioOffloadForSession(
                reason = "Local media did not produce audio for " +
                    "${AUDIO_OFFLOAD_STALL_FALLBACK_MS}ms (state=${player.playbackState})"
            )
        }
    }

    private fun cancelAudioOffloadFallback() {
        bufferingFallbackJob?.cancel()
        bufferingFallbackJob = null
    }

    private fun isLikelyLocalMedia(mediaItem: MediaItem?): Boolean {
        val scheme = mediaItem?.localConfiguration?.uri?.scheme?.lowercase()
        return scheme == null || scheme in LOCAL_MEDIA_SCHEMES
    }

    private fun wakeModeFor(mediaItem: MediaItem?): Int {
        val scheme = mediaItem?.localConfiguration?.uri?.scheme?.lowercase()
        return if (scheme != null && scheme in REMOTE_MEDIA_SCHEMES) {
            C.WAKE_MODE_NETWORK
        } else {
            C.WAKE_MODE_LOCAL
        }
    }

    private fun shouldDisableAudioOffloadByDefault(): Boolean {
        return shouldDisableAudioOffloadByDefaultForDevice(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            hardware = Build.HARDWARE,
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    private fun isAudioOffloadKnownBrokenOnThisBuild(): Boolean =
        isAudioOffloadMarkedBroken(
            storedBuildFingerprint = runCatching {
                offloadHealthPrefs.getString(KEY_OFFLOAD_STALLED_BUILD, null)
            }.getOrNull(),
            currentBuildFingerprint = Build.FINGERPRINT
        )

    private fun rememberAudioOffloadBrokenOnThisBuild() {
        runCatching {
            offloadHealthPrefs.edit().putString(KEY_OFFLOAD_STALLED_BUILD, Build.FINGERPRINT).apply()
        }
    }

    private fun disableAudioOffloadForSession(reason: String, preserveExactPosition: Boolean = false) {
        if (!audioOffloadEnabledForCurrentMode) return
        if (transitionRunning) {
            Timber.tag("DualPlayerEngine").w("Skipping offload fallback during active transition. %s", reason)
            return
        }

        audioOffloadEnabled = false
        PerformanceMetrics.recordOffloadFallback(reason, SystemClock.elapsedRealtime())
        rebuildPlayersPreservingMasterState(
            logMessage = "Audio offload disabled for current session. $reason",
            preserveExactPosition = preserveExactPosition
        )
    }

    /**
     * Retries the failed item at the same position on rebuilt players. [error] is reported as
     * recovering, so the service neither skips the item nor shows it.
     */
    private fun recoverByRebuilding(error: PlaybackException, logMessage: String) {
        decoderFallbackCoordinator.markRecovering(error)
        scope.launch {
            if (!isReleased) {
                rebuildPlayersPreservingMasterState(logMessage, preserveExactPosition = true)
            }
        }
    }

    /** A float player was asked for [parameters]. Called on its playback thread. */
    private fun onFloatTimeStretchRequested(parameters: PlaybackParameters) {
        scope.launch {
            if (isReleased || !builtOutputMode.usesFloatOutput) return@launch
            val stretched = isTimeStretched(parameters)
            pendingTimeStretch = parameters.takeIf { stretched }
            if (timeStretchRequested == stretched) return@launch
            timeStretchRequested = stretched
            scheduleOutputModeRebuild()
        }
    }

    /** Rebuilds the players once the mode they were built with is no longer the effective one. */
    private fun scheduleOutputModeRebuild() {
        outputModeJob?.cancel()
        if (!::playerA.isInitialized || isReleased) return
        if (builtOutputMode == effectiveAudioOutputMode) return
        outputModeJob = scope.launch {
            delay(OUTPUT_MODE_REBUILD_DEBOUNCE_MS)
            while (transitionRunning) delay(50)
            if (isReleased || builtOutputMode == effectiveAudioOutputMode) return@launch
            rebuildPlayersPreservingMasterState(
                "Output mode ${effectiveAudioOutputMode.storageKey} for requested ${audioOutputMode.storageKey}",
                preserveExactPosition = true
            )
        }
    }

    private fun rebuildPlayersPreservingMasterState(
        logMessage: String,
        preserveExactPosition: Boolean = false
    ) {
        val wasIdle = presentedExoPlayer.playbackState == Player.STATE_IDLE
        val state = capturePlayerRebuildState(preserveExactPosition)
        // A float player reports 1x after refusing a speed change; the replacement plays it.
        val playbackParameters = pendingTimeStretch ?: state.playbackParameters
        pendingTimeStretch = null
        outputModeJob?.cancel()
        endHold.clear()
        cancelTransitionForPlayerRebuild()
        cancelAudioOffloadFallback()

        removeMasterPlayerListeners(playerA)
        onPlayerAboutToBeReleasedListener?.invoke(playerA)
        playerA.release()
        playerB?.release()
        playerB = null

        builtOutputMode = effectiveAudioOutputMode
        playerA = buildPlayer()

        addMasterPlayerListeners(playerA)
        playerA.volume = state.volume
        playerA.pauseAtEndOfMediaItems =
            state.pauseAtEndOfMediaItems || _sleepTimerHold.value.pauseAtEndOfCurrentItem
        playerA.playbackParameters = playbackParameters

        if (state.mediaItems.isNotEmpty()) {
            playerA.setMediaItems(state.mediaItems, state.currentIndex, state.positionMs)
            playerA.repeatMode = state.repeatMode
            playerA.shuffleModeEnabled = state.shuffleModeEnabled
            // Play prepares a queue that was only restored; until then nobody contacts YouTube.
            val waitsForPlay = wasIdle && !state.playWhenReady &&
                state.mediaItems.any { it.localConfiguration?.uri?.scheme == YouTubeIds.SCHEME }
            if (!waitsForPlay) playerA.prepare()
            playerA.playWhenReady = state.playWhenReady
            applyWakeMode()
        }

        _activeAudioSessionId.value = playerA.audioSessionId
        onPlayerSwappedListeners.forEach { it(playerA) }
        if (state.promotedPresentedAuxiliary) {
            lastTransitionFinishedAtMs = SystemClock.elapsedRealtime()
            onTransitionFinishedListeners.forEach { it() }
        }

        Timber.tag("DualPlayerEngine").d(logMessage)
    }

    private fun capturePlayerRebuildState(preserveExactPosition: Boolean): PlayerRebuildState {
        val useIncomingPlayer = crossfade.presentsIncoming
        val sourcePlayer = presentedExoPlayer
        val heldAtEnd = !useIncomingPlayer && endHold.isHeld
        val sessionFade = _sessionFade.value
        val mediaItemCount = sourcePlayer.mediaItemCount
        val mediaItems = ArrayList<MediaItem>(mediaItemCount)
        for (i in 0 until mediaItemCount) mediaItems.add(sourcePlayer.getMediaItemAt(i))
        val currentIndex = sourcePlayer.currentMediaItemIndex.coerceIn(
            minimumValue = 0,
            maximumValue = (mediaItemCount - 1).coerceAtLeast(0)
        )
        val positionMs = if (useIncomingPlayer || preserveExactPosition) {
            sourcePlayer.currentPosition.coerceAtLeast(0L)
        } else {
            sourcePlayer.currentPosition.takeIf { it > 5_000L } ?: 0L
        }
        val transitionWasRunning = transitionRunning
        val stableVolume = if (useIncomingPlayer) incomingVolume else settledMasterVolume()

        return PlayerRebuildState(
            mediaItems = mediaItems,
            currentIndex = currentIndex,
            positionMs = positionMs,
            // A pause that is still fading out has been decided already.
            playWhenReady = (sourcePlayer.playWhenReady || heldAtEnd) && sessionFade?.toPause != true,
            repeatMode = sourcePlayer.repeatMode,
            shuffleModeEnabled = sourcePlayer.shuffleModeEnabled,
            volume = stableVolume,
            pauseAtEndOfMediaItems = if (transitionWasRunning || heldAtEnd) {
                false
            } else {
                sourcePlayer.pauseAtEndOfMediaItems
            },
            playbackParameters = sourcePlayer.playbackParameters,
            promotedPresentedAuxiliary = useIncomingPlayer
        )
    }

    private fun cancelTransitionForPlayerRebuild() {
        preparedTarget = null
        if (!transitionRunning) return

        invalidateActiveTransition()
        incomingTrackReplayGainVolume = null
        if (::playerA.isInitialized) {
            restoreVolumeBeforeTransition()
            setPauseAtEndOfMediaItems(false)
        }
        Timber.tag("TransitionDebug").d("Cancelled active transition before rebuilding players.")
    }

    private fun invalidateActiveTransition() {
        transitionRunTracker.invalidate()
        transitionJob?.cancel()
        transitionJob = null
        crossfade = CrossfadeState.IDLE
    }

    /**
     * Returns a load control tuned to the device's RAM tier.
     *
     * Low-RAM devices ([ActivityManager.isLowRamDevice]) receive halved buffer ceilings
     * to prevent memory pressure when both players co-exist during a crossfade.
     */
    private fun buildAdaptiveLoadControl(nextSongPlaysElsewhere: () -> Boolean): CrossfadeLoadControl {
        val isLowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
            .isLowRamDevice
        return CrossfadeLoadControl(
            minBufferMs = if (isLowRam) 15_000 else 30_000,
            maxBufferMs = if (isLowRam) 30_000 else 60_000,
            nextSongPlaysElsewhere = nextSongPlaysElsewhere
        )
    }

    /**
     * Returns the process-wide audio session id every player is pinned to, generating it on first
     * use, or `null` when the platform refuses to allocate one (then ExoPlayer keeps its
     * per-instance behaviour).
     */
    private fun sharedAudioSessionIdOrNull(): Int? {
        if (sharedAudioSessionId == C.AUDIO_SESSION_ID_UNSET) {
            sharedAudioSessionId = try {
                audioManager.generateAudioSessionId()
            } catch (e: Exception) {
                Timber.tag("DualPlayerEngine").w(e, "Failed to generate a shared audio session id")
                AudioManager.ERROR
            }
        }
        return sharedAudioSessionId.takeIf {
            it != AudioManager.ERROR && it != C.AUDIO_SESSION_ID_UNSET
        }
    }

    private fun buildPlayer(): ExoPlayer {
        // Decoder selection happens on the playback thread. Keep it tied to this player's sink
        // even while a mode change is rebuilding the players.
        val outputMode = effectiveAudioOutputMode
        val effects = equalizerManager.createPlayerEffects()
        val mediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val decoderInfos = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )

            AudioDecoderPolicy.selectPlatformDecoders(mimeType, decoderInfos, outputMode)
        }
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink {
                val sink = if (outputMode.usesUnmodifiedMedia3AudioSink) {
                    // Android's audio policy may
                    // grant a DIRECT thread for a compatible device/format, or safely fall back
                    // to the mixed path. This deliberately does not promise exclusive output.
                    DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                        .setAudioProcessorChain(musicAudioProcessorChain())
                        .build()
                } else if (
                    outputMode == AudioOutputMode.BIT_PERFECT_USB &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ) {
                    // Float hi-res input bypasses the processor chain, and nothing in it changes
                    // samples at normal speed unless silence is skipped.
                    DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(true)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                        .setAudioOutputProvider(BitPerfectUsbAudioOutputProvider(context))
                        .setAudioProcessorChain(musicAudioProcessorChain())
                        .build()
                } else {
                    val defaultSink = DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(outputMode.usesFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                        .setAudioOutputProvider(
                            ResponsiveAudioOutputProvider(
                                AudioTrackAudioOutputProvider.Builder(context).build(),
                                equalizerManager.isBeingEdited
                            )
                        )
                        .setAudioProcessorChain(musicAudioProcessorChain(HiResSampleRateCapAudioProcessor()))
                        .build()
                    if (outputMode == AudioOutputMode.PCM_FLOAT) {
                        // Float output skips the time-stretching processors, so speed and pitch
                        // changes are handed to the engine to play on a 16-bit player instead.
                        object : ForwardingAudioSink(defaultSink) {
                            override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
                                onFloatTimeStretchRequested(playbackParameters)
                                super.setPlaybackParameters(playbackParameters)
                            }
                        }
                    } else {
                        defaultSink
                    }
                }
                // Effects pass PCM through untouched while off, so DIRECT stays unmodified then.
                return EqualizerAudioSink(
                    sink,
                    effects.settings,
                    downmixSurround = !outputMode.keepsSurround,
                    downmixLevel = { surroundDownmix.level.value },
                    visualizerTap = visualizerTap.newPlayerTap()
                )
            }

            override fun buildVideoRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: ArrayList<Renderer>
            ) {
            }

            override fun buildTextRenderers(
                context: Context,
                eventListener: androidx.media3.exoplayer.text.TextOutput,
                outputLooper: android.os.Looper,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
            }

            override fun buildCameraMotionRenderers(
                context: Context,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
            }
        }.setEnableAudioFloatOutput(outputMode.usesFloatOutput)
         .setMediaCodecSelector(mediaCodecSelector)
         .setEnableDecoderFallback(true)
         .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        // Internet radio streams may redirect between http and https; SafeHttpDataSource validates
        // every hop and DNS resolution against private/loopback ranges while allowing our own
        // CloudStreamProxy loopback ports.
        val httpDataSourceFactory = SafeHttpDataSource.Factory(
            baseClientProvider = { okHttpClientProvider.get() },
            isAllowedLoopbackUri = { uri ->
                (navidromeProxyCreated && navidromeStreamProxyProvider.get().isProxyUri(uri)) ||
                    (jellyfinProxyCreated && jellyfinStreamProxyProvider.get().isProxyUri(uri)) ||
                    (youTubeProxyCreated && youTubeStreamProxyProvider.get().isProxyUri(uri))
            },
        )
        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val resolvingFactory = DataSource.Factory {
            val playId = lastPlayId.incrementAndGet()
            ResolvingDataSource(
                dataSourceFactory.createDataSource(),
                CloudSourceResolver(::findDownloadedCopy) { uri -> resolveStreamForLoad(uri, playId) }
            )
        }
        val extractorsFactory = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            // AAC transcodes from Subsonic servers arrive as raw ADTS, unseekable without this.
            .setAdtsExtractorFlags(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
            .setFlacExtractorFlags(FlacExtractor.FLAG_DISABLE_ID3_METADATA)

        lateinit var builtPlayer: ExoPlayer
        val nextSongPlaysElsewhere = { leavesNextSongToOtherPlayer(builtPlayer) }
        val loadControl = buildAdaptiveLoadControl(nextSongPlaysElsewhere)

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(
                CloudAwareMediaSourceFactory(
                    cloud = DefaultMediaSourceFactory(resolvingFactory, SongLengthExtractorsFactory(extractorsFactory))
                        .setLoadErrorHandlingPolicy(CloudLoadErrorPolicy()),
                    other = DefaultMediaSourceFactory(resolvingFactory, extractorsFactory),
                    isHeldBack = nextSongPlaysElsewhere
                )
            )
            .setLoadControl(loadControl)
            .build().also { builtPlayer = it }.apply {
            effects.follow(this)
            if (!outputMode.usesUnmodifiedMedia3AudioSink) {
                sharedAudioSessionIdOrNull()?.let { setAudioSessionId(it) }
            }
            addListener(UnsupportedAudioListener(this))
            // Registered at creation time so recovery always runs before MusicService/MediaSession
            // listeners, even after crossfade promotion of playerB.
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    handleActivePlayerError(this@apply, error)
                }
            })
            // Also from creation on: the incoming player's decoder starts before it is the master.
            addAnalyticsListener(object : AnalyticsListener {
                override fun onLoadError(
                    eventTime: AnalyticsListener.EventTime,
                    loadEventInfo: LoadEventInfo,
                    mediaLoadData: MediaLoadData,
                    error: IOException,
                    wasCanceled: Boolean
                ) {
                    val isWaiting = playWhenReady && playbackState == Player.STATE_BUFFERING
                    if (isWaiting && this@apply === presentedExoPlayer && isServerUnreachable(error) &&
                        currentMediaItem?.localConfiguration?.uri?.scheme in CLOUD_PROXY_SCHEMES
                    ) {
                        onWaitingForServerListener()
                    }
                }

                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long
                ) {
                    val info = ActiveDecoderInfo(decoderName, AudioDecoderPolicy.isLikelyHardwareDecoder(decoderName))
                    if (this@apply === playerA) _activeDecoderInfo.value = info else auxiliaryDecoderInfo = info
                    Timber.tag("DualPlayerEngine")
                        .d("Audio decoder initialized: %s (Hardware: %b)", decoderName, info.isHardware)
                    PerformanceMetrics.recordTiming(
                        PerformanceMetrics.Timings.AUDIO_DECODER_INIT, initializationDurationMs
                    )
                }

                override fun onAudioInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?
                ) {
                    PerformanceMetrics.recordPlaybackFormat(
                        channelCount = format.channelCount,
                        sampleRate = format.sampleRate,
                        pcmEncoding = format.pcmEncoding
                    )
                }
            })
            setAudioAttributes(playerAudioAttributes(), false)
            skipSilenceEnabled = this@DualPlayerEngine.skipSilenceEnabled
            applyAudioOffloadPreferences(this)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            // Rebuilt players (offload fallback, output-mode change, crossfade auxiliary)
            // keep the user's chosen output.
            setPreferredAudioDevice(preferredAudioDevice)
            playWhenReady = false
        }
    }

    /** Audio focus is handled here for both players, not by them. */
    private fun playerAudioAttributes(): Media3AudioAttributes = Media3AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .setHapticChannelsMuted(hapticChannelsMuted)
        .build()

    /** The player only resets its audio renderer when this changes anything for the current song. */
    private fun applyAudioOffloadPreferences(player: ExoPlayer) {
        val current = player.trackSelectionParameters
        val updated = current.buildUpon()
            .setAudioOffloadPreferences(
                audioOffloadPreferences(audioOffloadEnabledForCurrentMode, offloadMustTimeStretch)
            )
            .build()
        if (updated == current) return
        // The reset goes on from the last position the playback thread reported, which is an old
        // one while audio offload lets it sleep.
        val positionMs = if (player.isSleepingForOffload) player.currentPosition else null
        player.trackSelectionParameters = updated
        if (positionMs != null) player.seekTo(positionMs)
    }

    /**
     * To be called before the session's player gets [parameters]: an offload HAL may refuse a
     * speed, and Media3 then plays on at 1x as if nothing had been asked. The player's own
     * [PlaybackParameters] cannot tell, they already say 1x again.
     */
    fun onPlaybackParametersRequested(parameters: PlaybackParameters) {
        offloadTimeStretchJob?.cancel()
        val stretched = isTimeStretched(parameters)
        if (offloadMustTimeStretch == stretched) return
        if (stretched) {
            offloadMustTimeStretch = true
            refreshAudioOffloadPreferences()
        } else {
            offloadTimeStretchJob = scope.launch {
                delay(OFFLOAD_RETURN_DELAY_MS)
                offloadMustTimeStretch = false
                refreshAudioOffloadPreferences()
            }
        }
    }

    /** The download of a cloud song, or null to stream it. Runs on ExoPlayer's loading thread. */
    private fun findDownloadedCopy(uri: Uri): Uri? = try {
        runBlocking { cloudOfflineRepository.resolveLocalUri(uri.toString()) }
    } catch (_: InterruptedException) {
        // The load was cancelled, for example by a seek; the next one asks again.
        throw InterruptedIOException()
    } catch (e: Exception) {
        Timber.tag("DualPlayerEngine").w(e, "Offline copy lookup failed")
        null
    }

    /**
     * The proxy address that streams a cloud song. Runs on ExoPlayer's loading thread, where
     * blocking is allowed, so playback doesn't depend on the address being looked up beforehand.
     * [playId] names the data source that loads it, see [YouTubeStreamProxy].
     */
    private fun resolveStreamForLoad(uri: Uri, playId: Long): Uri {
        val resolved = resolveReadyCloudProxyUri(uri, playId) ?: try {
            runBlocking { resolveCloudStream(uri, playId) }
        } catch (_: InterruptedException) {
            throw InterruptedIOException()
        } catch (e: Exception) {
            // Keep loader failures on the IOException path: ExoPlayer treats
            // unexpected RuntimeExceptions from a DataSource as fatal.
            throw IOException("Failed to resolve ${uri.scheme} stream", e)
        }
        // No proxy can serve a raw cloud scheme; fail with a clear cause
        // instead of letting DefaultDataSource report an opaque scheme error.
        if (resolved == null) throw IOException("Could not resolve ${uri.scheme} stream")
        return resolved
    }

    private fun resolveReadyCloudProxyUri(uri: Uri, playId: Long): Uri? {
        val uriString = uri.toString()
        val proxyUrl = when (uri.scheme) {
            "navidrome" -> if (navidromeProxyCreated) {
                navidromeStreamProxyProvider.get()
                    .takeIf { it.isReady() }
                    ?.resolveNavidromeUri(uriString)
            } else {
                null
            }
            "jellyfin" -> if (jellyfinProxyCreated) {
                jellyfinStreamProxyProvider.get()
                    .takeIf { it.isReady() }
                    ?.resolveJellyfinUri(uriString)
            } else {
                null
            }
            YouTubeIds.SCHEME -> if (youTubeProxyCreated) {
                youTubeStreamProxyProvider.get()
                    .takeIf { it.isReady() }
                    ?.urlFor(uriString, playId)
            } else {
                null
            }
            else -> null
        }
        return proxyUrl?.let(Uri::parse)
    }

    private fun getOrCreateAuxiliaryPlayer(): ExoPlayer {
        playerB?.let { return it }
        auxiliaryOutputMode = effectiveAudioOutputMode
        return buildPlayer().also { playerB = it }
    }

    /**
     * Routes this app's playback to [device] (null = follow the system route). Applied to
     * both crossfade players so a transition never jumps back to the default output.
     */
    fun setPreferredAudioDevice(device: android.media.AudioDeviceInfo?) {
        preferredAudioDevice = device
        if (::playerA.isInitialized) playerA.setPreferredAudioDevice(device)
        playerB?.setPreferredAudioDevice(device)
        refreshBluetoothAudioOutputState()
    }

    private fun registerBluetoothOffloadMonitor() {
        unregisterBluetoothOffloadMonitor()
        val callback = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>?) {
                refreshBluetoothAudioOutputState()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>?) {
                refreshBluetoothAudioOutputState()
            }
        }
        bluetoothOffloadDeviceCallback = callback
        runCatching { audioManager.registerAudioDeviceCallback(callback, null) }
        refreshBluetoothAudioOutputState()
    }

    private fun unregisterBluetoothOffloadMonitor() {
        bluetoothRouteCheckJob?.cancel()
        bluetoothRouteCheckJob = null
        bluetoothOffloadDeviceCallback?.let { callback ->
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
        bluetoothOffloadDeviceCallback = null
    }

    private fun refreshBluetoothAudioOutputState() {
        val explicitPreferred = preferredAudioDevice
        bluetoothRouteCheckJob?.cancel()
        bluetoothRouteCheckJob = scope.launch {
            val isBluetoothActive = withContext(Dispatchers.IO) {
                if (explicitPreferred != null) {
                    isBluetoothAudioDeviceType(explicitPreferred.type)
                } else {
                    runCatching {
                        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                            .any { isBluetoothAudioDeviceType(it.type) }
                    }.getOrDefault(false)
                }
            }
            if (bluetoothAudioOutputActive != isBluetoothActive) {
                bluetoothAudioOutputActive = isBluetoothActive
                Timber.tag("DualPlayerEngine").d(
                    "Bluetooth output active=%s; updating offload preferences",
                    isBluetoothActive
                )
                refreshAudioOffloadPreferences()
            }
        }
    }

    /**
     * Arms or releases the pause at the end of the current song that a crossfade needs. Released
     * while the song is already held there, playback goes on: the crossfade is not coming.
     */
    fun setPauseAtEndOfMediaItems(shouldPause: Boolean) {
        transitionPauseAtEnd = shouldPause
        applyPauseAtEndOfMediaItems()
        if (!shouldPause) resumeIfHeldAtEnd()
    }

    private fun resumeIfHeldAtEnd() {
        if (!endHold.release(_sleepTimerHold.value.pauseAtEndOfCurrentItem)) return
        Timber.tag("TransitionDebug").d("No crossfade after all; resuming the song held at its end.")
        playerA.play()
        // Held on the last song, the queue ended while paused, which circular playback ignored.
        if (playerA.playbackState == Player.STATE_ENDED) scope.launch { restartEndedQueue() }
    }

    private fun applyPauseAtEndOfMediaItems() {
        if (::playerA.isInitialized) {
            playerA.pauseAtEndOfMediaItems =
                transitionPauseAtEnd || _sleepTimerHold.value.pauseAtEndOfCurrentItem
        }
    }

    /** Owned by AbLoopController. While set, crossfades and audio offload stay off. */
    fun setAbLoopActive(active: Boolean) {
        if (_abLoopActive.value == active) return
        _abLoopActive.value = active
        refreshAudioOffloadPreferences()
    }

    /** Mirrors the crossfade setting, which keeps audio offload off. */
    fun setCrossfadeEnabled(enabled: Boolean) {
        if (crossfadeEnabled == enabled) return
        crossfadeEnabled = enabled
        // The first song may be loaded before TransitionController has decided how it ends. One
        // that plays has been decided about, and that is not repeated for this.
        if (::playerA.isInitialized && !playerA.isPlaying) nextSongFadesIn = enabled
        refreshAudioOffloadPreferences()
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        if (skipSilenceEnabled == enabled) return
        skipSilenceEnabled = enabled
        if (!::playerA.isInitialized) return
        playerA.skipSilenceEnabled = enabled
        playerB?.skipSilenceEnabled = enabled
        refreshAudioOffloadPreferences()
    }

    /** Owned by RhythmHapticsController: a session effect is attached and needs the PCM path. */
    fun setRhythmHapticsActive(active: Boolean) {
        if (rhythmHapticsActive == active) return
        rhythmHapticsActive = active
        refreshAudioOffloadPreferences()
    }

    /** Owned by VisualizerSession: a visualizer is open and needs the PCM path. */
    fun setVisualizerActive(active: Boolean) {
        if (visualizerActive == active) return
        visualizerActive = active
        refreshAudioOffloadPreferences()
    }

    /**
     * Owned by RhythmHapticsController: Android 15 and later silence its effect on audio that
     * mutes haptic channels. Off by default, because some files carry vibration of their own.
     */
    fun setHapticChannelsMuted(muted: Boolean) {
        if (hapticChannelsMuted == muted) return
        hapticChannelsMuted = muted
        if (!::playerA.isInitialized) return
        playerA.setAudioAttributes(playerAudioAttributes(), false)
        playerB?.setAudioAttributes(playerAudioAttributes(), false)
    }

    private fun refreshAudioOffloadPreferences() {
        if (!::playerA.isInitialized) return
        if (!audioOffloadEnabledForCurrentMode) cancelAudioOffloadFallback()
        applyAudioOffloadPreferences(playerA)
        playerB?.let(::applyAudioOffloadPreferences)
    }

    fun setSleepTimerHold(hold: SleepTimerHold) {
        val previous = _sleepTimerHold.value
        if (previous == hold) return
        _sleepTimerHold.value = hold
        applyPauseAtEndOfMediaItems()
        holdCpuForSleepTimer()
    }

    private val sleepTimerWakeLock: PowerManager.WakeLock by lazy {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PixelPlayer:SleepTimer")
            .apply { setReferenceCounted(false) }
    }
    private var holdsCpuForSleepTimer = false

    /**
     * Keeps the CPU running while music plays towards the end of a duration sleep timer. Its
     * countdown stands still while the CPU sleeps, as it does during offloaded playback, and
     * without the exact-alarm permission its alarm may come much too late. The pause the timer
     * ends in still has to fade out after the countdown, on the same clock.
     */
    private fun holdCpuForSleepTimer() {
        val isWanted = _sleepTimerHold.value.keepCpuAwake ||
            (holdsCpuForSleepTimer && _sessionFade.value?.toPause == true)
        // A queue that ended is still meant to play, but in silence.
        val hold = isWanted && ::playerA.isInitialized && playerA.playWhenReady &&
            (playerA.playbackState == Player.STATE_READY || playerA.playbackState == Player.STATE_BUFFERING)
        if (holdsCpuForSleepTimer == hold) return
        holdsCpuForSleepTimer = hold
        if (hold) {
            sleepTimerWakeLock.acquire(SleepTimerCommands.MAX_MINUTES * 60_000L)
        } else {
            sleepTimerWakeLock.release()
        }
    }

    /** Fires on the main thread when the master paused because a sleep-timer hold asked it to. */
    fun addPausedAtEndOfItemListener(listener: () -> Unit) {
        onPausedAtEndOfItemListeners.add(listener)
    }

    fun removePausedAtEndOfItemListener(listener: () -> Unit) {
        onPausedAtEndOfItemListeners.remove(listener)
    }

    /**
     * Gives the master the wake mode its current item needs. The player itself lets the CPU
     * sleep while the audio hardware plays an offloaded song.
     */
    private fun applyWakeMode() {
        playerA.setWakeMode(wakeModeFor(playerA.currentMediaItem))
    }

    private fun endedQueueShouldRestart(): Boolean = shouldRestartEndedQueue(
        circularQueuePlayback = circularQueuePlayback,
        repeatMode = playerA.repeatMode,
        playWhenReady = playerA.playWhenReady,
        mediaItemCount = playerA.mediaItemCount,
        sleepTimerPausesAtEnd = _sleepTimerHold.value.pauseAtEndOfCurrentItem,
        transitionRunning = transitionRunning
    )

    /** Starts the queue over from its first song, the way repeat all continues past the end. */
    private fun restartEndedQueue() {
        val player = playerA
        // Anything since the end (a new queue, a seek, a stop) has already moved playback on.
        if (player.playbackState != Player.STATE_ENDED || !endedQueueShouldRestart()) return
        val firstIndex = player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled)
        if (firstIndex == C.INDEX_UNSET) return
        Timber.tag("DualPlayerEngine").d("Queue ended with circular playback on; starting over")
        player.seekTo(firstIndex, 0L)
    }

    fun getNextTransitionTarget(currentMediaItem: MediaItem, repeatMode: Int): TransitionTarget? {
        val snapshot = ensureQueueSnapshot()
        if (snapshot.isEmpty()) return null

        val currentAbsoluteIndex = resolveCurrentAbsoluteIndex(currentMediaItem, snapshot)
        if (currentAbsoluteIndex == C.INDEX_UNSET) return null

        val targetIndex = nextTransitionIndex(
            timeline = playerA.currentTimeline,
            currentIndex = currentAbsoluteIndex,
            repeatMode = repeatMode,
            shuffleModeEnabled = playerA.shuffleModeEnabled,
            circularQueuePlayback = circularQueuePlayback
        ) ?: return null

        val targetItem = snapshot.getOrNull(targetIndex) ?: return null
        return TransitionTarget(
            mediaItem = targetItem,
            absoluteIndex = targetIndex,
            queueSize = snapshot.size
        )
    }

    fun setAudioOutputMode(mode: AudioOutputMode) {
        val resolvedMode = when {
            mode == AudioOutputMode.PCM_FLOAT && !HiFiCapabilityChecker.isSupported() -> {
                Timber.tag("DualPlayerEngine")
                    .w("PCM float output requested but device does not support PCM_FLOAT; using system default")
                AudioOutputMode.SYSTEM_DEFAULT
            }
            mode == AudioOutputMode.BIT_PERFECT_USB && !AudioOutputMode.isBitPerfectUsbAvailable(
                pcmFloatSupported = HiFiCapabilityChecker.isSupported()
            ) -> {
                Timber.tag("DualPlayerEngine")
                    .w("Bit-perfect USB output needs Android 14 and PCM_FLOAT; using system default")
                AudioOutputMode.SYSTEM_DEFAULT
            }
            else -> mode
        }
        if (audioOutputMode == resolvedMode) return
        audioOutputMode = resolvedMode
        // Choosing a mode again is how the user retries float output after it failed.
        errorRecoveryState.onOutputModeSelected()
        rebuildPlayersPreservingMasterState("Audio output mode set to ${resolvedMode.storageKey}")
    }

    suspend fun resolveCloudUri(uri: Uri): Uri = withContext(Dispatchers.IO) {
        val downloaded = try {
            cloudOfflineRepository.resolveLocalUri(uri.toString())
        } catch (error: Exception) {
            Timber.tag("DualPlayerEngine").w(error, "Offline copy lookup failed")
            null
        }
        if (downloaded != null) return@withContext downloaded
        val stream = resolveCloudStream(uri) ?: return@withContext uri
        // Not when the player loads the song: it asks for the same right after.
        if (uri.scheme == YouTubeIds.SCHEME) youTubeStreamProxy.warmUp(uri.toString())
        stream
    }

    /** [playId] is 0 for an address that nobody loads, only to have the proxy ready. */
    private suspend fun resolveCloudStream(uri: Uri, playId: Long = 0L): Uri? = when (uri.scheme) {
        "navidrome" -> resolveNavidromeUriAsync(uri.toString())
        "jellyfin" -> resolveJellyfinUriAsync(uri.toString())
        YouTubeIds.SCHEME -> resolveYouTubeUriAsync(uri.toString(), playId)
        else -> null
    }

    private suspend fun resolveNavidromeUriAsync(uriString: String): Uri? = withContext(Dispatchers.IO) {
        if (!navidromeStreamProxy.ensureReady(5_000L)) return@withContext null
        navidromeStreamProxy.warmUpStreamUrl(uriString)
        navidromeStreamProxy.resolveNavidromeUri(uriString)?.let { Uri.parse(it) }
    }

    private suspend fun resolveJellyfinUriAsync(uriString: String): Uri? = withContext(Dispatchers.IO) {
        if (!jellyfinStreamProxy.ensureReady(5_000L)) return@withContext null
        jellyfinStreamProxy.resolveJellyfinUri(uriString)?.let { Uri.parse(it) }
    }

    private suspend fun resolveYouTubeUriAsync(uriString: String, playId: Long): Uri? = withContext(Dispatchers.IO) {
        if (!youTubeStreamProxy.ensureReady(5_000L)) return@withContext null
        youTubeStreamProxy.urlFor(uriString, playId)?.let { Uri.parse(it) }
    }

    suspend fun resolveMediaItem(mediaItem: MediaItem): MediaItem {
        val playerUri = mediaItem.localConfiguration?.uri ?: return mediaItem
        val originalContentUri = mediaItem.mediaMetadata.extras
            ?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
        val canonicalUriString = selectCanonicalCloudPlaybackUri(
            playerUri = playerUri.toString(),
            originalContentUri = originalContentUri,
        )
        if (!isCanonicalCloudPlaybackUri(canonicalUriString)) return mediaItem

        val canonicalUri = Uri.parse(canonicalUriString)
        // Warm the offline/proxy path, but keep the durable URI in the player's timeline. The
        // CloudSourceResolver selects the current offline copy or proxy again for every play, so
        // removing a download cannot strand a queued item on a stale file:// URI.
        resolveCloudUri(canonicalUri)
        return if (playerUri == canonicalUri) {
            mediaItem
        } else {
            mediaItem.buildUpon().setUri(canonicalUri).build()
        }
    }

    /**
     * Loads [target] on the auxiliary player, silent and paused, with the queue around it. Does
     * not load it again when it is still prepared, for example after a pause and resume.
     */
    suspend fun prepareNext(target: TransitionTarget) {
        try {
            val queue = ensureQueueSnapshot()
            if (target != preparedTarget || playerB?.playbackState == Player.STATE_IDLE) {
                clearAuxiliaryPlayer()
                val resolvedItem = resolveMediaItem(target.mediaItem)
                val (start, end) = QueueWindowPolicy.windowBounds(target.absoluteIndex, queue.size)
                val windowItems = queue.subList(start, end).toMutableList()
                windowItems[target.absoluteIndex - start] = resolvedItem
                getOrCreateAuxiliaryPlayer().run {
                    volume = 0f
                    playWhenReady = false
                    setWakeMode(wakeModeFor(resolvedItem))
                    setMediaItems(windowItems, target.absoluteIndex - start, 0L)
                    prepare()
                }
                preparedWindowStartIndex = start
                preparedTarget = target
            }
            // The session needs the whole queue. Adding it in pieces ahead of the fade keeps
            // thousands of songs from being added in the frame that starts it.
            while (true) {
                val auxiliaryPlayer = playerB ?: return
                preparedWindowStartIndex =
                    QueueWindowPolicy.growWindow(auxiliaryPlayer, preparedWindowStartIndex, queue) ?: return
                yield()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("TransitionDebug").e(e, "Failed to prepare next player")
            clearAuxiliaryPlayer()
            nextSongFadesIn = false
        }
    }

    private fun clearAuxiliaryPlayer() {
        preparedTarget = null
        preparedWindowStartIndex = 0
        playerB?.takeIf { it.mediaItemCount > 0 }?.run {
            stop()
            clearMediaItems()
        }
    }

    /**
     * Drops a prepared or [CrossfadeState.WAITING] crossfade; the outgoing song plays on. Once
     * the incoming player is presented there is no way back, and the crossfade ends at once with
     * its song instead.
     *
     * [keepPauseAtEnd] leaves the pause at the end of the song armed for a caller that prepares
     * the crossfade again right away. Clearing it for that gap lets ExoPlayer read into the next
     * song, and arming it again then flushes the audio.
     */
    fun cancelNext(keepPauseAtEnd: Boolean = false) {
        if (crossfade.presentsIncoming) {
            finishTransitionNow()
            return
        }
        val wasWaiting = crossfade == CrossfadeState.WAITING
        invalidateActiveTransition()
        if (::playerA.isInitialized) dropIncomingPlayer(keepPauseAtEnd)
        if (wasWaiting) notifyTransitionFinished()
    }

    /** The crossfade that is due cannot happen: the master plays, and loads, the next song itself. */
    private fun giveUpCrossfade() {
        nextSongFadesIn = false
        dropIncomingPlayer()
    }

    /** The outgoing song keeps playing, and moves on to the next one by itself. */
    private fun dropIncomingPlayer(keepPauseAtEnd: Boolean = false) {
        clearAuxiliaryPlayer()
        incomingTrackReplayGainVolume = null
        restoreVolumeBeforeTransition()
        if (!keepPauseAtEnd) setPauseAtEndOfMediaItems(false)
    }

    /** Ends the running fade with the presented incoming player as the master. */
    private fun finishTransitionNow() {
        Timber.tag("TransitionDebug").d("Finishing the crossfade early with the incoming song.")
        promoteIncomingPlayer()
        invalidateActiveTransition()
        notifyTransitionFinished()
    }

    private fun notifyTransitionFinished() {
        lastTransitionFinishedAtMs = SystemClock.elapsedRealtime()
        onTransitionFinishedListeners.forEach { it() }
        // A last song shorter than the fade ended before the engine listened to its player.
        if (playerA.playbackState == Player.STATE_ENDED) scope.launch { restartEndedQueue() }
    }

    /**
     * Ends a crossfade because the user paused or stopped playback through the MediaSession
     * (notification, in-app controls, headset, sleep timer). The session only presents one of
     * the two players, so without this the other one stays audible.
     *
     * While the incoming song still loads, the crossfade is called off and the session player,
     * the outgoing one, fades out or stops on its own. Once the incoming song is presented it
     * stays the current one: both players stop at once, and resuming plays it at full volume.
     */
    fun cancelTransitionOnPauseOrStop() {
        // From here on the pause is the user's, so nothing may resume it.
        endHold.clear()
        isFocusLossPause = false
        if (!transitionRunning) return
        if (crossfade.presentsIncoming) playerB?.pause()
        cancelNext()
    }

    /**
     * Ends a crossfade the system paused, because the user plays its song again. The volume is
     * still on its way up then, and a play ramp must not take it for the one to return to.
     */
    fun finishSettlingTransition() {
        if (crossfade == CrossfadeState.SETTLING) finishTransitionNow()
    }

    /** The master's volume outside a play/pause ramp, whose steps are nobody's choice. */
    private fun settledMasterVolume(): Float = _sessionFade.value?.settledVolume ?: playerA.volume

    /**
     * Puts the master player back at the volume it had before a crossfade started fading it.
     * Leaves it untouched when no crossfade ran, so ReplayGain or user volume survives queue
     * edits and other cancellations.
     */
    private fun restoreVolumeBeforeTransition() {
        volumeBeforeTransition?.let { playerA.volume = it }
        volumeBeforeTransition = null
    }

    /** Crossfades into the song [prepareNext] loaded, over at most what is left of the current one. */
    fun performTransition(settings: TransitionSettings) {
        transitionJob?.cancel()
        val transitionRunId = transitionRunTracker.start()
        crossfade = CrossfadeState.WAITING
        transitionJob = scope.launch {
            try {
                val incomingPlayer = awaitIncomingPlayer(settings.durationMs.toLong())
                if (incomingPlayer == null) {
                    giveUpCrossfade()
                } else {
                    presentIncomingPlayer(incomingPlayer)
                    // A listener may have ended the crossfade already.
                    ensureActive()
                    fadeIntoIncomingPlayer(incomingPlayer, settings)
                    promoteIncomingPlayer()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (transitionRunTracker.isCurrent(transitionRunId)) {
                    Timber.tag("TransitionDebug").e(e, "Error performing transition")
                    if (crossfade.presentsIncoming) promoteIncomingPlayer() else giveUpCrossfade()
                }
            } finally {
                if (transitionRunTracker.isCurrent(transitionRunId)) {
                    transitionJob = null
                    crossfade = CrossfadeState.IDLE
                    notifyTransitionFinished()
                }
            }
        }
    }

    /** The auxiliary player once it can play, holding the whole queue; null to do without a crossfade. */
    private suspend fun awaitIncomingPlayer(fadeMs: Long): ExoPlayer? {
        val incomingPlayer = playerB?.takeIf { it.mediaItemCount > 0 } ?: return null
        if (incomingPlayer.playbackState == Player.STATE_IDLE) incomingPlayer.prepare()
        // READY can also mean that no audio track can be decoded. Do not fade into silence.
        if (!awaitPlayerReady(incomingPlayer, INCOMING_READY_TIMEOUT_MS)) return null
        // Without metadata the length of the next song is only known now. A fade that is too long
        // for it starts later, so that the outgoing song still plays to its end.
        val maxFadeMs = maxCrossfadeMs(
            playTimeMs = null,
            nextPlayTimeMs = playTimeMs(incomingPlayer.duration, songSpeed(incomingPlayer.currentMediaItem?.mediaId))
        )
        if (maxFadeMs < fadeMs) {
            while (playerA.playWhenReady && (outgoingRemainingMs() ?: 0L) > maxFadeMs) delay(FADE_STEP_MS)
        }
        // Paused meanwhile without the session: headphones unplugged, or audio focus lost.
        if (!playerA.playWhenReady && !endHold.isHeld) return null

        // The MediaSession shows the incoming player from here on, and its timeline *is* the
        // queue every edit acts on. It must hold the whole queue before that, never the window.
        val queue = ensureQueueSnapshot()
        if (!QueueWindowPolicy.spliceFullQueue(incomingPlayer, preparedWindowStartIndex, queue)) {
            Timber.tag("DualPlayerEngine").w(
                "Skipping the crossfade: %d items prepared at %d are not a slice of the queue of %d",
                incomingPlayer.mediaItemCount, preparedWindowStartIndex, queue.size
            )
            return null
        }
        return incomingPlayer
    }

    /** Starts [incomingPlayer] silently and makes its song the current one. */
    private fun presentIncomingPlayer(incomingPlayer: ExoPlayer) {
        volumeBeforeTransition = settledMasterVolume()
        // Before anyone listens: these are not changes the user made.
        incomingPlayer.repeatMode = playerA.repeatMode
        incomingPlayer.shuffleModeEnabled = playerA.shuffleModeEnabled
        if (playerA.shuffleModeEnabled) incomingPlayer.setShuffleOrder(playerA.shuffleOrder)
        incomingPlayer.pauseAtEndOfMediaItems = false
        playerA.pauseAtEndOfMediaItems = true
        incomingPlayer.volume = 0f
        incomingPlayer.play()

        incomingPlayer.addListener(incomingPlayerListener)
        crossfade = CrossfadeState.FADING
        onTransitionDisplayPlayerListeners.forEach { it(incomingPlayer) }
    }

    /** Wall-clock time until the outgoing song ends, or null while its length is unknown. */
    private fun outgoingRemainingMs(): Long? {
        if (endHold.isHeld) return 0L
        val durationMs = playerA.duration
        if (durationMs == C.TIME_UNSET || durationMs <= 0L) return null
        val speed = playerA.playbackParameters.speed.coerceAtLeast(0.1f)
        return ((durationMs - playerA.currentPosition) / speed).toLong().coerceAtLeast(0L)
    }

    /**
     * Runs the volume curves until the outgoing song is over: at once when it already ended while
     * the incoming one loaded. A [CrossfadeState.SETTLING] fade ends with a short ramp instead.
     */
    private suspend fun fadeIntoIncomingPlayer(incomingPlayer: ExoPlayer, settings: TransitionSettings) {
        val outgoingPlayer = playerA
        val outgoingStartVolume = (volumeBeforeTransition ?: outgoingPlayer.volume).coerceIn(0f, 1f)
        val durationMs = settings.durationMs.toLong().coerceAtMost(outgoingRemainingMs() ?: Long.MAX_VALUE)
        val startedAtMs = SystemClock.elapsedRealtime()
        while (crossfade == CrossfadeState.FADING) {
            val elapsedMs = SystemClock.elapsedRealtime() - startedAtMs
            if (elapsedMs >= durationMs) return
            val progress = elapsedMs.toFloat() / durationMs
            incomingPlayer.volume = (envelope(progress, settings.curveIn) * incomingVolume).coerceIn(0f, 1f)
            outgoingPlayer.volume =
                ((1f - envelope(progress, settings.curveOut)) * outgoingStartVolume).coerceIn(0f, 1f)
            delay(FADE_STEP_MS)
        }

        val incomingFrom = incomingPlayer.volume
        val outgoingFrom = outgoingPlayer.volume
        val settlingAtMs = SystemClock.elapsedRealtime()
        while (true) {
            val progress = (SystemClock.elapsedRealtime() - settlingAtMs).toFloat() / SETTLE_RAMP_MS
            if (progress >= 1f) return
            incomingPlayer.volume = (incomingFrom + (incomingVolume - incomingFrom) * progress).coerceIn(0f, 1f)
            outgoingPlayer.volume = outgoingFrom * (1f - progress)
            delay(FADE_STEP_MS)
        }
    }

    /** Makes the presented incoming player the master and stops the outgoing one. */
    private fun promoteIncomingPlayer() {
        val incomingPlayer = playerB ?: return
        val outgoingPlayer = playerA
        incomingPlayer.removeListener(incomingPlayerListener)
        endHold.clear()
        outgoingPlayer.volume = 0f
        incomingPlayer.volume = incomingVolume
        incomingTrackReplayGainVolume = null
        volumeBeforeTransition = null

        removeMasterPlayerListeners(outgoingPlayer)

        playerA = incomingPlayer
        playerB = outgoingPlayer
        crossfade = CrossfadeState.FINISHING
        auxiliaryOutputMode = builtOutputMode.also { builtOutputMode = auxiliaryOutputMode }
        auxiliaryDecoderInfo = _activeDecoderInfo.value.also { _activeDecoderInfo.value = auxiliaryDecoderInfo }

        addMasterPlayerListeners(playerA)
        // The promoted player may predate a float/16-bit switch that happened meanwhile, and a
        // speed that only the outgoing song had no longer keeps it off float output. Float
        // players report their speed through onFloatTimeStretchRequested instead.
        if (!builtOutputMode.usesFloatOutput) {
            timeStretchRequested = isTimeStretched(playerA.playbackParameters)
        }
        scheduleOutputModeRebuild()

        // Edits made during the crossfade reached only this player.
        refreshQueueSnapshotFromMaster()
        onMasterTrackChanged(playerA.currentMediaItem)
        holdCpuForSleepTimer()

        if (playerA.playWhenReady) requestAudioFocus()

        onPlayerSwappedListeners.forEach { it(playerA) }
        _activeAudioSessionId.value = playerA.audioSessionId

        outgoingPlayer.pauseAtEndOfMediaItems = false
        outgoingPlayer.pause()
        clearAuxiliaryPlayer()

        setPauseAtEndOfMediaItems(false)
    }

    private fun ensureQueueSnapshot(): List<MediaItem> {
        if (queueSnapshot.size != playerA.mediaItemCount) refreshQueueSnapshotFromMaster()
        return queueSnapshot
    }

    private fun refreshQueueSnapshotFromMaster() {
        val count = playerA.mediaItemCount
        val items = ArrayList<MediaItem>(count)
        for (i in 0 until count) {
            items.add(playerA.getMediaItemAt(i))
        }
        queueSnapshot = items
    }

    private fun resolveCurrentAbsoluteIndex(mediaItem: MediaItem, snapshot: List<MediaItem>): Int {
        if (snapshot.isEmpty()) return C.INDEX_UNSET

        val playerIndex = playerA.currentMediaItemIndex
        if (playerIndex in snapshot.indices && snapshot[playerIndex].mediaId == mediaItem.mediaId) {
            return playerIndex
        }

        return findMediaItemIndex(snapshot, mediaItem.mediaId, preferAfterExclusive = C.INDEX_UNSET)
    }

    private fun findMediaItemIndex(
        items: List<MediaItem>,
        mediaId: String,
        preferAfterExclusive: Int
    ): Int {
        var fallback = C.INDEX_UNSET
        for (i in items.indices) {
            if (items[i].mediaId == mediaId) {
                if (preferAfterExclusive != C.INDEX_UNSET && i > preferAfterExclusive) return i
                if (fallback == C.INDEX_UNSET) fallback = i
            }
        }
        return fallback
    }

    private suspend fun awaitPlayerReady(player: ExoPlayer, timeoutMs: Long): Boolean {
        if (player.playbackState == Player.STATE_READY) {
            return !AudioDecoderPolicy.hasUnsupportedAudio(player.currentTracks)
        }
        return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState != Player.STATE_BUFFERING) {
                            player.removeListener(this)
                            if (cont.isActive) cont.resume(
                                playbackState == Player.STATE_READY &&
                                    !AudioDecoderPolicy.hasUnsupportedAudio(player.currentTracks)
                            )
                        }
                    }
                }
                player.addListener(listener)
                cont.invokeOnCancellation { player.removeListener(listener) }
            }
        } ?: false
    }

    fun release() {
        sessionPauseFadeCanceller = null
        invalidateActiveTransition()
        unregisterBluetoothOffloadMonitor()
        preResolutionJob?.cancel()
        cancelAudioOffloadFallback()
        scope.coroutineContext[Job]?.cancel()
        abandonAudioFocus()
        if (::playerA.isInitialized) {
            removeMasterPlayerListeners(playerA)
            onPlayerAboutToBeReleasedListener?.invoke(playerA)
            playerA.release()
        }
        playerB?.release()
        playerB = null
        if (navidromeProxyCreated) {
            navidromeStreamProxyProvider.get().stop()
        }
        if (jellyfinProxyCreated) {
            jellyfinStreamProxyProvider.get().stop()
        }
        if (youTubeProxyCreated) {
            youTubeStreamProxyProvider.get().stop()
        }
        decoderFallbackCoordinator.clear()
        isReleased = true
    }
}

/**
 * Coordinates MediaCodec -> FFmpeg runtime fallback and tracks the error currently being
 * recovered so downstream listeners (MusicService, MediaController) know not to skip the item.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class DecoderFallbackCoordinator(
    private val extensionSupportsFormat: (String) -> Boolean = androidx.media3.decoder.ffmpeg.FfmpegLibrary::supportsFormat
) {
    @Volatile
    private var recoveredError: PlaybackException? = null

    fun isRecoveringFrom(error: PlaybackException): Boolean {
        val recovered = recoveredError ?: return false
        return recovered.errorCode == error.errorCode && recovered.timestampMs == error.timestampMs
    }

    fun markRecovering(error: PlaybackException) {
        recoveredError = error
    }

    /**
     * Activates FFmpeg fallback for [error] if it is a recoverable platform decoder failure.
     * Returns the failed MIME type when recovery should proceed, or null otherwise.
     */
    fun tryRecover(error: PlaybackException): String? {
        if (error !is ExoPlaybackException || error.type != ExoPlaybackException.TYPE_RENDERER) return null
        val mimeType = error.rendererFormat?.sampleMimeType ?: return null
        if (!AudioDecoderPolicy.fallbackToExtensionRenderer(
                rendererName = error.rendererName,
                mimeType = mimeType,
                errorCode = error.errorCode,
                extensionSupportsFormat = extensionSupportsFormat
            )
        ) {
            return null
        }
        recoveredError = error
        return mimeType
    }

    fun clear() {
        recoveredError = null
    }
}
