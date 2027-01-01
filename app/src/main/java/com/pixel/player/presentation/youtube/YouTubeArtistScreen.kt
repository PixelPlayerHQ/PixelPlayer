package com.pixel.player.presentation.youtube

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import kotlinx.collections.immutable.toImmutableList

private const val SHOWN_TOP_SONGS = 5
private const val COLLAPSED_ABOUT_LINES = 4

/** An artist of YouTube Music: top songs, albums and similar artists. */
@Composable
fun YouTubeArtistScreen(
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    viewModel: YouTubeArtistViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val goBack = rememberBackAction(navController)
    when (val load = state) {
        is YouTubeLoad.Ready -> YouTubeArtworkTheme(load.value.page.artist.thumbnailUrl, playerViewModel) {
            ArtistPage(load.value, navController, playerViewModel, goBack)
        }
        is YouTubeLoad.Failed -> YouTubeDetailStatus(load.problem, isArtist = true, viewModel::load, goBack)
        YouTubeLoad.Loading -> YouTubeDetailStatus(problem = null, isArtist = true, viewModel::load, goBack)
    }
}

@Composable
private fun ArtistPage(
    artistUi: YouTubeArtistUi,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    val artist = artistUi.page.artist
    val topTracks = artistUi.topTracks
    val songs = remember(topTracks) { topTracks.map { it.song }.distinctBy { it.id }.toImmutableList() }
    val source = remember(artist.browseId) { PlaybackQueueSource.YouTubeArtist(artist.browseId) }
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val playState by rememberHeroPlayState(songs, playbackHighlightState)
    val radio = rememberYouTubeRadioStarter(playerViewModel)
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    val actions = rememberYouTubeActions(navController, playerViewModel, onSongOptions = { songForOptions = it })
    val menuActions = rememberCollectionPlayMenuActions(
        onPlayNext = { playerViewModel.addSelectedAsNext(songs) },
        onAddToQueue = { playerViewModel.addSelectedToQueue(songs) },
        onPlayLast = { playerViewModel.addSelectedLast(songs) },
        onStartRadio = { topTracks.firstOrNull()?.let { radio.start(it.track, artist.title) } },
        onAddToPlaylist = { showPlaylistSheet = true }
    )
    val kind = stringResource(R.string.youtube_artist_kind)
    val allSongsTitle = stringResource(R.string.youtube_all_songs)
    val allTracks = artistUi.page.allTracks
    // Without a page of all songs, this is the only place to see the others.
    val shownTracks = if (allTracks == null) topTracks else topTracks.take(SHOWN_TOP_SONGS)

    YouTubeDetailPage(
        hero = YouTubeHero(
            title = artist.title,
            metaLine = listOfNotNull(kind, artist.subtitle?.takeIf { it.isNotBlank() }).joinToString(SEPARATOR),
            barSubtitle = artist.subtitle?.takeIf { it.isNotBlank() } ?: kind,
            titleStyle = null,
            playState = playState,
            menuActions = menuActions,
            isEnabled = songs.isNotEmpty(),
            onShuffle = {
                playerViewModel.playSongsShuffled(songs, artist.title, startAtZero = true, source = source)
            },
            onPlay = {
                if (playState == HeroPlayState.Idle) {
                    playerViewModel.showAndPlaySong(
                        songs.first(),
                        songs,
                        artist.title,
                        source = source,
                        startUnshuffled = true
                    )
                } else {
                    playerViewModel.playPause()
                }
            }
        ),
        artworkUrl = artist.thumbnailUrl,
        artworkDescription = artist.title,
        isArtist = true,
        onBack = onBack
    ) { _, scrollbarInset ->
        if (shownTracks.isNotEmpty()) {
            item(key = "top_songs_title", contentType = "youtube_section_title") {
                YouTubeSectionHeader(
                    title = stringResource(R.string.youtube_top_songs),
                    onShowAll = allTracks?.let { target -> { actions.openTarget(target, allSongsTitle) } }
                )
            }
            items(
                items = shownTracks,
                key = { "top_song_${it.track.videoId}" },
                contentType = { "youtube_track" }
            ) { row ->
                YouTubeTrackItem(
                    row = row,
                    playbackHighlightState = playbackHighlightState,
                    shape = null,
                    onClick = {
                        playerViewModel.onSongListTapPlaySongs(
                            songsToPlay = songs,
                            startSong = row.song,
                            queueName = artist.title,
                            mixWithLibrary = false,
                            source = source
                        )
                    },
                    onMoreClick = actions::options,
                    modifier = Modifier.padding(end = scrollbarInset),
                    onSwipeToQueue = actions.swipeToQueue
                )
            }
        }
        youTubeShelves(artistUi.shelves, actions, playbackHighlightState)
        artistUi.page.description?.takeIf { it.isNotBlank() }?.let { description ->
            item(key = "about", contentType = "about") { AboutArtist(description) }
        }
        item(key = "end", contentType = "end") { Spacer(Modifier.height(16.dp)) }
    }

    songForOptions?.let { song ->
        YouTubeSongOptionsSheet(
            song = song,
            queue = songs,
            queueName = artist.title,
            songPages = songPages,
            navController = navController,
            playerViewModel = playerViewModel,
            onDismiss = { songForOptions = null }
        )
    }
    if (showPlaylistSheet && songs.isNotEmpty()) {
        val playlistViewModel: PlaylistViewModel = hiltViewModel()
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = songs,
            onDismiss = { showPlaylistSheet = false },
            bottomBarHeight = 0.dp,
            playerViewModel = playerViewModel,
            playlistViewModel = playlistViewModel
        )
    }
}

/** The first lines of [text]; a tap shows all of it. */
@Composable
private fun AboutArtist(text: String) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        YouTubeSectionHeader(
            title = stringResource(R.string.youtube_about_artist),
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (isExpanded) Int.MAX_VALUE else COLLAPSED_ABOUT_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    onClickLabel = stringResource(
                        if (isExpanded) R.string.radio_show_less else R.string.radio_show_more
                    ),
                    role = Role.Button
                ) { isExpanded = !isExpanded }
                .padding(8.dp)
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        )
    }
}
