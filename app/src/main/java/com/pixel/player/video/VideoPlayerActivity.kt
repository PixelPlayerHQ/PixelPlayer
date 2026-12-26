package com.pixel.player.video

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.pixel.player.pista.PistaSettings
import com.pixel.player.pista.PistaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player shows, kept in step with the player by [VideoPlayerActivity]. */
@Stable
internal class VideoPlayerUiState(val player: ExoPlayer) {
    var items by mutableStateOf<List<Uri>>(emptyList())
    var index by mutableIntStateOf(0)
    var title by mutableStateOf("")
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var isMuted by mutableStateOf(false)
    var isZoomed by mutableStateOf(false)
    var isLocked by mutableStateOf(false)
    var isAudioOnly by mutableStateOf(false)
    var isInPictureInPicture by mutableStateOf(false)
    var hasError by mutableStateOf(false)
    var tracks by mutableStateOf(Tracks.EMPTY)

    /** Shorts fill an upright screen and are changed by swiping. */
    var isShorts by mutableStateOf(false)

    fun changeSpeed(value: Float) {
        speed = value
        player.setPlaybackSpeed(value)
    }

    fun toggleMute() {
        isMuted = !isMuted
        player.volume = if (isMuted) 0f else 1f
    }

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun select(group: Tracks.Group, track: Int) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(group.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track))
            .build()
    }

    fun turnSubtitlesOff() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
}

/**
 * Plays videos full screen with a player of its own. It takes the audio focus, so the music
 * player pauses by itself when a video starts.
 */
@OptIn(UnstableApi::class)
class VideoPlayerActivity : ComponentActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var state: VideoPlayerUiState
    private lateinit var positions: VideoPositions
    private var isVault = false
    private var isTurnedByHand = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        positions = VideoPositions(this)
        player = createPlayer()
        state = VideoPlayerUiState(player)
        player.addListener(PlayerListener())
        val reopen = PendingIntent.getActivity(
            this, 0, Intent(this, VideoPlayerActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaSession.Builder(this, player).setId("video").setSessionActivity(reopen).build()
        hideSystemBars()
        if (!openVideos(intent, savedInstanceState?.getInt(KEY_INDEX))) {
            finish()
            return
        }
        setContent {
            PistaTheme(PistaSettings.get(this)) {
                VideoPlayerScreen(
                    state = state,
                    onBack = ::finish,
                    onPictureInPicture = ::openPictureInPicture.takeIf { canUsePictureInPicture() },
                    onTurn = ::turn,
                    onAudioOnly = { setAudioOnly(!state.isAudioOnly) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!intent.hasVideos()) return // Back from the notification.
        savePosition()
        setIntent(intent)
        isTurnedByHand = false
        setAudioOnly(false)
        if (!openVideos(intent, null)) finish()
    }

    override fun onStart() {
        super.onStart()
        if (isVault && !VaultLock.isOpen.value) finish()
    }

    override fun onStop() {
        savePosition()
        if (!state.isAudioOnly) player.pause()
        super.onStop()
    }

    override fun onDestroy() {
        if (VideoAudioService.current === session) {
            VideoAudioService.current = null
            stopService(Intent(this, VideoAudioService::class.java))
        }
        session.release()
        player.release()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, player.currentMediaItemIndex)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        state.isInPictureInPicture = isInPictureInPictureMode
        // The floating window was closed rather than opened again.
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finish()
    }

    private fun createPlayer(): ExoPlayer {
        // FFmpeg plays the audio formats the phone cannot, such as AC3 and DTS in many MKV files.
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun canUsePictureInPicture(): Boolean =
        !isVault && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun openPictureInPicture() {
        val size = player.videoSize
        // Android refuses shapes narrower or wider than these.
        val ratio = if (size.width > 0 && size.height > 0) {
            (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.42f, 2.38f)
        } else {
            16f / 9f
        }
        runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).toInt(), 1000)).build()
            )
        }
    }

    private fun turn() {
        isTurnedByHand = true
        val isWide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isWide) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun setAudioOnly(enabled: Boolean) {
        if (isVault || state.isAudioOnly == enabled) return
        state.isAudioOnly = enabled
        if (enabled) {
            VideoAudioService.current = session
            startService(Intent(this, VideoAudioService::class.java))
        } else {
            VideoAudioService.current = null
            stopService(Intent(this, VideoAudioService::class.java))
        }
    }

    private fun Intent.hasVideos(): Boolean =
        data != null || hasExtra(EXTRA_VIDEO_IDS) || hasExtra(EXTRA_VAULT_FILES)

    /** False when the intent holds no video that may be shown. */
    private fun openVideos(intent: Intent, savedIndex: Int?): Boolean {
        val ids = intent.getLongArrayExtra(EXTRA_VIDEO_IDS)
        val vaultFiles = intent.getStringArrayExtra(EXTRA_VAULT_FILES)
        isVault = vaultFiles != null
        val uris = when {
            // Other apps can start this activity too, so the open vault is checked here.
            vaultFiles != null -> if (VaultLock.isOpen.value) {
                vaultFiles.map { Uri.fromFile(VideoVault.file(this, it)) }
            } else {
                emptyList()
            }
            ids != null -> {
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                ids.map { ContentUris.withAppendedId(collection, it) }
            }
            // "Open with" from another app. A file address could name the vault.
            else -> listOfNotNull(intent.data?.takeIf { it.scheme == "content" && it.authority != "$packageName.provider" })
        }
        if (uris.isEmpty()) return false
        if (isVault) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        state.isShorts = intent.getBooleanExtra(EXTRA_IS_SHORTS, false)
        if (state.isShorts) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val index = (savedIndex ?: intent.getIntExtra(EXTRA_START_INDEX, 0)).coerceIn(uris.indices)
        state.items = uris
        state.index = index
        player.setMediaItems(
            uris.map { MediaItem.Builder().setMediaId(it.toString()).setUri(it).build() },
            index,
            if (isVault || state.isShorts) 0L else positions.get(uris[index].toString()),
        )
        player.prepare()
        player.play()
        return true
    }

    private fun savePosition() {
        if (isVault || state.isShorts) return
        val uri = player.currentMediaItem?.mediaId ?: return
        // Unknown while the video is still opening: keep what was saved before.
        if (player.duration == C.TIME_UNSET) return
        positions.save(uri, player.currentPosition, player.duration)
    }

    private fun showTitle(uri: Uri) {
        state.title = if (uri.scheme == "file") uri.lastPathSegment.orEmpty() else ""
        if (uri.scheme == "file") return
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
            }.orEmpty()
            val item = player.currentMediaItem ?: return@launch
            if (item.mediaId != uri.toString()) return@launch
            state.title = name
            // For the media controls while only the sound plays.
            if (item.mediaMetadata.title != name) {
                player.replaceMediaItem(
                    player.currentMediaItemIndex,
                    item.buildUpon().setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build(),
                )
            }
        }
    }

    private inner class PlayerListener : Player.Listener {
        private var shownId: String? = null

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            state.index = player.currentMediaItemIndex
            state.hasError = false
            // Naming the item replaces it, which is a transition to the same video.
            if (mediaItem == null || mediaItem.mediaId == shownId) return
            shownId = mediaItem.mediaId
            state.durationMs = 0L
            if (!isVault) positions.markOpened(mediaItem.mediaId)
            showTitle(Uri.parse(mediaItem.mediaId))
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (isVault) return
            val old = oldPosition.mediaItem ?: return
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                positions.finish(old.mediaId)
            } else if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex && !state.isShorts) {
                positions.save(old.mediaId, oldPosition.positionMs, state.durationMs)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            state.isBuffering = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) state.durationMs = player.duration.coerceAtLeast(0L)
            if (playbackState == Player.STATE_ENDED && !isVault) {
                player.currentMediaItem?.let { positions.finish(it.mediaId) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            state.isPlaying = isPlaying
            if (isPlaying) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (player.duration != C.TIME_UNSET) state.durationMs = player.duration
        }

        override fun onTracksChanged(tracks: Tracks) {
            state.tracks = tracks
        }

        override fun onPlayerError(error: PlaybackException) {
            state.hasError = true
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (state.isShorts || isTurnedByHand || isInPictureInPictureMode) return
            if (videoSize.width == 0 || videoSize.height == 0) return
            val displayWidth = videoSize.width * videoSize.pixelWidthHeightRatio
            requestedOrientation = if (displayWidth > videoSize.height) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }

    companion object {
        private const val EXTRA_VIDEO_IDS = "video_ids"
        private const val EXTRA_VAULT_FILES = "vault_files"
        private const val EXTRA_START_INDEX = "start_index"
        private const val EXTRA_IS_SHORTS = "is_shorts"
        private const val KEY_INDEX = "index"
        private const val SEEK_STEP_MS = 10_000L
        private const val MAX_QUEUE_SIDE = 200

        /** Plays [video] and then the ones after it in [videos]. Shorts and long videos never mix. */
        internal fun createIntent(context: Context, videos: List<VideoItem>, video: VideoItem): Intent {
            val sameKind = videos.filter { it.isShort == video.isShort }.distinctBy { it.id }
            // An intent has a size limit, so a very long list is cut around the chosen video.
            val position = sameKind.indexOfFirst { it.id == video.id }.coerceAtLeast(0)
            val first = (position - MAX_QUEUE_SIDE).coerceAtLeast(0)
            val last = (position + MAX_QUEUE_SIDE).coerceAtMost(sameKind.size)
            return Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_VIDEO_IDS, sameKind.subList(first, last).map { it.id }.toLongArray())
                .putExtra(EXTRA_START_INDEX, position - first)
                .putExtra(EXTRA_IS_SHORTS, video.isShort)
        }

        internal fun createVaultIntent(context: Context, videos: List<VaultVideo>, video: VaultVideo): Intent =
            Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_VAULT_FILES, videos.map { it.file.name }.toTypedArray())
                .putExtra(EXTRA_START_INDEX, videos.indexOf(video).coerceAtLeast(0))
    }
}
