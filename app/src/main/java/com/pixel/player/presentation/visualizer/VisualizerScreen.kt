package com.pixel.player.presentation.visualizer

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.VisualizerPreferences
import com.pixel.player.data.preferences.VisualizerStyle
import com.pixel.player.data.service.player.visualizer.VisualizerSession
import com.pixel.player.presentation.components.ReportPageColor
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.utils.LocalCoveredByPlayer
import com.pixel.player.presentation.utils.ScreenAwakeCoordinator
import com.pixel.player.presentation.utils.collectSliceAsState
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay

private const val CONTROLS_TIMEOUT_MS = 4_000L
private const val COVER_SHARE = 0.42f
private val MaxCoverSize = 340.dp
private const val SCREEN_AWAKE_REQUESTER = "VisualizerScreen"

/**
 * The playing music as moving shapes in the colors of its cover, over the whole screen. A tap
 * shows the controls for a few seconds.
 */
@Composable
fun VisualizerScreen(onBackClick: () -> Unit, playerViewModel: PlayerViewModel) {
    val viewModel: VisualizerViewModel = hiltViewModel()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isPlaying by playerViewModel.stablePlayerState.collectSliceAsState { it.isPlaying }

    ImmersiveWindow()
    KeepScreenOn(isPlaying)
    LiveSignal(viewModel.session, isPlaying)
    ReportPageColor(Color.Black)

    val loaded = preferences
    if (loaded == null) {
        Spacer(Modifier.fillMaxSize().background(Color.Black))
    } else {
        VisualizerContent(
            preferences = loaded,
            session = viewModel.session,
            isPlaying = isPlaying,
            playerViewModel = playerViewModel,
            onStyleChange = viewModel::setStyle,
            onBackClick = onBackClick
        )
    }
}

@Composable
private fun VisualizerContent(
    preferences: VisualizerPreferences,
    session: VisualizerSession,
    isPlaying: Boolean,
    playerViewModel: PlayerViewModel,
    onStyleChange: (VisualizerStyle) -> Unit,
    onBackClick: () -> Unit
) {
    val song by playerViewModel.stablePlayerState.collectSliceAsState { it.currentSong }
    val showPauseButton by playerViewModel.stablePlayerState.collectSliceAsState { it.showPauseButton }
    val coverColors by playerViewModel.currentAlbumArtColorSchemePair.collectAsStateWithLifecycle()
    val appColors = MaterialTheme.colorScheme
    val palette = remember(coverColors, appColors) { VisualizerPalette.from(coverColors?.dark ?: appColors) }
    val isCalm = !rememberSystemAnimationsEnabled()
    val motion = rememberVisualizerMotion(
        palette = palette,
        response = remember(preferences, isCalm) { VisualizerResponse(preferences, isCalm) },
        isPlaying = isPlaying,
        signal = remember(session) { { _: Float -> session.latestFrame() } }
    )

    var areControlsShown by rememberSaveable { mutableStateOf(true) }
    var uses by remember { mutableIntStateOf(0) }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(areControlsShown, uses) {
        if (!areControlsShown) return@LaunchedEffect
        delay(
            accessibility?.calculateRecommendedTimeoutMillis(
                originalTimeoutMillis = CONTROLS_TIMEOUT_MS,
                containsIcons = true,
                containsText = true,
                containsControls = true
            ) ?: CONTROLS_TIMEOUT_MS
        )
        areControlsShown = false
    }

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = stringResource(
                    if (areControlsShown) R.string.visualizer_hide_controls else R.string.visualizer_show_controls
                )
            ) { areControlsShown = !areControlsShown }
    ) {
        val shownCover = song?.takeIf { preferences.showCover }
        val coverSize = (minOf(maxWidth, maxHeight) * COVER_SHARE).coerceAtMost(MaxCoverSize)
        VisualizerCanvas(
            style = preferences.style,
            motion = motion,
            modifier = Modifier.fillMaxSize(),
            coverRadius = if (shownCover != null) coverSize / 2 else 0.dp
        )
        if (shownCover != null) {
            SmartImage(
                model = shownCover.albumArtUriString,
                contentDescription = null,
                shape = CircleShape,
                targetSize = rememberArtworkTargetSize(coverSize, maxPx = 1_024),
                modifier = Modifier
                    .size(coverSize)
                    .graphicsLayer {
                        motion.observe()
                        val scale = 1f + 0.05f * motion.pulse
                        scaleX = scale
                        scaleY = scale
                    }
            )
        }

        @OptIn(ExperimentalLayoutApi::class)
        // The room of the hidden bars stays free, so nothing moves when they come and go.
        val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        AnimatedVisibility(
            visible = areControlsShown,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopControls(
                style = preferences.style,
                onBackClick = onBackClick,
                onStyleClick = {
                    uses++
                    onStyleChange(preferences.style.next)
                },
                modifier = Modifier
                    .windowInsetsPadding(insets)
                    .padding(16.dp)
            )
        }
        AnimatedVisibility(
            visible = areControlsShown,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PlaybackControls(
                song = song,
                showPauseButton = showPauseButton,
                accent = Color(palette.first),
                onAccent = Color(palette.background),
                onPrevious = {
                    uses++
                    playerViewModel.previousSong()
                },
                onPlayPause = {
                    uses++
                    playerViewModel.playPause()
                },
                onNext = {
                    uses++
                    playerViewModel.nextSong()
                },
                modifier = Modifier
                    .windowInsetsPadding(insets)
                    .padding(16.dp)
            )
        }
        AnimatedVisibility(
            visible = !areControlsShown && preferences.showTitle && song != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            SongTitle(
                song = song,
                modifier = Modifier
                    .windowInsetsPadding(insets)
                    .padding(horizontal = 32.dp, vertical = 24.dp)
            )
        }
    }
}

@Composable
private fun TopControls(
    style: VisualizerStyle,
    onBackClick: () -> Unit,
    onStyleClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledIconButton(
            onClick = onBackClick,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = ControlsColor,
                contentColor = Color.White
            ),
            modifier = Modifier.size(48.dp)
        ) {
            Icon(painterResource(R.drawable.rounded_arrow_back_24), stringResource(R.string.auth_cd_back))
        }
        FilledTonalButton(
            onClick = onStyleClick,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = ControlsColor,
                contentColor = Color.White
            )
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                stringResource(R.string.visualizer_change_style),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(style.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PlaybackControls(
    song: Song?,
    showPauseButton: Boolean,
    accent: Color,
    onAccent: Color,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(ControlsColor)
            // A tap that misses a button does not hide them all.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        SongTitle(song)
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SkipButton(R.drawable.rounded_skip_previous_24, stringResource(R.string.previous_track), onPrevious)
            FilledIconButton(
                onClick = onPlayPause,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = accent,
                    contentColor = onAccent
                ),
                modifier = Modifier.size(72.dp)
            ) {
                Icon(
                    painterResource(
                        if (showPauseButton) R.drawable.rounded_pause_24 else R.drawable.rounded_play_arrow_24
                    ),
                    stringResource(if (showPauseButton) R.string.cd_pause else R.string.cd_play),
                    modifier = Modifier.size(36.dp)
                )
            }
            SkipButton(R.drawable.rounded_skip_next_24, stringResource(R.string.next_track), onNext)
        }
    }
}

@Composable
private fun SkipButton(iconRes: Int, label: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = Color.White.copy(alpha = 0.14f),
            contentColor = Color.White
        ),
        modifier = Modifier.size(56.dp)
    ) {
        Icon(painterResource(iconRes), label, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun SongTitle(song: Song?, modifier: Modifier = Modifier) {
    if (song == null) return
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = song.title,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = remember(song) { song.displayArtist },
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Hides the system bars while the screen is in front; a swipe from the edge shows them for a moment. */
@Composable
private fun ImmersiveWindow() {
    val window = LocalActivity.current?.window ?: return
    LifecycleResumeEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onPauseOrDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previousBehavior
        }
    }
}

/** A paused visualizer stands still, so the screen may then turn off as usual. */
@Composable
private fun KeepScreenOn(isPlaying: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, isPlaying) {
        ScreenAwakeCoordinator.request(SCREEN_AWAKE_REQUESTER, isPlaying, view)
        onDispose { ScreenAwakeCoordinator.request(SCREEN_AWAKE_REQUESTER, false, view) }
    }
}

/** Takes the music's signal while the screen can be seen, and works on it only while it plays. */
@Composable
private fun LiveSignal(session: VisualizerSession, isPlaying: Boolean) {
    LifecycleStartEffect(session) {
        session.open()
        onStopOrDispose { session.close() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isCovered = LocalCoveredByPlayer.current.value
    LaunchedEffect(session, lifecycle, isPlaying, isCovered) {
        if (isPlaying && !isCovered) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { session.analyze() }
    }
}

/** Behind the controls, dark enough for white text over any style. */
private val ControlsColor = Color.Black.copy(alpha = 0.55f)
