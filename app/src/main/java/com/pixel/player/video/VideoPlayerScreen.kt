package com.pixel.player.video

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pixel.player.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF0E1016)
private val Paper = Color(0xFFF3EFE6)
private val Chip = Color(0xFF262C3B)

private val Speeds = listOf(1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f)
private const val HOLD_SPEED = 2f
private const val SWIPE_SPAN_MS = 90_000L
private const val CONTROLS_TIMEOUT_MS = 3_500L

private fun speedLabel(speed: Float): String =
    "x" + if (speed % 1f == 0f) speed.toInt().toString() else String.format(Locale.ROOT, "%.1f", speed)

/** What a gesture is changing right now, shown until the finger lifts. */
private sealed interface GestureHint {
    data class Level(val isVolume: Boolean, val value: Float) : GestureHint
    data object HoldSpeed : GestureHint
    data class Jump(val seconds: Int) : GestureHint
}

@OptIn(UnstableApi::class)
@Composable
internal fun VideoPlayerScreen(
    state: VideoPlayerUiState,
    onBack: () -> Unit,
    onPictureInPicture: (() -> Unit)?,
    onTurn: () -> Unit,
    onAudioOnly: () -> Unit,
) {
    var showControls by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var showSpeeds by remember { mutableStateOf(false) }
    var isMenuOpen by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<GestureHint?>(null) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    fun touch() {
        lastTouch = System.currentTimeMillis()
    }

    LaunchedEffect(showControls, lastTouch, state.isPlaying, showSpeeds, isMenuOpen, scrubMs == null) {
        if (showControls && state.isPlaying && !isMenuOpen && !showSpeeds && scrubMs == null) {
            delay(CONTROLS_TIMEOUT_MS)
            showControls = false
        }
    }
    LaunchedEffect(hint) {
        if (hint is GestureHint.Jump) {
            delay(600)
            hint = null
        }
    }
    BackHandler(enabled = state.isLocked) { showControls = true }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    player = state.player
                }
            },
            update = { view ->
                view.resizeMode = if (state.isZoomed && !state.isInPictureInPicture) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (state.isInPictureInPicture) return@Box

        if (state.isAudioOnly) {
            Column(
                Modifier.fillMaxSize().background(Ink),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(R.drawable.pista_headphones), null, Modifier.size(64.dp), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.video_audio_only_hint), color = Paper, textAlign = TextAlign.Center)
            }
        }

        GestureLayer(
            state = state,
            onTap = {
                if (showSpeeds) showSpeeds = false else showControls = !showControls
                touch()
            },
            onHint = { hint = it },
            onScrub = {
                if (it != null) {
                    showSpeeds = false
                    showControls = true
                }
                scrubMs = it
                touch()
            },
        )

        if (state.isBuffering && !state.hasError) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(96.dp))
        }
        if (state.hasError) {
            Text(
                stringResource(R.string.video_player_error),
                color = Paper,
                modifier = Modifier.align(Alignment.Center).padding(bottom = 140.dp),
            )
        }

        hint?.let { HintOverlay(it) }

        AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            // Playback runs from left to right in every language.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
                    if (state.isLocked) {
                        ControlButton(
                            R.drawable.pista_lock, R.string.video_unlock,
                            Modifier.align(Alignment.CenterStart).padding(start = 24.dp).background(Ink, RoundedCornerShape(14.dp)),
                        ) {
                            state.isLocked = false
                            touch()
                        }
                    } else {
                        Controls(
                            state = state,
                            showSpeeds = showSpeeds,
                            scrubMs = scrubMs,
                            isMenuOpen = isMenuOpen,
                            onTouch = ::touch,
                            onShowSpeeds = { showSpeeds = it },
                            onMenuOpen = { isMenuOpen = it },
                            onScrub = { scrubMs = it },
                            onBack = onBack,
                            onPictureInPicture = onPictureInPicture,
                            onTurn = onTurn,
                            onAudioOnly = onAudioOnly,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureLayer(
    state: VideoPlayerUiState,
    onTap: () -> Unit,
    onHint: (GestureHint?) -> Unit,
    onScrub: (Long?) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHint by rememberUpdatedState(onHint)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val levels = remember(context) { Levels(context) }
    var isHolding by remember { mutableStateOf(false) }
    val label = stringResource(R.string.video_show_controls)
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = label }
            .pointerInput(state) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { offset ->
                        if (state.isLocked) return@detectTapGestures
                        when {
                            offset.x < size.width / 3f -> {
                                state.player.seekBack()
                                currentOnHint(GestureHint.Jump(-10))
                            }
                            offset.x > size.width * 2 / 3f -> {
                                state.player.seekForward()
                                currentOnHint(GestureHint.Jump(10))
                            }
                            else -> state.togglePlay()
                        }
                    },
                    onLongPress = {
                        if (state.isLocked || !state.player.isPlaying) return@detectTapGestures
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        isHolding = true
                        state.player.setPlaybackSpeed(maxOf(HOLD_SPEED, state.speed))
                        currentOnHint(GestureHint.HoldSpeed)
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (isHolding) {
                            isHolding = false
                            state.player.setPlaybackSpeed(state.speed)
                            currentOnHint(null)
                        }
                    },
                )
            }
            .pointerInput(state) {
                var travelled = Offset.Zero
                var isRight = false
                // The first move decides: sideways goes through the video, up and down changes a level.
                var isSideways: Boolean? = null
                var startMs = 0L
                var targetMs: Long? = null
                detectDragGestures(
                    onDragStart = { start ->
                        travelled = Offset.Zero
                        isSideways = null
                        targetMs = null
                        startMs = state.player.currentPosition
                        isRight = start.x > size.width / 2f
                        levels.begin(isRight)
                    },
                    onDragCancel = {
                        currentOnHint(null)
                        if (targetMs != null) currentOnScrub(null)
                    },
                    onDragEnd = {
                        currentOnHint(null)
                        val target = targetMs
                        if (target != null) {
                            state.player.seekTo(target)
                            currentOnScrub(null)
                        } else if (state.isShorts && !state.isLocked && isSideways == false) {
                            if (travelled.y < -size.height / 8f) state.player.seekToNextMediaItem()
                            if (travelled.y > size.height / 8f) state.player.seekToPreviousMediaItem()
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    travelled += amount
                    if (state.isLocked || isHolding) return@detectDragGestures
                    val sideways = isSideways ?: (abs(travelled.x) > abs(travelled.y)).also { isSideways = it }
                    if (sideways) {
                        val duration = state.durationMs
                        if (duration <= 0L) return@detectDragGestures
                        // The whole width is a minute and a half, or all of a shorter video.
                        val span = minOf(duration, SWIPE_SPAN_MS)
                        val target = (startMs + (travelled.x / size.width * span).toLong()).coerceIn(0L, duration)
                        targetMs = target
                        currentOnScrub(target)
                    } else if (!state.isShorts) {
                        val value = levels.change(isRight, -travelled.y / (size.height * 0.8f))
                        currentOnHint(GestureHint.Level(isRight, value))
                    }
                }
            }
    )
}

/** The media volume and this window's brightness, both from 0 to 1. */
private class Levels(context: Context) {
    private val activity = context as? Activity
    private val audio = context.getSystemService(AudioManager::class.java)
    private val resolver = context.contentResolver
    private val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private var start = 0f

    fun begin(isVolume: Boolean) {
        start = if (isVolume) {
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
        } else {
            val own = activity?.window?.attributes?.screenBrightness ?: -1f
            if (own >= 0f) own else Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        }.coerceIn(0f, 1f)
    }

    fun change(isVolume: Boolean, delta: Float): Float {
        val value = (start + delta).coerceIn(0f, 1f)
        if (isVolume) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * maxVolume).roundToInt(), 0) }
        } else {
            activity?.window?.let { window ->
                window.attributes = window.attributes.apply { screenBrightness = value.coerceAtLeast(0.01f) }
            }
        }
        return value
    }
}

@Composable
private fun BoxScope.HintOverlay(hint: GestureHint) {
    when (hint) {
        is GestureHint.Level -> Column(
            modifier = Modifier
                .align(if (hint.isVolume) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 48.dp)
                .background(Ink, RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${(hint.value * 100).roundToInt()}", color = Paper, fontWeight = FontWeight.Bold)
            Box(Modifier.size(10.dp, 130.dp).clip(RoundedCornerShape(5.dp)).background(Chip), Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(hint.value).background(MaterialTheme.colorScheme.primary))
            }
            Icon(
                painterResource(if (hint.isVolume) R.drawable.pista_volume else R.drawable.pista_brightness),
                stringResource(if (hint.isVolume) R.string.video_volume else R.string.video_brightness),
                tint = Paper,
            )
        }
        GestureHint.HoldSpeed -> HintPill(speedLabel(HOLD_SPEED), Modifier.align(Alignment.TopCenter))
        is GestureHint.Jump -> HintPill(
            if (hint.seconds > 0) "+${hint.seconds}" else "−${-hint.seconds}",
            Modifier.align(if (hint.seconds > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 64.dp),
        )
    }
}

@Composable
private fun HintPill(text: String, modifier: Modifier) {
    Text(
        text,
        color = Paper,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .padding(top = 28.dp)
            .background(Ink, RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
    )
}

@Composable
private fun ControlButton(
    icon: Int,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    isOn: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = modifier.size(44.dp)) {
        Icon(painterResource(icon), stringResource(label), tint = if (isOn) MaterialTheme.colorScheme.primary else Paper)
    }
}

@Composable
private fun BoxScope.Controls(
    state: VideoPlayerUiState,
    showSpeeds: Boolean,
    scrubMs: Long?,
    isMenuOpen: Boolean,
    onTouch: () -> Unit,
    onShowSpeeds: (Boolean) -> Unit,
    onMenuOpen: (Boolean) -> Unit,
    onScrub: (Long?) -> Unit,
    onBack: () -> Unit,
    onPictureInPicture: (() -> Unit)?,
    onTurn: () -> Unit,
    onAudioOnly: () -> Unit,
) {
    val isScrubbing = scrubMs != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth > maxHeight
        if (!isScrubbing) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControlButton(R.drawable.rounded_arrow_back_24, R.string.video_back, onClick = onBack)
                Text(
                    state.title,
                    color = Paper,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TracksButton(state, C.TRACK_TYPE_TEXT, onMenuOpen)
                TracksButton(state, C.TRACK_TYPE_AUDIO, onMenuOpen)
            }
            Row(
                Modifier.align(Alignment.Center).padding(bottom = if (isWide) 56.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.player.seekBack(); onTouch() }, Modifier.size(64.dp)) {
                    Icon(painterResource(R.drawable.pista_back_10), stringResource(R.string.video_back_10), Modifier.size(44.dp), Paper)
                }
                val playLabel = stringResource(if (state.isPlaying) R.string.video_pause else R.string.video_play)
                Box(
                    Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClickLabel = playLabel) { state.togglePlay(); onTouch() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.pista_pause else R.drawable.pista_play),
                        playLabel,
                        Modifier.size(40.dp),
                        MaterialTheme.colorScheme.onPrimary,
                    )
                }
                IconButton(onClick = { state.player.seekForward(); onTouch() }, Modifier.size(64.dp)) {
                    Icon(painterResource(R.drawable.pista_forward_10), stringResource(R.string.video_forward_10), Modifier.size(44.dp), Paper)
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Ink.copy(alpha = 0.55f))
                .padding(top = 6.dp, bottom = if (isWide) 12.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ProgressLine(state, scrubMs, onScrub, onTouch)
            if (isScrubbing) return@Column
            val buttons: @Composable () -> Unit = {
                ControlButton(R.drawable.pista_lock_open, R.string.video_lock) { state.isLocked = true }
                ControlButton(
                    if (state.isMuted) R.drawable.pista_volume_off else R.drawable.pista_volume,
                    if (state.isMuted) R.string.video_unmute else R.string.video_mute,
                    isOn = state.isMuted,
                ) { state.toggleMute(); onTouch() }
                if (onPictureInPicture != null) {
                    ControlButton(R.drawable.pista_pip, R.string.video_floating, onClick = onPictureInPicture)
                }
                ControlButton(R.drawable.pista_fit, R.string.video_fit, isOn = state.isZoomed) {
                    state.isZoomed = !state.isZoomed
                    onTouch()
                }
                if (onPictureInPicture != null) {
                    ControlButton(R.drawable.pista_headphones, R.string.video_audio_only, isOn = state.isAudioOnly) {
                        onAudioOnly()
                        onTouch()
                    }
                }
                if (!state.isShorts) {
                    ControlButton(R.drawable.pista_turn, R.string.video_turn) { onTurn(); onTouch() }
                }
                SpeedButton(state.speed, showSpeeds) { onShowSpeeds(!showSpeeds) }
            }
            val shelf: @Composable (Modifier) -> Unit = { modifier ->
                if (showSpeeds) {
                    SpeedRow(state, modifier) { onShowSpeeds(false); onTouch() }
                } else {
                    VideoStrip(state, modifier, onTouch)
                }
            }
            if (isWide) {
                Row(Modifier.fillMaxWidth().height(76.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    buttons()
                    shelf(Modifier.weight(1f).padding(start = 12.dp))
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) { buttons() }
                Box(Modifier.fillMaxWidth().height(92.dp), Alignment.CenterStart) { shelf(Modifier.fillMaxWidth()) }
            }
        }
    }
}

@Composable
private fun SpeedButton(speed: Float, isOpen: Boolean, onClick: () -> Unit) {
    val isOn = isOpen || speed != 1f
    val label = stringResource(R.string.video_speed)
    Box(
        Modifier
            .size(52.dp, 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isOn) MaterialTheme.colorScheme.primary else Chip)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(speedLabel(speed), color = if (isOn) MaterialTheme.colorScheme.onPrimary else Paper, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SpeedRow(state: VideoPlayerUiState, modifier: Modifier, onPicked: () -> Unit) {
    Row(modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Speeds.forEach { speed ->
            val isOn = speed == state.speed
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isOn) MaterialTheme.colorScheme.primary else Chip)
                    .clickable { state.changeSpeed(speed); onPicked() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    speedLabel(speed),
                    color = if (isOn) MaterialTheme.colorScheme.onPrimary else Paper,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The other videos of the queue: the same folder for long ones, the other shorts for a short. */
@Composable
private fun VideoStrip(state: VideoPlayerUiState, modifier: Modifier, onTouch: () -> Unit) {
    if (state.items.size < 2) return
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    LaunchedEffect(state.index) { listState.animateScrollToItem((state.index - 1).coerceAtLeast(0)) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.filter { it }.collect { onTouch() }
    }
    val width = if (state.isShorts) 54.dp else 108.dp
    val height = if (state.isShorts) 76.dp else 61.dp
    LazyRow(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(state.items, key = { index, _ -> index }) { index, uri ->
            val isCurrent = index == state.index
            VideoThumbnail(
                uri = uri,
                modifier = Modifier
                    .size(width, height)
                    .then(
                        if (isCurrent) {
                            Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        if (!isCurrent) state.player.seekTo(index, 0L)
                        state.player.play()
                        onTouch()
                    },
            )
        }
    }
}

@Composable
private fun ProgressLine(state: VideoPlayerUiState, scrubMs: Long?, onScrub: (Long?) -> Unit, onTouch: () -> Unit) {
    var positionMs by remember { mutableLongStateOf(state.player.currentPosition) }
    LaunchedEffect(state.index, state.isPlaying, scrubMs == null) {
        while (true) {
            positionMs = state.player.currentPosition
            delay(250)
        }
    }
    val duration = state.durationMs.coerceAtLeast(1L)
    val shown = (scrubMs ?: positionMs).coerceIn(0L, duration)
    val currentScrub by rememberUpdatedState(scrubMs)
    Column(Modifier.fillMaxWidth()) {
        if (scrubMs != null) {
            ScrubPreview(state, scrubMs, startMs = positionMs, fraction = shown.toFloat() / duration)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatVideoDuration(shown), color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Slider(
                value = shown.toFloat() / duration,
                onValueChange = {
                    onScrub((it * duration).toLong())
                    onTouch()
                },
                onValueChangeFinished = {
                    currentScrub?.let {
                        state.player.seekTo(it)
                        positionMs = it
                    }
                    onScrub(null)
                    onTouch()
                },
                enabled = state.durationMs > 0L,
                colors = SliderDefaults.colors(inactiveTrackColor = Paper.copy(alpha = 0.3f)),
                modifier = Modifier.weight(1f).height(36.dp),
            )
            Text(formatVideoDuration(state.durationMs), color = Paper, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The scene under the finger, above the line and following it. */
@Composable
private fun ScrubPreview(state: VideoPlayerUiState, scrubMs: Long, startMs: Long, fraction: Float) {
    val context = LocalContext.current
    val uri = state.items.getOrNull(state.index) ?: return
    val target by rememberUpdatedState(scrubMs)
    val start = remember { startMs }
    val frame by produceState<ImageBitmap?>(null, uri) {
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                // Only the latest place matters: the ones passed meanwhile are skipped.
                snapshotFlow { target / 1000 * 1000 }.conflate().collect { ms ->
                    val bitmap: Bitmap? = retriever.getScaledFrameAtTime(
                        ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360
                    )
                    if (bitmap != null) value = bitmap.asImageBitmap()
                }
            } catch (e: RuntimeException) {
                // No picture for this file; the times are still shown.
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val previewWidth = 200.dp
        val x = (maxWidth * fraction - previewWidth / 2).coerceIn(12.dp, (maxWidth - previewWidth - 12.dp).coerceAtLeast(12.dp))
        Column(
            Modifier.offset(x = x).width(previewWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(116.dp).border(3.dp, Paper, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp)).background(Ink),
                Alignment.Center,
            ) {
                frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            val moved = (scrubMs - start) / 1000
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(formatVideoDuration(scrubMs), color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    (if (moved < 0) "−" else "+") + formatVideoDuration(abs(moved) * 1000),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Subtitles or audio tracks, shown only when the file has some to choose from. */
@Composable
private fun TracksButton(state: VideoPlayerUiState, type: Int, onMenuOpen: (Boolean) -> Unit) {
    val groups = state.tracks.groups.filter { it.type == type && it.isSupported }
    val isText = type == C.TRACK_TYPE_TEXT
    if (groups.isEmpty() || (!isText && groups.sumOf { it.length } < 2)) return
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { onMenuOpen(expanded) }
    Box {
        ControlButton(
            if (isText) R.drawable.pista_subtitles else R.drawable.pista_audio_track,
            if (isText) R.string.video_subtitles else R.string.video_audio_track,
            isOn = isText && groups.any { it.isSelected },
        ) { expanded = true }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            if (isText) {
                TrackItem(stringResource(R.string.video_subtitles_off), groups.none { it.isSelected }) {
                    state.turnSubtitlesOff()
                    expanded = false
                }
            }
            var number = 0
            groups.forEach { group ->
                for (track in 0 until group.length) {
                    number++
                    val format = group.getTrackFormat(track)
                    val name = format.label
                        ?: format.language?.let { Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.video_track_number, number)
                    TrackItem(name, group.isTrackSelected(track)) {
                        state.select(group, track)
                        expanded = false
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackItem(name: String, isSelected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                name,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Unspecified,
            )
        },
        onClick = onClick,
    )
}

@Composable
internal fun VideoThumbnail(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val thumbnail by produceState(VideoThumbnails.cached(uri), uri) {
        value = VideoThumbnails.load(context, uri)
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) {
        val image = thumbnail
        if (image != null) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(painterResource(R.drawable.ic_videos_24), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
