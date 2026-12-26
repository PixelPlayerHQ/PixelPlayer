package com.pixel.player.video

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.TextUtils
import android.util.Pair
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pixel.player.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays videos full screen with a player of its own. It takes the audio focus, so the music
 * player pauses by itself when a video starts.
 */
@OptIn(UnstableApi::class)
class VideoPlayerActivity : ComponentActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var playerView: PlayerView
    private lateinit var titleView: TextView
    private lateinit var positions: VideoPositions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        positions = VideoPositions(this)
        player = createPlayer()
        session = MediaSession.Builder(this, player).setId("video").build()
        setContentView(createContent())
        hideSystemBars()
        playerView.player = player
        if (!openVideos(intent, savedInstanceState?.getInt(KEY_INDEX))) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        savePosition()
        setIntent(intent)
        openVideos(intent, null)
    }

    override fun onStop() {
        savePosition()
        player.pause()
        super.onStop()
    }

    override fun onDestroy() {
        playerView.player = null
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
            .setSeekBackIncrementMs(SEEK_STEP_MS)
            .setSeekForwardIncrementMs(SEEK_STEP_MS)
            .build()
            .apply { addListener(PlayerListener()) }
    }

    @SuppressLint("ClickableViewAccessibility") // The detector passes single taps to performClick.
    private fun createContent(): View {
        val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
        playerView = PlayerView(this).apply {
            setShowSubtitleButton(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            // Switches between the whole picture and one that fills the screen.
            setFullscreenButtonClickListener(
                PlayerView.FullscreenButtonClickListener { fill ->
                    resizeMode = if (fill) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                }
            )
            setErrorMessageProvider { _: PlaybackException ->
                Pair.create(0, getString(R.string.video_player_error))
            }
            setControllerVisibilityListener(
                PlayerView.ControllerVisibilityListener { visibility -> titleView.visibility = visibility }
            )
        }
        val gestures = GestureDetector(this, TapListener())
        playerView.setOnTouchListener { _, event -> gestures.onTouchEvent(event) }

        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padding, padding, padding, padding)
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
            compoundDrawablePadding = padding
            compoundDrawableTintList = ColorStateList.valueOf(Color.WHITE)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.rounded_arrow_back_24, 0, 0, 0)
            setOnClickListener { finish() }
        }
        return FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(playerView, FrameLayout.LayoutParams(matchParent, matchParent))
            addView(
                titleView,
                FrameLayout.LayoutParams(matchParent, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP),
            )
            // Keeps the controls clear of the camera hole.
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                view.setPadding(cutout.left, cutout.top, cutout.right, cutout.bottom)
                insets
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** False when the intent holds no video. */
    private fun openVideos(intent: Intent, savedIndex: Int?): Boolean {
        val ids = intent.getLongArrayExtra(EXTRA_VIDEO_IDS)
        val uris = if (ids != null) {
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            ids.map { ContentUris.withAppendedId(collection, it) }
        } else {
            listOfNotNull(intent.data) // "Open with" from another app.
        }
        if (uris.isEmpty()) return false
        val index = (savedIndex ?: intent.getIntExtra(EXTRA_START_INDEX, 0)).coerceIn(uris.indices)
        player.setMediaItems(
            uris.map { MediaItem.Builder().setMediaId(it.toString()).setUri(it).build() },
            index,
            positions.get(uris[index].toString()),
        )
        player.prepare()
        player.play()
        return true
    }

    private fun savePosition() {
        val uri = player.currentMediaItem?.mediaId ?: return
        // Unknown while the video is still opening: keep what was saved before.
        if (player.duration == C.TIME_UNSET) return
        positions.save(uri, player.currentPosition, player.duration)
    }

    private fun showTitle(uri: Uri) {
        titleView.text = ""
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
            }
            if (player.currentMediaItem?.mediaId == uri.toString()) {
                titleView.text = name.orEmpty().substringBeforeLast('.')
            }
        }
    }

    private inner class PlayerListener : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem?.let { showTitle(Uri.parse(it.mediaId)) }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // The previous video ended and the next one started.
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                oldPosition.mediaItem?.let { positions.clear(it.mediaId) }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                player.currentMediaItem?.let { positions.clear(it.mediaId) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playerView.keepScreenOn = isPlaying
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width == 0 || videoSize.height == 0) return
            val displayWidth = videoSize.width * videoSize.pixelWidthHeightRatio
            requestedOrientation = if (displayWidth > videoSize.height) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }

    /** One tap shows or hides the controls; two on a side jump back or forward. */
    private inner class TapListener : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean = playerView.performClick()

        override fun onDoubleTap(e: MotionEvent): Boolean {
            when {
                e.x < playerView.width / 3f -> player.seekBack()
                e.x > playerView.width * 2 / 3f -> player.seekForward()
                player.isPlaying -> player.pause()
                else -> player.play()
            }
            return true
        }
    }

    companion object {
        private const val EXTRA_VIDEO_IDS = "video_ids"
        private const val EXTRA_START_INDEX = "start_index"
        private const val KEY_INDEX = "index"
        private const val SEEK_STEP_MS = 10_000L
        private const val MAX_QUEUE_SIDE = 200

        /** Plays [video] and then the ones after it in [videos]. */
        internal fun createIntent(context: Context, videos: List<VideoItem>, video: VideoItem): Intent {
            // An intent has a size limit, so a very long list is cut around the chosen video.
            val position = videos.indexOf(video).coerceAtLeast(0)
            val first = (position - MAX_QUEUE_SIDE).coerceAtLeast(0)
            val last = (position + MAX_QUEUE_SIDE).coerceAtMost(videos.size)
            return Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_VIDEO_IDS, videos.subList(first, last).map { it.id }.toLongArray())
                .putExtra(EXTRA_START_INDEX, position - first)
        }
    }
}
