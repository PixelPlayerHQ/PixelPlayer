package com.lostf1sh.pixelplayeross.presentation.components.external

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import coil.size.Size
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.sanitizeNavBarCornerRadius
import com.lostf1sh.pixelplayeross.presentation.components.OptimizedAlbumArt
import com.lostf1sh.pixelplayeross.presentation.components.WavySliderExpressive
import com.lostf1sh.pixelplayeross.presentation.components.player.AnimatedPlaybackControls
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.utils.formatDuration
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@androidx.compose.runtime.Immutable
private data class ExternalPlayerSlice(
    val currentSong: Song? = null,
    val totalDuration: Long = 0L,
    val isPlaying: Boolean = false
)

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExternalPlayerOverlay(
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit,
    onOpenFullPlayer: () -> Unit
) {
    val initialSlice = remember(playerViewModel) {
        val s = playerViewModel.stablePlayerState.value
        ExternalPlayerSlice(
            currentSong = s.currentSong,
            totalDuration = s.totalDuration,
            isPlaying = s.isPlaying
        )
    }
    val playerSlice by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { s ->
                ExternalPlayerSlice(
                    currentSong = s.currentSong,
                    totalDuration = s.totalDuration,
                    isPlaying = s.isPlaying
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialSlice)
    val navBarCornerRadiusRaw by playerViewModel.navBarCornerRadius.collectAsStateWithLifecycle()
    val navBarCornerRadius = sanitizeNavBarCornerRadius(navBarCornerRadiusRaw)
    val currentSong = playerSlice.currentSong

    var sheetVisible by remember { mutableStateOf(true) }
    var awaitingSong by remember { mutableStateOf(true) }

    val sheetShape = remember(navBarCornerRadius) {
        val radiusDp = navBarCornerRadius.dp
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = radiusDp,
            smoothnessAsPercentTR = 60,
            cornerRadiusTR = radiusDp,
            smoothnessAsPercentTL = 60,
            cornerRadiusBL = radiusDp,
            smoothnessAsPercentBR = 60,
            cornerRadiusBR = radiusDp,
            smoothnessAsPercentBL = 60
        )
    }

    val controlAnimationSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        )
    }

    LaunchedEffect(currentSong) {
        if (currentSong != null) {
            awaitingSong = false
            sheetVisible = true
        } else if (!awaitingSong) {
            sheetVisible = false
            onDismiss()
        }
    }

    BackHandler(enabled = sheetVisible) {
        onDismiss()
    }

    val backgroundScrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()
    val bottomPadding = safePadding.calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = sheetVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundScrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = sheetVisible,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                tonalElevation = 12.dp,
                shadowElevation = 20.dp,
                shape = sheetShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                if (currentSong == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ContainedLoadingIndicator()
                    }
                } else {
                    val totalDuration = playerSlice.totalDuration.coerceAtLeast(0L)
                    val colorScheme = MaterialTheme.colorScheme
                    val skipContainer = colorScheme.secondaryFixedDim
                    val skipContent = colorScheme.onSecondaryFixed
                    val playPauseContainer = colorScheme.tertiaryFixedDim
                    val playPauseContent = colorScheme.onTertiaryFixed
                    val progressColor = colorScheme.primary

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 24.dp)
                            .padding(bottom = bottomPadding)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp)
                        ) {
                            Spacer(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .width(40.dp)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                tonalElevation = 4.dp
                            ) {
                                OptimizedAlbumArt(
                                    uri = currentSong.albumArtUriString,
                                    title = currentSong.title,
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(RoundedCornerShape(18.dp)),
                                    targetSize = Size(192, 192)
                                )
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentSong.title,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = currentSong.displayArtist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = currentSong.album,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        ExternalPlayerProgressSection(
                            songId = currentSong.id,
                            totalDuration = totalDuration,
                            isPlaying = playerSlice.isPlaying,
                            playbackPositionFlow = playerViewModel.currentPlaybackPosition,
                            progressColor = progressColor,
                            onSeekTo = playerViewModel::seekTo
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        AnimatedPlaybackControls(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            isPlayingProvider = { playerSlice.isPlaying },
                            onPrevious = playerViewModel::previousSong,
                            onPlayPause = playerViewModel::playPause,
                            onNext = playerViewModel::nextSong,
                            height = 76.dp,
                            pressAnimationSpec = controlAnimationSpec,
                            colorOtherButtons = skipContainer,
                            colorPlayPause = playPauseContainer,
                            tintPlayPauseIcon = playPauseContent,
                            tintOtherIcons = skipContent,
                            colorPreviousButton = skipContainer,
                            colorNextButton = skipContainer,
                            tintPreviousIcon = skipContent,
                            tintNextIcon = skipContent
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        FilledTonalButton(
                            onClick = onOpenFullPlayer,
                            modifier = Modifier.fillMaxWidth(),
                            shape = AbsoluteSmoothCornerShape(
                                cornerRadiusTR = 16.dp,
                                smoothnessAsPercentTR = 60,
                                cornerRadiusBL = 16.dp,
                                smoothnessAsPercentTL = 60,
                                cornerRadiusTL = 16.dp,
                                smoothnessAsPercentBL = 60,
                                cornerRadiusBR = 16.dp,
                                smoothnessAsPercentBR = 60
                            ),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text(
                                modifier = Modifier.padding(vertical = 10.dp),
                                text = stringResource(id = R.string.open_full_player),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalPlayerProgressSection(
    songId: String,
    totalDuration: Long,
    isPlaying: Boolean,
    playbackPositionFlow: StateFlow<Long>,
    progressColor: androidx.compose.ui.graphics.Color,
    onSeekTo: (Long) -> Unit
) {
    val playbackPosition by playbackPositionFlow.collectAsStateWithLifecycle()
    val position = playbackPosition.coerceIn(0L, totalDuration)
    val progressFraction = if (totalDuration > 0) position.toFloat() / totalDuration else 0f

    // Keep this state identity stable: WavySliderExpressive tracks the value it is
    // given, so replacing the state object mid-playback would strand the slider.
    var sliderPosition by remember { mutableFloatStateOf(progressFraction) }
    var isUserScrubbing by remember { mutableStateOf(false) }
    var pendingSeekFraction by remember { mutableFloatStateOf(-1f) }
    var pendingSeekAtMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(songId) {
        isUserScrubbing = false
        pendingSeekFraction = -1f
        sliderPosition = progressFraction
    }

    LaunchedEffect(progressFraction, isUserScrubbing) {
        if (isUserScrubbing) return@LaunchedEffect
        if (pendingSeekFraction >= 0f) {
            // Hold the committed position until playback reports it, so the slider
            // does not jump back to the pre-seek spot for a tick.
            val settled = abs(progressFraction - pendingSeekFraction) < 0.04f ||
                System.currentTimeMillis() - pendingSeekAtMs > 5000L
            if (!settled) return@LaunchedEffect
            pendingSeekFraction = -1f
        }
        sliderPosition = progressFraction
    }

    WavySliderExpressive(
        value = { sliderPosition },
        enabled = totalDuration > 0,
        onValueChange = { newValue ->
            isUserScrubbing = true
            sliderPosition = newValue.coerceIn(0f, 1f)
        },
        onValueCommit = { finalValue ->
            val finalFraction = finalValue.coerceIn(0f, 1f)
            sliderPosition = finalFraction
            val targetPosition = (finalFraction * totalDuration).roundToLong()
            onSeekTo(targetPosition)
            pendingSeekFraction = finalFraction
            pendingSeekAtMs = System.currentTimeMillis()
            isUserScrubbing = false
        },
        activeTrackColor = progressColor,
        inactiveTrackColor = progressColor.copy(alpha = 0.2f),
        thumbColor = progressColor,
        wavelength = 30.dp,
        isPlaying = isPlaying,
        semanticsLabel = stringResource(R.string.cd_playback_position)
    )

    Spacer(modifier = Modifier.height(8.dp))

    // Match the always-LTR seek bar above.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDuration(position),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatDuration(totalDuration),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
