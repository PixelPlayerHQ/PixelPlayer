package com.pixel.player.presentation.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Radio
import com.pixel.player.presentation.components.subcomps.ExplicitBadge
import com.pixel.player.presentation.share.SongShareCardButton
import com.pixel.player.presentation.viewmodel.KeepPlayingViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.presentation.youtube.YouTubeSongOptionsViewModel
import com.pixel.player.presentation.youtube.rememberYouTubeRadioStarter
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongAction
import com.pixel.player.data.model.SongMenuBlockStyle
import com.pixel.player.data.model.SongMenuItem
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.model.isOfferedFor
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.actionsIn
import com.pixel.player.data.model.songMenuBlocks
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.utils.formatDuration
import com.pixel.player.presentation.utils.openLink
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.data.media.MetadataCleanupSuggestion
import com.pixel.player.data.media.ShareableSong
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.pixel.player.presentation.viewmodel.SongInfoBottomSheetViewModel.ToneTarget
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch

import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.AudioMetaUtils
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.genreLabel
import com.pixel.player.utils.titleLabel
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun SongInfoBottomSheet(
    song: Song,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onPlaySong: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit,
    onAddToPlayList: () -> Unit,
    onDeleteFromDevice: (activity: Activity, song: Song, onResult: (Boolean) -> Unit) -> Unit,
    onNavigateToAlbum: () -> Unit,
    onNavigateToArtist: () -> Unit,
    onNavigateToArtistById: (Long) -> Unit,
    onNavigateToGenre: () -> Unit,
    onEditSong: (SongTagChanges) -> Unit,
    removeFromListTrigger: () -> Unit,
    /** Set by the queue: takes the place of Delete for songs without a file to delete. */
    onRemoveFromQueue: (() -> Unit)? = null,
    songInfoViewModel: SongInfoBottomSheetViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    keepPlayingViewModel: KeepPlayingViewModel = hiltViewModel(),
    youTubeOptions: YouTubeSongOptionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    // Null for songs from anywhere else, and until it is known.
    val youTubeState by remember(youTubeOptions, song.id, song.contentUriString) { youTubeOptions.stateOf(song) }
        .collectAsStateWithLifecycle(initialValue = null)
    val isSaved = youTubeState?.isSaved ?: song.isInLibrary
    val actions = remember(song.id, song.contentUriString, song.path, isSaved) {
        song.actionsIn(context.dataDir, isSaved)
    }
    val isFromYouTube = SongSource.of(song) == SongSource.YOUTUBE
    val youTubeRadio = rememberYouTubeRadioStarter(playerViewModel, youTubeOptions, keepPlayingViewModel)
    val isStation = SongSource.of(song) == SongSource.RADIO
    var showEditSheet by remember { mutableStateOf(false) }
    // Set when the editor opens from the cleanup suggestion; the plain edit button clears it.
    var editSuggestion by remember(song.id) { mutableStateOf<MetadataCleanupSuggestion?>(null) }
    var pendingCleanup by remember(song.id) { mutableStateOf<MetadataCleanupSuggestion?>(null) }
    var asksToHide by remember(song.id) { mutableStateOf(false) }
    // Resolving editability can touch the file system, so it stays off the main thread.
    val isEditable by androidx.compose.runtime.produceState(initialValue = false, key1 = song) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            songInfoViewModel.isSongEditable(song)
        }
    }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTonePickerDialog by remember { mutableStateOf(false) }
    var toneConfirmationTarget by remember { mutableStateOf<ToneTarget?>(null) }
    var pendingTonePermissionSong by remember { mutableStateOf<Song?>(null) }
    var pendingTonePermissionTarget by remember { mutableStateOf<ToneTarget?>(null) }
    val audioMeta by songInfoViewModel.audioMeta.collectAsStateWithLifecycle()
    val libraryArtists by songInfoViewModel.resolvedArtists.collectAsStateWithLifecycle()
    val resolvedArtists = if (isFromYouTube) youTubeState?.artists ?: persistentListOf() else libraryArtists
    val offlineDownload by songInfoViewModel.offlineDownload.collectAsStateWithLifecycle()
    val musicBrainzState by songInfoViewModel.musicBrainzState.collectAsStateWithLifecycle()
    val excludedSongIds by songInfoViewModel.excludedSongIds.collectAsStateWithLifecycle()
    val isExcludedFromMix = song.id in excludedSongIds
    val isFavoriteStation by songInfoViewModel.isFavoriteStation.collectAsStateWithLifecycle()
    val offlineFilePath = offlineDownload?.takeIf {
        it.sourceUri == song.contentUriString && it.status == OfflineDownloadStatus.COMPLETE
    }?.localPath
    var sourceUrl by remember(song.id, song.path, song.contentUriString, offlineFilePath) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(song.id, song.path, song.contentUriString, offlineFilePath) {
        sourceUrl = songInfoViewModel.readSourceUrl(song, offlineFilePath)
    }
    val songMenu by playerViewModel.songMenu.collectAsStateWithLifecycle()
    val hasSource = sourceUrl != null
    val canStream = youTubeState?.canStream != false
    val hasDownload = offlineDownload != null
    val menuBlocks = remember(songMenu, actions, isEditable, hasSource, canStream, hasDownload) {
        songMenuBlocks(
            songMenu.visible.filter { item ->
                when (item) {
                    SongMenuItem.OPEN_SOURCE -> hasSource
                    SongMenuItem.CLEAN_UP_TAGS -> isEditable
                    SongMenuItem.START_RADIO -> canStream && item.isOfferedFor(actions)
                    SongMenuItem.DOWNLOAD -> (canStream || hasDownload) && item.isOfferedFor(actions)
                    else -> item.isOfferedFor(actions)
                }
            }
        )
    }
    val ringtonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingSong = pendingTonePermissionSong
        val pendingTarget = pendingTonePermissionTarget
        pendingTonePermissionSong = null
        pendingTonePermissionTarget = null
        if (pendingSong == null || pendingTarget == null) {
            return@rememberLauncherForActivityResult
        }
        if (songInfoViewModel.hasSystemWritePermission()) {
            songInfoViewModel.setSongAsTone(pendingSong, pendingTarget) { result ->
                val message = when (result) {
                    is SongInfoBottomSheetViewModel.ToneActionResult.Success -> result.message
                    is SongInfoBottomSheetViewModel.ToneActionResult.Error -> result.message
                    is SongInfoBottomSheetViewModel.ToneActionResult.NeedsSystemWritePermission -> result.message
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.song_info_ringtone_permission_missing),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun requestToneSystemWritePermission(songToSet: Song, target: ToneTarget, message: String) {
        pendingTonePermissionSong = songToSet
        pendingTonePermissionTarget = target
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        try {
            ringtonePermissionLauncher.launch(songInfoViewModel.createSystemWriteSettingsIntent())
        } catch (_: ActivityNotFoundException) {
            try {
                ringtonePermissionLauncher.launch(Intent(Settings.ACTION_SETTINGS))
            } catch (e: Exception) {
                pendingTonePermissionSong = null
                pendingTonePermissionTarget = null
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.song_info_ringtone_failed,
                        e.localizedMessage ?: ""
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun handleToneResult(
        songToSet: Song,
        target: ToneTarget,
        result: SongInfoBottomSheetViewModel.ToneActionResult
    ) {
        when (result) {
            is SongInfoBottomSheetViewModel.ToneActionResult.Success -> {
                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            }
            is SongInfoBottomSheetViewModel.ToneActionResult.Error -> {
                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            }
            is SongInfoBottomSheetViewModel.ToneActionResult.NeedsSystemWritePermission -> {
                requestToneSystemWritePermission(songToSet, target, result.message)
            }
        }
    }

    fun setCurrentSongAsTone(target: ToneTarget) {
        songInfoViewModel.setSongAsTone(song, target) { result ->
            handleToneResult(song, target, result)
        }
    }

    val albumArtShape = appCornerShape(26.dp)

    val sheetState = rememberModalSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { true }
    )
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    val audioMetaLabel = remember(audioMeta, song.isCueTrack) {
        val meta = audioMeta ?: return@remember null
        val formatLabel = AudioMetaUtils.mimeTypeToFormat(meta.mimeType)
            .takeIf { it != "-" }
            ?.uppercase(java.util.Locale.getDefault())
            ?.let { if (song.isCueTrack) "$it CUE" else it }
        val parts = buildList {
            meta.sampleRate?.takeIf { it > 0 }
                ?.let { add(String.format(java.util.Locale.US, "%.1f kHz", it / 1000.0)) }
            meta.bitrate?.takeIf { it > 0 }
                ?.let { add("${it / 1000} kbps") }
            formatLabel?.let { add(it) }
        }
        parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
    val songLocationInfo = remember(song.path, song.contentUriString) {
        songInfoViewModel.getSongLocationInfo(song)
    }

    LaunchedEffect(song.id) {
        songInfoViewModel.bindSong(song)
    }
    LaunchedEffect(song.id, song.path, offlineFilePath) {
        songInfoViewModel.loadAudioMeta(song, offlineFilePath)
    }
    LaunchedEffect(song.id, song.artists) {
        songInfoViewModel.loadArtistsForSong(song)
    }

    LaunchedEffect(musicBrainzState) {
        if (musicBrainzState is SongInfoBottomSheetViewModel.MusicBrainzUiState.Applied) {
            Toast.makeText(
                context,
                context.getString(R.string.musicbrainz_applied),
                Toast.LENGTH_LONG
            ).show()
            songInfoViewModel.dismissMusicBrainz()
        }
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 2 })

    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    // Keep the sheet from covering the whole screen: the grab handle, the header and the page
    // switch take ~220dp, and a strip of the screen behind stays visible above the sheet.
    val maxPagerHeight = (
        LocalWindowInfo.current.containerDpSize.height -
            safeInsets.calculateTopPadding() -
            safeInsets.calculateBottomPadding() -
            252.dp
        ).coerceAtLeast(280.dp)

    // Defer the height animation past the first two frames so the sheet doesn't visibly
    // animate its content height while it is still opening.
    var heightAnimationEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        heightAnimationEnabled = true
    }

    AppModalBottomSheet(
        onDismissRequest = {
            if (!showEditSheet) {
                onDismiss()
            }
        },
        sheetState = sheetState,
    ) {
        CompositionLocalProvider(
            LocalOverscrollFactory provides null
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .heightIn(min = 80.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmartImage(
                        model = song.albumArtUriString,
                        contentDescription = stringResource(R.string.widget_album_art),
                        shape = albumArtShape,
                        modifier = Modifier.size(80.dp),
                        contentScale = ContentScale.Crop,
                        targetSize = coil.size.Size(200, 200)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = titleLabel(song.title),
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        val artistColor = MaterialTheme.colorScheme.onSurfaceVariant
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (song.isExplicit) {
                                ExplicitBadge(tint = { artistColor })
                            }
                            Text(
                                text = artistLabel(song.displayArtist),
                                style = MaterialTheme.typography.bodyMedium,
                                color = artistColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isEditable) {
                        FilledTonalIconButton(
                            onClick = {
                                editSuggestion = null
                                showEditSheet = true
                            },
                            shapes = IconButtonDefaults.shapes()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.cd_edit_song_metadata)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val sizeAnimationSpec = if (heightAnimationEnabled) {
                    MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
                } else {
                    androidx.compose.animation.core.snap<androidx.compose.ui.unit.IntSize>()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        // The header and the page switch are measured first, so both stay visible.
                        .weight(1f, fill = false)
                        .heightIn(max = maxPagerHeight)
                        .animateContentSize(
                            animationSpec = sizeAnimationSpec,
                            alignment = Alignment.TopCenter
                        )
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .wrapContentHeight()
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) { page ->
                        when (page) {
                            0 -> {
                                val isLiked = if (isStation) isFavoriteStation else isFavorite
                                val favoriteIcon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
                                val favoriteDescription = stringResource(
                                    when {
                                        isStation && isLiked -> R.string.radio_action_unfavorite
                                        isStation -> R.string.radio_action_favorite
                                        isLiked -> R.string.cd_remove_from_favorites
                                        else -> R.string.cd_add_to_favorites
                                    }
                                )
                                val toggleFavorite: () -> Unit = {
                                    if (isStation) songInfoViewModel.toggleFavoriteStation(song) else onToggleFavorite()
                                }
                                val shareDescription = stringResource(
                                    when {
                                        isStation -> R.string.song_share_station
                                        SongAction.SHARE_LINK in actions -> R.string.youtube_share_link
                                        else -> R.string.cd_share_song_file
                                    }
                                )
                                val share: () -> Unit = {
                                    songInfoViewModel.prepareShare(song) { shareSong(context, it, isStation) }
                                }

                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(
                                        menuBlocks,
                                        key = { block ->
                                            if (block.style == SongMenuBlockStyle.HEADER) {
                                                "header"
                                            } else {
                                                "menu_${block.items.first().storageKey}"
                                            }
                                        },
                                        contentType = { it.style }
                                    ) { block ->
                                        when (block.style) {
                                            SongMenuBlockStyle.HEADER -> SongSheetHeroRow(
                                                onPlay = { sheetCloser.close(onPlaySong) },
                                                playDescription = stringResource(R.string.cd_play_song_action)
                                            ) {
                                                block.items.forEach { item ->
                                                    if (item == SongMenuItem.LIKE) {
                                                        SheetFavoriteButton(
                                                            isFavorite = isLiked,
                                                            icon = favoriteIcon,
                                                            contentDescription = favoriteDescription,
                                                            onToggle = toggleFavorite
                                                        )
                                                    } else {
                                                        SheetShareButton(onClick = share, contentDescription = shareDescription)
                                                    }
                                                }
                                            }

                                            SongMenuBlockStyle.QUEUE -> QueueActionRow(
                                                block.items.map { item ->
                                                    when (item) {
                                                        SongMenuItem.PLAY_NEXT -> playNextAction(
                                                            stringResource(R.string.cd_play_next_in_queue)
                                                        ) { sheetCloser.close(onAddNextToQueue) }
                                                        SongMenuItem.ADD_TO_QUEUE -> addToQueueAction(
                                                            stringResource(R.string.cd_add_to_queue)
                                                        ) { sheetCloser.close(onAddToQueue) }
                                                        else -> playLastAction {
                                                            sheetCloser.close { playerViewModel.playSongLast(song) }
                                                        }
                                                    }
                                                }
                                            )

                                            SongMenuBlockStyle.ROWS -> SegmentedActionGroup {
                                                block.items.forEach { item ->
                                                    key(item) {
                                                        when (item) {
                                                            SongMenuItem.LIKE -> SegmentedActionItem(
                                                                label = favoriteDescription,
                                                                icon = rememberVectorPainter(favoriteIcon),
                                                                onClick = toggleFavorite
                                                            )

                                                            SongMenuItem.SHARE -> SegmentedActionItem(
                                                                label = shareDescription,
                                                                icon = rememberVectorPainter(Icons.Rounded.Share),
                                                                onClick = share
                                                            )

                                                            // Always in a block of their own.
                                                            SongMenuItem.PLAY_NEXT,
                                                            SongMenuItem.ADD_TO_QUEUE,
                                                            SongMenuItem.PLAY_LAST -> Unit

                                                            SongMenuItem.SAVE_TO_LIBRARY -> SegmentedActionItem(
                                                                label = stringResource(
                                                                    if (isSaved) {
                                                                        R.string.youtube_remove_from_library
                                                                    } else {
                                                                        R.string.youtube_save_to_library
                                                                    }
                                                                ),
                                                                icon = rememberVectorPainter(
                                                                    if (isSaved) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd
                                                                ),
                                                                onClick = {
                                                                    if (isSaved) {
                                                                        youTubeOptions.remove(listOf(song))
                                                                    } else {
                                                                        youTubeOptions.save(listOf(song))
                                                                    }
                                                                }
                                                            )

                                                            SongMenuItem.ADD_TO_PLAYLIST -> SegmentedActionItem(
                                                                label = stringResource(R.string.cd_add_to_playlist),
                                                                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd),
                                                                onClick = onAddToPlayList
                                                            )

                                                            SongMenuItem.PIN_TO_HOME -> HomePinActionItem(
                                                                pin = remember(song.id) { HomePin.Song(song.id) }
                                                            )

                                                            SongMenuItem.START_RADIO -> {
                                                                val radioQueueName =
                                                                    stringResource(R.string.keep_playing_radio_queue_name, song.title)
                                                                SegmentedActionItem(
                                                                    label = stringResource(R.string.keep_playing_start_radio),
                                                                    icon = rememberVectorPainter(Icons.Rounded.Radio),
                                                                    onClick = {
                                                                        sheetCloser.close {
                                                                            if (SongAction.START_RADIO in actions) {
                                                                                youTubeRadio.start(song)
                                                                            } else {
                                                                                keepPlayingViewModel.beginRadio(song)
                                                                                playerViewModel.playSongs(
                                                                                    listOf(song),
                                                                                    song,
                                                                                    queueName = radioQueueName,
                                                                                    mixWithLibrary = false
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                )
                                                            }

                                                            SongMenuItem.EXCLUDE_FROM_MIX -> SegmentedActionItem(
                                                                label = stringResource(
                                                                    if (isExcludedFromMix) R.string.mix_include_song else R.string.mix_exclude_song
                                                                ),
                                                                icon = rememberVectorPainter(Icons.Rounded.Block),
                                                                onClick = { songInfoViewModel.toggleSongMixExclusion(song) },
                                                                containerColor = if (isExcludedFromMix) {
                                                                    MaterialTheme.colorScheme.secondaryContainer
                                                                } else {
                                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                                },
                                                                contentColor = if (isExcludedFromMix) {
                                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurface
                                                                },
                                                                iconTint = if (isExcludedFromMix) {
                                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                                }
                                                            )

                                                            SongMenuItem.DOWNLOAD -> CloudDownloadActionItem(
                                                                status = offlineDownload?.status,
                                                                progress = offlineDownload?.progress,
                                                                isPaused = offlineDownload?.isPaused == true,
                                                                isAvailable = offlineDownload?.isAvailable != false,
                                                                onClick = {
                                                                    when (offlineDownload?.status) {
                                                                        OfflineDownloadStatus.FAILED ->
                                                                            songInfoViewModel.retryOfflineDownload(song)
                                                                        else -> songInfoViewModel.toggleOfflineDownload(song)
                                                                    }
                                                                }
                                                            )

                                                            SongMenuItem.SHARE_CARD -> SongShareCardButton(
                                                                song = song,
                                                                isCurrentSong = {
                                                                    playerViewModel.stablePlayerState.value.currentSong?.id == song.id
                                                                }
                                                            )

                                                            SongMenuItem.OPEN_SOURCE -> SegmentedActionItem(
                                                                label = stringResource(R.string.song_info_open_source),
                                                                icon = rememberVectorPainter(Icons.Rounded.Link),
                                                                onClick = { sourceUrl?.let { context.openLink(it) } }
                                                            )

                                                            SongMenuItem.SET_AS_TONE -> {
                                                                val toneDescription = stringResource(R.string.cd_choose_song_tone)
                                                                SegmentedActionItem(
                                                                    label = stringResource(R.string.song_info_choose_tone),
                                                                    icon = painterResource(R.drawable.rounded_notifications_active_24),
                                                                    onClick = { showTonePickerDialog = true },
                                                                    modifier = Modifier.semantics { contentDescription = toneDescription }
                                                                )
                                                            }

                                                            SongMenuItem.FIND_ON_MUSICBRAINZ -> SegmentedActionItem(
                                                                label = stringResource(R.string.musicbrainz_lookup),
                                                                icon = rememberVectorPainter(Icons.Rounded.TravelExplore),
                                                                onClick = { songInfoViewModel.searchMusicBrainz(song) }
                                                            )

                                                            SongMenuItem.CLEAN_UP_TAGS -> SegmentedActionItem(
                                                                label = stringResource(R.string.metadata_cleanup_action),
                                                                icon = rememberVectorPainter(Icons.Rounded.AutoFixHigh),
                                                                onClick = {
                                                                    val suggestion = MetadataCleanupSuggestion.of(
                                                                        title = song.title,
                                                                        artist = song.displayArtist,
                                                                        album = song.album,
                                                                    )
                                                                    if (suggestion == null) {
                                                                        Toast.makeText(
                                                                            context,
                                                                            R.string.metadata_cleanup_nothing,
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                    } else {
                                                                        pendingCleanup = suggestion
                                                                    }
                                                                }
                                                            )

                                                            SongMenuItem.HIDE_FROM_LIBRARY -> SegmentedActionItem(
                                                                label = stringResource(R.string.song_hide_from_library),
                                                                icon = rememberVectorPainter(Icons.Rounded.VisibilityOff),
                                                                onClick = { asksToHide = true }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (SongAction.DELETE_FILE in actions) {
                                        item(key = "delete", contentType = "actions") {
                                            SegmentedActionGroup {
                                                SegmentedActionItem(
                                                    label = stringResource(R.string.delete_action),
                                                    icon = rememberVectorPainter(Icons.Rounded.DeleteForever),
                                                    onClick = {
                                                        (context as? Activity)?.let { activity ->
                                                            onDeleteFromDevice(activity, song) { result ->
                                                                if (result) sheetCloser.close(removeFromListTrigger)
                                                            }
                                                        }
                                                    },
                                                    contentColor = MaterialTheme.colorScheme.error,
                                                    iconTint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    } else if (onRemoveFromQueue != null) {
                                        item(key = "remove_from_queue", contentType = "actions") {
                                            SegmentedActionGroup {
                                                SegmentedActionItem(
                                                    label = stringResource(R.string.song_remove_from_queue),
                                                    icon = rememberVectorPainter(Icons.Rounded.Close),
                                                    onClick = { sheetCloser.close(onRemoveFromQueue) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            1 -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp)
                                ) {
                                    item(key = "details", contentType = "details") {
                                        val opensLibraryPages = SongAction.OPEN_LIBRARY_PAGES in actions
                                        val opensAlbum =
                                            if (isFromYouTube) youTubeState?.hasAlbumPage == true else opensLibraryPages
                                        val opensArtist =
                                            if (isFromYouTube) resolvedArtists.isNotEmpty() else opensLibraryPages
                                        SegmentedActionGroup {
                                            if (!isStation) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_info_label_duration),
                                                    supporting = formatDuration(song.duration),
                                                    icon = Icons.Rounded.Schedule,
                                                    iconDescription = stringResource(R.string.cd_duration_icon),
                                                )
                                            }

                                            if (!song.genre.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_field_genre),
                                                    supporting = genreLabel(song.genre),
                                                    icon = Icons.Rounded.MusicNote,
                                                    iconDescription = stringResource(R.string.cd_genre_icon),
                                                    onClick = { sheetCloser.close(onNavigateToGenre) }.takeIf { opensLibraryPages },
                                                )
                                            }

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_field_album),
                                                supporting = albumLabel(song.album),
                                                icon = Icons.Rounded.Album,
                                                iconDescription = stringResource(R.string.cd_album_icon),
                                                onClick = { sheetCloser.close(onNavigateToAlbum) }.takeIf { opensAlbum },
                                            )

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_field_artist),
                                                supporting = artistLabel(song.displayArtist),
                                                icon = Icons.Rounded.Person,
                                                iconDescription = stringResource(R.string.cd_artist_icon),
                                                onClick = if (opensArtist) {
                                                    {
                                                        val artistCount =
                                                            if (isFromYouTube) resolvedArtists.size else song.artists.size
                                                        when {
                                                            artistCount > 1 -> showArtistPicker = true
                                                            // Not always the first one of the song: others may have no page.
                                                            isFromYouTube -> {
                                                                val artistId = resolvedArtists.first().id
                                                                sheetCloser.close { onNavigateToArtistById(artistId) }
                                                            }
                                                            else -> sheetCloser.close(onNavigateToArtist)
                                                        }
                                                    }
                                                } else {
                                                    null
                                                },
                                            )

                                            if (!audioMetaLabel.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_info_label_song_metadata),
                                                    supporting = audioMetaLabel,
                                                    icon = Icons.Rounded.Info,
                                                    iconDescription = stringResource(R.string.cd_audio_format_icon),
                                                )
                                            }

                                            if (songLocationInfo.value.isNotBlank()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(songLocationInfo.labelRes),
                                                    supporting = songLocationInfo.value,
                                                    icon = if (songLocationInfo.isCloud) Icons.Rounded.Cloud else Icons.Rounded.AudioFile,
                                                    iconDescription = stringResource(
                                                        if (songLocationInfo.isCloud) {
                                                            R.string.cd_provider_icon
                                                        } else {
                                                            R.string.cd_file_icon
                                                        }
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SongInfoPageSwitch(
                    pagerState = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }

    EditSongSheet(
        visible = showEditSheet,
        song = song,
        // Keeps the suggestion: without it the closing editor would show the old tags again.
        onDismiss = { showEditSheet = false },
        onSave = { changes ->
            onEditSong(changes)
            showEditSheet = false
        },
        suggestion = editSuggestion,
    )

    if (asksToHide) {
        HideSongsDialog(
            songCount = 1,
            onConfirm = {
                asksToHide = false
                // The song stays selected or not as it was; only this one is hidden.
                sheetCloser.close { playerViewModel.hideSongs(listOf(song), onSelectionFinished = {}) }
            },
            onDismiss = { asksToHide = false }
        )
    }

    pendingCleanup?.let { cleanup ->
        AppAlertDialog(
            onDismissRequest = { pendingCleanup = null },
            icon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
            title = { Text(stringResource(R.string.metadata_cleanup_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.metadata_cleanup_body))
                    cleanup.title?.let {
                        MetadataCleanupChangeRow(stringResource(R.string.song_field_title), song.title, it)
                    }
                    cleanup.artist?.let {
                        MetadataCleanupChangeRow(stringResource(R.string.song_field_artist), song.displayArtist, it)
                    }
                    cleanup.album?.let {
                        MetadataCleanupChangeRow(stringResource(R.string.song_field_album), song.album, it)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editSuggestion = cleanup
                    pendingCleanup = null
                    showEditSheet = true
                }) {
                    Text(stringResource(R.string.metadata_cleanup_review))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCleanup = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    when (val state = musicBrainzState) {
        SongInfoBottomSheetViewModel.MusicBrainzUiState.Idle,
        SongInfoBottomSheetViewModel.MusicBrainzUiState.Applied -> Unit

        SongInfoBottomSheetViewModel.MusicBrainzUiState.Loading -> {
            AppAlertDialog(
                onDismissRequest = songInfoViewModel::dismissMusicBrainz,
                confirmButton = {
                    TextButton(onClick = songInfoViewModel::dismissMusicBrainz) {
                        Text(stringResource(R.string.cancel))
                    }
                },
                title = { Text(stringResource(R.string.musicbrainz_lookup)) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LoadingIndicator(modifier = Modifier.size(28.dp))
                        Text(stringResource(R.string.musicbrainz_searching))
                    }
                }
            )
        }

        is SongInfoBottomSheetViewModel.MusicBrainzUiState.Error -> {
            AppAlertDialog(
                onDismissRequest = songInfoViewModel::dismissMusicBrainz,
                confirmButton = {
                    TextButton(onClick = { songInfoViewModel.searchMusicBrainz(song) }) {
                        Text(stringResource(R.string.cloud_download_retry))
                    }
                },
                dismissButton = {
                    TextButton(onClick = songInfoViewModel::dismissMusicBrainz) {
                        Text(stringResource(R.string.cancel))
                    }
                },
                title = { Text(stringResource(R.string.musicbrainz_lookup_failed)) },
                text = { Text(state.message) }
            )
        }

        is SongInfoBottomSheetViewModel.MusicBrainzUiState.Results -> {
            AppAlertDialog(
                onDismissRequest = songInfoViewModel::dismissMusicBrainz,
                confirmButton = {
                    TextButton(onClick = songInfoViewModel::dismissMusicBrainz) {
                        Text(stringResource(R.string.cancel))
                    }
                },
                title = { Text(stringResource(R.string.musicbrainz_choose_match)) },
                text = {
                    if (state.matches.isEmpty()) {
                        Text(stringResource(R.string.musicbrainz_no_results))
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.matches, key = { it.recordingId + (it.releaseId ?: "") }, contentType = { "mb_match" }) { match ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            songInfoViewModel.applyMusicBrainzMatch(song, match)
                                        },
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text(match.title, fontWeight = FontWeight.Bold)
                                        Text(
                                            listOfNotNull(
                                                match.artist.takeIf { it.isNotBlank() },
                                                match.album.takeIf { it.isNotBlank() },
                                                match.year.takeIf { it > 0 }?.toString(),
                                                match.durationMs?.takeIf { it > 0 }?.let(::formatDuration)
                                            ).joinToString(" · "),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            stringResource(R.string.musicbrainz_match_score, match.score),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            )
        }
    }

    if (showArtistPicker && resolvedArtists.isNotEmpty()) {
        com.pixel.player.presentation.components.player.PlayerArtistPickerBottomSheet(
            song = song,
            artists = resolvedArtists,
            onDismiss = { showArtistPicker = false },
            onArtistClick = { artist -> sheetCloser.close { onNavigateToArtistById(artist.id) } }
        )
    }

    if (showTonePickerDialog) {
        ToneTargetPickerDialog(
            onDismiss = { showTonePickerDialog = false },
            onTargetSelected = { target ->
                showTonePickerDialog = false
                toneConfirmationTarget = target
            }
        )
    }

    toneConfirmationTarget?.let { target ->
        ToneConfirmationDialog(
            song = song,
            target = target,
            onDismiss = { toneConfirmationTarget = null },
            onConfirm = {
                toneConfirmationTarget = null
                setCurrentSongAsTone(target)
            }
        )
    }
}

/** Switches between the Options and Details pages, following the pager when it is swiped. */
@Composable
private fun SongInfoPageSwitch(pagerState: PagerState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val optionsLabel = stringResource(R.string.song_info_tab_options)
    val detailsLabel = stringResource(R.string.song_info_tab_details)
    ConnectedToggleButtonRow(
        labels = remember(optionsLabel, detailsLabel) { persistentListOf(optionsLabel, detailsLabel) },
        selectedIndex = pagerState.targetPage,
        onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
        modifier = modifier
    )
}

@Composable
private fun CloudDownloadActionItem(
    status: OfflineDownloadStatus?,
    progress: Float?,
    isPaused: Boolean,
    isAvailable: Boolean,
    onClick: () -> Unit,
) {
    val (label, icon) = when (status) {
        OfflineDownloadStatus.COMPLETE -> R.string.cloud_remove_download to Icons.Rounded.CloudDone
        OfflineDownloadStatus.QUEUED,
        OfflineDownloadStatus.DOWNLOADING -> R.string.song_cancel_download to Icons.Rounded.Close
        OfflineDownloadStatus.FAILED, null -> R.string.cloud_download_action to Icons.Rounded.CloudDownload
    }
    SegmentedActionItem(
        label = stringResource(label),
        icon = rememberVectorPainter(icon),
        onClick = onClick,
        supportingText = when (status) {
            OfflineDownloadStatus.QUEUED ->
                stringResource(if (isPaused) R.string.download_paused else R.string.cloud_download_queued)
            OfflineDownloadStatus.DOWNLOADING -> progress
                ?.let { stringResource(R.string.cloud_download_progress, (it * 100).toInt()) }
                ?: stringResource(R.string.cloud_downloading)
            OfflineDownloadStatus.FAILED -> stringResource(R.string.cloud_download_retry)
            OfflineDownloadStatus.COMPLETE ->
                if (isAvailable) null else stringResource(R.string.download_volume_not_connected)
            null -> null
        }
    )
}

private val SongSheetHeroHeight = 64.dp
private val SongSheetPressedShape = RoundedCornerShape(12.dp)
private val SongSheetPlayShapes = ButtonShapes(shape = CircleShape, pressedShape = SongSheetPressedShape)
private val SongSheetShareShapes = IconButtonShapes(shape = CircleShape, pressedShape = SongSheetPressedShape)
private val SongSheetFavoriteShapes = IconToggleButtonShapes(
    shape = CircleShape,
    pressedShape = SongSheetPressedShape,
    checkedShape = RoundedCornerShape(20.dp)
)
private val QueueSingleShapes = ButtonShapes(shape = CircleShape, pressedShape = SongSheetPressedShape)
private val QueueMiddleShapes = ButtonShapes(shape = RoundedCornerShape(8.dp), pressedShape = SongSheetPressedShape)
private val QueueLeadingShapes = ButtonShapes(
    shape = RoundedCornerShape(
        topStart = CornerSize(50),
        topEnd = CornerSize(8.dp),
        bottomEnd = CornerSize(8.dp),
        bottomStart = CornerSize(50)
    ),
    pressedShape = SongSheetPressedShape
)
private val QueueTrailingShapes = ButtonShapes(
    shape = RoundedCornerShape(
        topStart = CornerSize(8.dp),
        topEnd = CornerSize(50),
        bottomEnd = CornerSize(50),
        bottomStart = CornerSize(8.dp)
    ),
    pressedShape = SongSheetPressedShape
)

/** The filled primary action of a song, album or genre sheet. Without a [label] it shows only the icon. */
@Composable
internal fun SheetPlayButton(
    onClick: () -> Unit,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    Button(
        onClick = onClick,
        shapes = SongSheetPlayShapes,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = SongSheetHeroHeight)
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = contentDescription,
            modifier = Modifier.size(32.dp)
        )
        if (label != null) {
            Spacer(Modifier.width(8.dp))
            Text(text = label, style = MaterialTheme.typography.titleMediumEmphasized)
        }
    }
}

/** First row of the song sheets: a wide play button and the [actions] beside it. */
@Composable
internal fun SongSheetHeroRow(
    onPlay: () -> Unit,
    playDescription: String?,
    modifier: Modifier = Modifier,
    playLabel: String? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SheetPlayButton(
            onClick = onPlay,
            contentDescription = playDescription,
            label = playLabel,
            modifier = Modifier
                .weight(2f)
                .fillMaxHeight()
        )
        actions()
    }
}

/** The favorite toggle of a [SongSheetHeroRow]. */
@Composable
internal fun RowScope.SheetFavoriteButton(
    isFavorite: Boolean,
    icon: ImageVector,
    contentDescription: String,
    onToggle: () -> Unit,
) {
    FilledTonalIconToggleButton(
        checked = isFavorite,
        onCheckedChange = { onToggle() },
        shapes = SongSheetFavoriteShapes,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(28.dp))
    }
}

/** The share button of a [SongSheetHeroRow]. */
@Composable
internal fun RowScope.SheetShareButton(onClick: () -> Unit, contentDescription: String) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = SongSheetShareShapes,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
    ) {
        Icon(
            imageVector = Icons.Rounded.Share,
            contentDescription = contentDescription,
            modifier = Modifier.size(28.dp)
        )
    }
}

/** One button of a [QueueActionRow]. [description] is read out where it says more than the [label]. */
@Immutable
internal class QueueAction(
    val label: String,
    val icon: ImageVector,
    val description: String?,
    val onClick: () -> Unit
)

@Composable
private fun playNextAction(description: String, onClick: () -> Unit) = QueueAction(
    label = stringResource(R.string.detail_hero_play_next),
    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
    description = description,
    onClick = onClick
)

@Composable
private fun addToQueueAction(description: String, onClick: () -> Unit) = QueueAction(
    label = stringResource(R.string.action_add_to_queue),
    icon = Icons.AutoMirrored.Rounded.QueueMusic,
    description = description,
    onClick = onClick
)

@Composable
private fun playLastAction(onClick: () -> Unit) = QueueAction(
    label = stringResource(R.string.queue_play_last),
    icon = Icons.Rounded.VerticalAlignBottom,
    description = null,
    onClick = onClick
)

/** Play next, Add to queue and Play last for a selection. */
@Composable
internal fun QueueActionButtons(
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onPlayLast: () -> Unit,
    playNextDescription: String,
    addToQueueDescription: String,
    modifier: Modifier = Modifier,
) = QueueActionRow(
    actions = listOf(
        playNextAction(playNextDescription, onPlayNext),
        addToQueueAction(addToQueueDescription, onAddToQueue),
        playLastAction(onPlayLast)
    ),
    modifier = modifier
)

/**
 * [actions] as one row of connected buttons. Long translations wrap instead of being cut; three
 * buttons have their label below the icon, which leaves it more room.
 */
@Composable
private fun QueueActionRow(actions: List<QueueAction>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        actions.forEachIndexed { index, action ->
            QueueActionButton(
                action = action,
                shapes = when {
                    actions.size == 1 -> QueueSingleShapes
                    index == 0 -> QueueLeadingShapes
                    index == actions.lastIndex -> QueueTrailingShapes
                    else -> QueueMiddleShapes
                },
                isStacked = actions.size > 2,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun QueueActionButton(
    action: QueueAction,
    shapes: ButtonShapes,
    isStacked: Boolean,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(
        onClick = action.onClick,
        shapes = shapes,
        contentPadding = PaddingValues(horizontal = if (isStacked) 8.dp else 14.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 56.dp)
    ) {
        val icon = @Composable {
            Icon(
                imageVector = action.icon,
                // Read out only where it says more than the visible label.
                contentDescription = action.description?.takeIf { it != action.label },
                modifier = Modifier.size(24.dp)
            )
        }
        if (isStacked) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                icon()
                Spacer(Modifier.height(4.dp))
                Text(
                    text = action.label,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            icon()
            Spacer(Modifier.width(8.dp))
            Text(text = action.label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun shareSong(context: Context, shareable: ShareableSong, isStation: Boolean) {
    val shareIntent = Intent(Intent.ACTION_SEND)
    val chooserTitle = when (shareable) {
        is ShareableSong.AudioFile -> {
            shareIntent.type = "audio/*"
            shareIntent.putExtra(Intent.EXTRA_STREAM, shareable.uri)
            shareIntent.putExtra(Intent.EXTRA_TITLE, shareable.fileName)
            shareIntent.clipData = ClipData.newUri(
                context.contentResolver,
                shareable.fileName,
                shareable.uri
            )
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            R.string.song_info_share_chooser_title
        }

        is ShareableSong.Station -> {
            shareIntent.type = "text/plain"
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, shareable.name)
            shareIntent.putExtra(Intent.EXTRA_TEXT, "${shareable.name}\n${shareable.url}")
            if (isStation) R.string.song_share_station else R.string.youtube_share_link
        }

        ShareableSong.NeedsDownload -> {
            Toast.makeText(context, R.string.song_share_needs_download, Toast.LENGTH_LONG).show()
            return
        }

        ShareableSong.Missing -> {
            Toast.makeText(context, R.string.audio_bookmarks_file_not_found, Toast.LENGTH_LONG).show()
            return
        }
    }
    try {
        context.startActivity(Intent.createChooser(shareIntent, context.getString(chooserTitle)))
    } catch (e: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.error_share_song_format, e.localizedMessage ?: ""),
            Toast.LENGTH_LONG
        ).show()
    }
}

@Composable
private fun ToneTargetPickerDialog(
    onDismiss: () -> Unit,
    onTargetSelected: (ToneTarget) -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = appCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDialogIcon(target = null)
                    Text(
                        text = stringResource(R.string.song_info_tone_picker_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = stringResource(R.string.song_info_tone_picker_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier.clip(RoundedCornerShape(22.dp)),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    ToneTarget.values().forEach { target ->
                        ToneTargetOption(
                            target = target,
                            onClick = { onTargetSelected(target) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneTargetOption(
    target: ToneTarget,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape = RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
        leadingContent = {
            ToneDialogIcon(
                target = target,
                modifier = Modifier.size(42.dp),
                iconModifier = Modifier.size(22.dp),
            )
        },
        content = {
            Text(
                text = stringResource(target.titleResId),
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = {
            Text(stringResource(target.subtitleResId))
        },
    )
}

@Composable
private fun ToneConfirmationDialog(
    song: Song,
    target: ToneTarget,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = appCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDialogIcon(target = target)
                    Text(
                        text = stringResource(R.string.song_info_tone_confirm_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.song_info_tone_confirm_body,
                        song.title,
                        stringResource(target.confirmLabelResId),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                    FilledTonalButton(onClick = onConfirm) {
                        Text(stringResource(R.string.song_info_tone_confirm_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneDialogIcon(
    target: ToneTarget?,
    modifier: Modifier = Modifier.size(56.dp),
    iconModifier: Modifier = Modifier.size(28.dp),
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when (target) {
            ToneTarget.Ringtone -> Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            ToneTarget.Notification -> Icon(
                painter = painterResource(R.drawable.rounded_notifications_active_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            ToneTarget.Alarm -> Icon(
                painter = painterResource(R.drawable.rounded_alarm_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            null -> Icon(
                painter = painterResource(R.drawable.rounded_notifications_active_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

private val ToneTarget.titleResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_title
        ToneTarget.Notification -> R.string.song_info_tone_notification_title
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_title
    }

private val ToneTarget.subtitleResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_subtitle
        ToneTarget.Notification -> R.string.song_info_tone_notification_subtitle
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_subtitle
    }

private val ToneTarget.confirmLabelResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_label
        ToneTarget.Notification -> R.string.song_info_tone_notification_label
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_label
    }

@Composable
private fun SongInfoSegmentedListItem(
    headline: String,
    supporting: String,
    icon: ImageVector,
    iconDescription: String,
    onClick: (() -> Unit)? = null,
) {
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val content: @Composable () -> Unit = {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            content = { Text(headline) },
            supportingContent = { Text(supporting) },
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDescription,
                )
            }
        )
    }
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            // pressMorphClip draws the shape.
            shape = RectangleShape,
            color = containerColor,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .pressMorphClip(interactionSource),
            content = content
        )
    } else {
        Surface(
            shape = RoundedCornerShape(SegmentedRowCorner),
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun MetadataCleanupChangeRow(label: String, current: String, suggested: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = current,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textDecoration = TextDecoration.LineThrough
        )
        Text(
            text = suggested,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
