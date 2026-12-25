package com.pixel.player.presentation.components.external

import com.pixel.player.ui.theme.appCornerShape
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.pixel.player.presentation.components.player.playPauseButtonColors
import com.pixel.player.R
import com.pixel.player.data.preferences.sanitizeNavBarCornerRadius
import com.pixel.player.presentation.components.OptimizedAlbumArt
import com.pixel.player.presentation.components.WavySliderExpressive
import com.pixel.player.presentation.components.player.AnimatedPlaybackControls
import com.pixel.player.presentation.components.player.seekbar.rememberSeekbarScrub
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.viewmodel.ExternalFileState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.closesCard
import com.pixel.player.presentation.viewmodel.songInCard
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatDuration
import com.pixel.player.utils.titleLabel
import kotlin.math.roundToLong

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExternalPlayerOverlay(
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit,
    onOpenFullPlayer: () -> Unit
) {
    val stablePlayerState by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val navBarCornerRadiusRaw by playerViewModel.navBarCornerRadius.collectAsStateWithLifecycle()
    val navBarCornerRadius = sanitizeNavBarCornerRadius(navBarCornerRadiusRaw)
    val externalFileState by playerViewModel.externalFileState.collectAsStateWithLifecycle()
    val currentSong = externalFileState.songInCard(stablePlayerState.currentSong)
    val nothingRestored by playerViewModel.nothingRestored.collectAsStateWithLifecycle()

    var hadSong by remember { mutableStateOf(false) }

    val sheetShape = appCornerShape(navBarCornerRadius.dp)

    val controlAnimationSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        )
    }

    LaunchedEffect(currentSong == null, externalFileState, nothingRestored) {
        if (currentSong != null) hadSong = true
        if (externalFileState.closesCard(currentSong, hadSong, nothingRestored)) onDismiss()
    }

    // The system closes the activity only after its back animation, and the song could start until
    // then. While a file is opened, back closes the card at once instead.
    BackHandler(enabled = externalFileState is ExternalFileState.Opening, onBack = onDismiss)

    val backgroundScrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()
    val bottomPadding = safePadding.calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundScrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
        )

        Surface(
            tonalElevation = 12.dp,
            shadowElevation = 20.dp,
            shape = sheetShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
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
                val totalDuration = stablePlayerState.totalDuration.coerceAtLeast(0L)
                val colorScheme = MaterialTheme.colorScheme
                val skipContainer = colorScheme.secondaryFixedDim
                val skipContent = colorScheme.onSecondaryFixed
                val (playPauseContainer, playPauseContent) = playPauseButtonColors(
                    colorScheme = colorScheme,
                    background = colorScheme.surfaceContainerHigh
                )
                val progressColor = colorScheme.primary

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 24.dp)
                        .padding(bottom = bottomPadding)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                targetSize = rememberArtworkTargetSize(96.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleLabel(currentSong.title),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = artistLabel(currentSong.displayArtist),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = albumLabel(currentSong.album),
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
                        isPlaying = stablePlayerState.isPlaying,
                        progressColor = progressColor,
                        playerViewModel = playerViewModel
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    AnimatedPlaybackControls(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                            isPlayingProvider = { stablePlayerState.showPauseButton },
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
                        shape = appCornerShape(16.dp),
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

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ExternalPlayerProgressSection(
    songId: String,
    totalDuration: Long,
    isPlaying: Boolean,
    progressColor: androidx.compose.ui.graphics.Color,
    playerViewModel: PlayerViewModel
) {
    val playbackPosition by playerViewModel.currentPlaybackPosition.collectAsStateWithLifecycle()
    val position = playbackPosition.coerceIn(0L, totalDuration)
    val progressFraction = if (totalDuration > 0) position.toFloat() / totalDuration else 0f

    val scrub = rememberSeekbarScrub(songId) { progressFraction }

    WavySliderExpressive(
        value = scrub::shown,
        enabled = totalDuration > 0,
        onValueChange = { scrub.drag(it) },
        onValueCommit = { finalFraction ->
            if (scrub.release(finalFraction)) {
                playerViewModel.seekTo((finalFraction * totalDuration).roundToLong())
            }
        },
        onValueCancel = scrub::cancel,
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
