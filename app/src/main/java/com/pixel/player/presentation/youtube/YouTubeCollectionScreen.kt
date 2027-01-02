package com.pixel.player.presentation.youtube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.DetailHeroArtistChip
import com.pixel.player.presentation.components.DetailHeroMenuAction
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.components.collectionDurationLabel
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.screens.search.components.GenreTypography
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.ui.theme.LocalVariedAlbumTitles
import com.pixel.player.ui.theme.withTitleFont
import com.pixel.player.utils.formatSongCount
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

/** An album or a playlist of YouTube Music. The user's own files play in place of their songs. */
@Composable
fun YouTubeCollectionScreen(
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    viewModel: YouTubeCollectionViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val goBack = rememberBackAction(navController)
    when (val load = state) {
        is YouTubeLoad.Ready -> YouTubeArtworkTheme(load.value.page.header.thumbnailUrl, playerViewModel) {
            CollectionPage(load.value, viewModel, navController, playerViewModel, goBack)
        }
        is YouTubeLoad.Failed -> YouTubeDetailStatus(load.problem, isArtist = false, viewModel::load, goBack)
        YouTubeLoad.Loading -> YouTubeDetailStatus(problem = null, isArtist = false, viewModel::load, goBack)
    }
}

@Composable
private fun CollectionPage(
    collection: YouTubeCollectionUi,
    viewModel: YouTubeCollectionViewModel,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    CloudDownloadToasts(cloudDownloadsViewModel)
    val header = collection.page.header
    val isAlbum = header is YouTubeAlbum
    val rows = collection.rows
    val isComplete = collection.isComplete
    val songs = remember(rows) { collection.songs() }
    val streamedSongs = remember(songs) { songs.streamed() }
    val source = remember(header) { PlaybackQueueSource.YouTubeCollection(header.id) }
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val playState by rememberHeroPlayState(songs, playbackHighlightState)
    val savedIds by viewModel.savedIds.collectAsStateWithLifecycle()
    val completion by viewModel.completion.collectAsStateWithLifecycle()
    val radio = rememberYouTubeRadioStarter(playerViewModel)
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var songsForPlaylist by remember { mutableStateOf<ImmutableList<Song>?>(null) }
    val actions = rememberYouTubeActions(navController, playerViewModel, onSongOptions = { songForOptions = it })

    // A single row plays with what is loaded. Everything done with all songs waits for the whole list.
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var waitingPlays by remember { mutableIntStateOf(0) }
    var waitingSaves by remember { mutableIntStateOf(0) }
    fun YouTubeLoad<ImmutableList<Song>>.use(action: (ImmutableList<Song>) -> Unit) = when (this) {
        is YouTubeLoad.Ready -> action(value)
        is YouTubeLoad.Failed -> playerViewModel.sendToast(resources.getString(problem.messageRes))
        YouTubeLoad.Loading -> Unit
    }
    suspend fun allSongsToPlay(): YouTubeLoad<ImmutableList<Song>> {
        waitingPlays++
        return try {
            viewModel.allSongs()
        } finally {
            waitingPlays--
        }
    }
    val playAll: ((ImmutableList<Song>) -> Unit) -> Unit = { play ->
        if (isComplete) play(songs) else playerViewModel.playWhenLoaded({ allSongsToPlay() }) { it.use(play) }
    }
    val withAll: ((ImmutableList<Song>) -> Unit) -> Unit = { action ->
        if (isComplete) action(songs) else scope.launch { allSongsToPlay().use(action) }
    }
    val saveAll: () -> Unit = {
        if (isComplete) {
            viewModel.save(songs)
        } else if (waitingSaves == 0) {
            waitingSaves++
            scope.launch {
                try {
                    viewModel.allSongs().use(viewModel::save)
                } finally {
                    waitingSaves--
                }
            }
        }
    }

    val downloadLabel = stringResource(R.string.cloud_download_action)
    val hasStreamedSongs = streamedSongs.isNotEmpty() || !isComplete
    // The files may not be played here, but the user has them all the same.
    val hasWholeAlbum = completion?.missing?.isEmpty() == true
    val canSave = hasStreamedSongs && !(hasWholeAlbum && streamedSongs.none { it.id in savedIds })
    val downloadAction = if (hasStreamedSongs) {
        listOf(
            DetailHeroMenuAction(downloadLabel, Icons.Rounded.CloudDownload) {
                withAll { cloudDownloadsViewModel.downloadSelected(it.streamed()) }
            }
        )
    } else {
        emptyList()
    }
    val menuActions = rememberCollectionPlayMenuActions(
        onPlayNext = { withAll { playerViewModel.addSelectedAsNext(it) } },
        onAddToQueue = { withAll { playerViewModel.addSelectedToQueue(it) } },
        onPlayLast = { withAll { playerViewModel.addSelectedLast(it) } },
        onStartRadio = { rows.randomOrNull()?.let { radio.start(it.track, header.title) } },
        onAddToPlaylist = { withAll { songsForPlaylist = it } },
        extra = downloadAction
    )

    // With songs still to come neither their number nor their length is known.
    val durationMs = remember(rows) { rows.sumOf { it.track.durationMs.takeIf { ms -> ms > 0L } ?: it.song.duration } }
    val kind = stringResource(header.kindRes)
    val songCount = if (isComplete) formatSongCount(rows.size) else null
    val duration = if (isComplete) collectionDurationLabel(durationMs) else null
    val metaLine = when {
        header is YouTubeAlbum -> listOfNotNull(header.typeLabel ?: kind, header.year?.toString(), songCount, duration)
        // Names the number of songs and the length of the whole playlist as well.
        header is YouTubePlaylist && header.subtitle != null -> listOf(kind, header.subtitle)
        else -> listOfNotNull(kind, songCount, duration)
    }.joinToString(SEPARATOR)
    val variedTitles = LocalVariedAlbumTitles.current
    val titleStyle = remember(header, variedTitles) {
        GenreTypography.getGenreStyle(header.id, header.title, isVaried = variedTitles)
    }.withTitleFont()

    YouTubeDetailPage(
        hero = YouTubeHero(
            title = header.title,
            metaLine = metaLine,
            barSubtitle = (header as? YouTubeAlbum)?.artistCredit()?.ifEmpty { null } ?: kind,
            titleStyle = titleStyle,
            playState = playState,
            menuActions = menuActions,
            isEnabled = songs.isNotEmpty(),
            isPreparing = waitingPlays > 0,
            onShuffle = {
                playAll { playerViewModel.playSongsShuffled(it, header.title, startAtZero = true, source = source) }
            },
            onPlay = {
                if (playState == HeroPlayState.Idle) {
                    playAll {
                        playerViewModel.playSongs(
                            it,
                            it.first(),
                            header.title,
                            source = source,
                            startUnshuffled = true,
                            mixWithLibrary = false,
                            startIndex = 0
                        )
                    }
                } else {
                    playerViewModel.playPause()
                }
            },
            chip = if (header is YouTubeAlbum && header.artists.isNotEmpty()) {
                { AlbumArtistChip(header, onOpenArtist = actions::open) }
            } else {
                null
            }
        ),
        artworkUrl = header.thumbnailUrl,
        artworkDescription = stringResource(R.string.album_cover_for, header.title),
        isArtist = false,
        onBack = onBack,
        topEndAction = if (canSave) {
            { modifier ->
                // Removing them takes their likes as well, so it is only offered for the whole list.
                val isSaved = isComplete && (hasWholeAlbum || streamedSongs.all { it.id in savedIds })
                SaveCollectionButton(
                    isSaved = isSaved,
                    isWaiting = waitingSaves > 0,
                    onClick = if (isSaved) ({ viewModel.remove(songs) }) else saveAll,
                    modifier = modifier
                )
            }
        } else {
            null
        }
    ) { groupPadding, _ ->
        val albumCompletion = completion
        if (albumCompletion != null) {
            item(key = "completion", contentType = "completion") {
                AlbumCompletionCard(
                    completion = albumCompletion,
                    onSaveMissing = { viewModel.save(albumCompletion.missing) },
                    onDownloadMissing = { cloudDownloadsViewModel.downloadSelected(albumCompletion.missing) },
                    modifier = Modifier.padding(groupPadding)
                )
            }
        } else if (!isAlbum && collection.ownFileCount > 0) {
            item(key = "own_files", contentType = "own_files") {
                OwnFilesLine(collection.ownFileCount, Modifier.padding(groupPadding))
            }
        }
        collectionTracks(
            rows = rows,
            isAlbum = isAlbum,
            actions = actions,
            playbackHighlightState = playbackHighlightState,
            groupPadding = groupPadding,
            onPlay = { index, row ->
                playerViewModel.onSongListTapPlaySongs(
                    songsToPlay = songs,
                    startSong = row.song,
                    queueName = header.title,
                    startIndex = index,
                    mixWithLibrary = false,
                    source = source
                )
            }
        )
        if (!isComplete) {
            item(key = "more_tracks", contentType = "more_tracks") {
                if (collection.moreProblem == null) {
                    ShimmerHost { YouTubeTracksPlaceholder(count = 2) }
                } else {
                    MoreTracksProblem(
                        problem = collection.moreProblem,
                        onRetry = viewModel::loadMore,
                        modifier = Modifier.padding(groupPadding)
                    )
                }
            }
        }
        youTubeShelves(collection.shelves, actions, playbackHighlightState)
        item(key = "end", contentType = "end") { Spacer(Modifier.height(16.dp)) }
    }

    songForOptions?.let { song ->
        YouTubeSongOptionsSheet(
            song = song,
            queue = songs,
            queueName = header.title,
            songPages = songPages,
            navController = navController,
            playerViewModel = playerViewModel,
            onDismiss = { songForOptions = null }
        )
    }
    songsForPlaylist?.takeIf { it.isNotEmpty() }?.let { allSongs ->
        val playlistViewModel: PlaylistViewModel = hiltViewModel()
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = allSongs,
            onDismiss = { songsForPlaylist = null },
            bottomBarHeight = 0.dp,
            playerViewModel = playerViewModel,
            playlistViewModel = playlistViewModel
        )
    }
}

private fun LazyListScope.collectionTracks(
    rows: List<YouTubeTrackRow>,
    isAlbum: Boolean,
    actions: YouTubeActions,
    playbackHighlightState: State<PlaybackHighlightState>,
    groupPadding: PaddingValues,
    onPlay: (index: Int, YouTubeTrackRow) -> Unit
) {
    itemsIndexed(
        items = rows,
        // By position: a playlist can have a track more than once, and rows only join at the end.
        key = { index, _ -> "collection_track_$index" },
        contentType = { _, _ -> "collection_track" }
    ) { index, row ->
        YouTubeTrackItem(
            row = row,
            playbackHighlightState = playbackHighlightState,
            shape = getSegmentedItemShape(index, rows.size),
            onClick = { onPlay(index, row) },
            onMoreClick = actions::options,
            modifier = Modifier
                .padding(groupPadding)
                .padding(bottom = 4.dp),
            trackNumber = row.track.trackNumber.takeIf { isAlbum && it > 0 },
            showArtwork = !isAlbum,
            onSwipeToQueue = actions.swipeToQueue
        )
    }
}

private fun YouTubeAlbum.artistCredit(): String = artists.joinToString { it.name }

/** The artists of an album. The first one with a page opens it. */
@Composable
private fun AlbumArtistChip(album: YouTubeAlbum, onOpenArtist: (YouTubeArtist) -> Unit) {
    val linked = album.artists.firstNotNullOfOrNull { artist ->
        artist.browseId?.let { YouTubeArtist(browseId = it, title = artist.name) }
    }
    DetailHeroArtistChip(
        name = album.artistCredit(),
        imageUrl = null,
        onClick = if (linked == null) null else ({ onOpenArtist(linked) })
    )
}

/** In place of the tracks that could not be loaded. */
@Composable
private fun MoreTracksProblem(problem: YouTubeProblem, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val action = rememberYouTubeProblemAction(problem, onRetry)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(problem.titleRes),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        FilledTonalButton(onClick = action.onClick) { Text(action.label) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SaveCollectionButton(
    isSaved: Boolean,
    isWaiting: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledIconButton(
        onClick = onClick,
        modifier = modifier,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        if (isWaiting) {
            LoadingIndicator(modifier = Modifier.size(28.dp).youTubeLoading())
            return@FilledIconButton
        }
        Icon(
            imageVector = if (isSaved) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
            contentDescription = stringResource(
                if (isSaved) R.string.youtube_remove_from_library else R.string.youtube_save_to_library
            )
        )
    }
}

@Composable
private fun OwnFilesLine(count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(start = 8.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.PhoneAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(end = 6.dp)
                .size(16.dp)
        )
        Text(
            text = pluralStringResource(R.plurals.youtube_own_files, count, count),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
