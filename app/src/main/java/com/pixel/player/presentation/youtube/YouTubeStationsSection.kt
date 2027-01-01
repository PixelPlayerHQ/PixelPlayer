package com.pixel.player.presentation.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeStation
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.subcomps.PlayingEqIcon
import com.pixel.player.presentation.viewmodel.KeepPlayingViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.artistLabel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

private val LabelScrimFade = 48.dp

/**
 * The stations in a carousel like Home's other ones. [playingQueueName] is the queue that plays
 * right now, see [rememberPlayingQueueName]; its station shows moving bars. [onShowAll] is behind
 * the title.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YouTubeStationsSection(
    stations: ImmutableList<YouTubeStation>,
    startingArtistId: Long?,
    onStart: (YouTubeStation) -> Unit,
    modifier: Modifier = Modifier,
    playingQueueName: String? = null,
    onShowAll: (() -> Unit)? = null,
) {
    if (stations.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        YouTubeSectionHeader(title = stringResource(R.string.youtube_stations_title), onShowAll = onShowAll)
        // As in HomeMediaCarousel: level behind the name, so it is readable on a white cover.
        val scrimFadePx = with(LocalDensity.current) { LabelScrimFade.toPx() }
        val scrimBrush = remember(scrimFadePx) {
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                endY = scrimFadePx
            )
        }
        HorizontalMultiBrowseCarousel(
            state = rememberCarouselState { stations.size },
            preferredItemWidth = 182.dp,
            itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .padding(top = 2.dp)
                .fillMaxWidth()
                .height(148.dp)
        ) { index ->
            val station = stations.getOrNull(index) ?: return@HorizontalMultiBrowseCarousel
            val name = artistLabel(station.artistName)
            val startLabel = stringResource(R.string.youtube_station_start, name)
            val isStarting = station.artistId == startingArtistId
            val isPlaying = playingQueueName != null &&
                playingQueueName == stringResource(R.string.youtube_station_name, station.artistName)
            val stateLabel = when {
                isStarting -> stringResource(R.string.youtube_station_starting)
                isPlaying -> stringResource(R.string.library_m3e_now_playing)
                else -> null
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .maskClip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClickLabel = startLabel, role = Role.Button) { onStart(station) }
                    .semantics { if (stateLabel != null) stateDescription = stateLabel }
            ) {
                SmartImage(
                    model = station.artworkUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    targetSize = Size(512, 512),
                    modifier = Modifier.fillMaxSize()
                )
                // Name and icon fade out as the card shrinks toward the carousel's edges.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val info = carouselItemDrawInfo
                            val span = info.maxSize - info.minSize
                            alpha = if (span <= 0f) 1f else ((info.size - info.minSize) / span).coerceIn(0f, 1f)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .size(30.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isStarting -> LoadingIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                            isPlaying -> PlayingEqIcon(color = Color.White, modifier = Modifier.size(14.dp))
                            else -> Icon(
                                imageVector = Icons.Rounded.Sensors,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(scrimBrush)
                            .padding(start = 16.dp, top = LabelScrimFade, end = 8.dp, bottom = 14.dp)
                    )
                }
            }
        }
    }
}

/** The name of the queue while it plays, and null while nothing does. */
@Composable
fun rememberPlayingQueueName(playerViewModel: PlayerViewModel): State<String?> =
    remember(playerViewModel) {
        combine(playerViewModel.queueOrigin, playerViewModel.playbackHighlightState) { origin, playback ->
            origin.name.takeIf { playback.isPlaying }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

/**
 * Plays the stations and radios [viewModel] has made ready, and says why one could not start. One
 * that is still on its way when the screen is left does not play. [rememberYouTubeActions]
 * includes this.
 */
@Composable
fun YouTubeStationEvents(viewModel: YouTubeStationsViewModel, playerViewModel: PlayerViewModel) {
    val keepPlayingViewModel: KeepPlayingViewModel = hiltViewModel()
    val resources = LocalResources.current
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelStart() }
    }
    LaunchedEffect(viewModel, playerViewModel, keepPlayingViewModel, resources) {
        fun tell(problem: YouTubeProblem) = playerViewModel.sendToast(resources.getString(problem.messageRes))
        viewModel.starts.collect { start ->
            playerViewModel.playWhenLoaded(start::awaitSongs) { load ->
                when (load) {
                    is YouTubeLoad.Ready -> {
                        val first = load.value.firstOrNull()
                        if (first == null) {
                            tell(YouTubeProblem.UNAVAILABLE)
                        } else {
                            keepPlayingViewModel.beginRadio(first)
                            playerViewModel.playSongs(
                                songsToPlay = load.value,
                                startSong = first,
                                queueName = resources.getString(R.string.youtube_station_name, start.name),
                                startUnshuffled = true,
                                mixWithLibrary = false
                            )
                        }
                    }
                    is YouTubeLoad.Failed -> tell(load.problem)
                    YouTubeLoad.Loading -> Unit
                }
            }
        }
    }
}
