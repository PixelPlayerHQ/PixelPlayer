package com.pixel.player.presentation.navidrome.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.R
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeCoverUri
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.model.NavidromeMusicFolder
import com.pixel.player.data.navidrome.selectedNavidromeMusicFolderIds
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.CollapsibleTopBarState
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.CloudLibrarySelectorChoice
import com.pixel.player.presentation.components.CloudLibraryTag
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.LocalNetworkAccessCard
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.navidrome.NavidromeServerSummary
import com.pixel.player.presentation.navidrome.favorites.NavidromeFavoritesSyncSetting
import com.pixel.player.presentation.navidrome.playqueue.NavidromePlayQueueCard
import com.pixel.player.presentation.navidrome.streaming.NavidromeStreamingQualityCard
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatTimeAgo
import com.pixel.player.utils.titleLabel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList

@Composable
fun NavidromeDashboardScreen(
    viewModel: NavidromeDashboardViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenStreamingSettings: () -> Unit,
    onOpenPlaylist: (appPlaylistId: String) -> Unit
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val hasNoPlaylists by viewModel.hasNoPlaylists.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncProgress by viewModel.syncProgress.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val playlistSyncs by viewModel.playlistSyncs.collectAsStateWithLifecycle()
    val librarySongs by viewModel.librarySongs.collectAsStateWithLifecycle()
    val musicFolders by viewModel.musicFolders.collectAsStateWithLifecycle()
    val selectedMusicFolderIds by viewModel.selectedMusicFolderIds.collectAsStateWithLifecycle()
    val librarySelectionNeedsSync by viewModel.librarySelectionNeedsSync.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val readOnlyPlaylistIds by viewModel.readOnlyPlaylistIds.collectAsStateWithLifecycle()
    val accountSummaries by viewModel.accountSummaries.collectAsStateWithLifecycle()
    val selectedAccountId by viewModel.selectedAccountId.collectAsStateWithLifecycle()
    val syncStatuses by viewModel.syncStatuses.collectAsStateWithLifecycle()
    val lastSyncTime by viewModel.lastSyncTime.collectAsStateWithLifecycle()
    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()

    // The last server was removed: nothing is left to show.
    LaunchedEffect(isLoggedIn) { if (!isLoggedIn) onBack() }
    LaunchedEffect(viewModel) { viewModel.openPlaylist.collect { onOpenPlaylist(it) } }

    var accountToRename by remember { mutableStateOf<NavidromeAccountSummary?>(null) }
    var accountToRemove by remember { mutableStateOf<NavidromeAccountSummary?>(null) }
    accountToRename?.let { target ->
        RenameAccountDialog(
            account = target,
            onRename = { name ->
                viewModel.renameAccount(target.id, name)
                accountToRename = null
            },
            onDismiss = { accountToRename = null }
        )
    }
    accountToRemove?.let { target ->
        RemoveAccountDialog(
            account = target,
            onRemove = {
                viewModel.removeAccount(target.id)
                accountToRemove = null
            },
            onDismiss = { accountToRemove = null }
        )
    }

    val cardShape = appCornerShape(20.dp)

    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.screen_subsonic_dashboard_title),
        onBackClick = onBack,
        lazyListState = lazyListState
    ) { topBar ->
        DashboardContent(
            playlists = playlists,
            hasNoPlaylists = hasNoPlaylists,
            isSyncing = isSyncing,
            syncProgress = syncProgress,
            syncMessage = syncMessage,
            playlistSyncs = playlistSyncs,
            librarySongs = librarySongs,
            musicFolders = musicFolders,
            selectedMusicFolderIds = selectedMusicFolderIds,
            librarySelectionNeedsSync = librarySelectionNeedsSync,
            account = account,
            readOnlyPlaylistIds = readOnlyPlaylistIds,
            lastSyncTime = lastSyncTime,
            accountsSection = {
                NavidromeAccountsSection(
                    accounts = accountSummaries,
                    selectedAccountId = selectedAccountId,
                    syncStatuses = syncStatuses,
                    onSelect = viewModel::selectAccount,
                    onSetEnabled = viewModel::setAccountEnabled,
                    onRename = { accountToRename = it },
                    onRemove = { accountToRemove = it },
                    cardShape = cardShape
                )
            },
            onSyncAll = { viewModel.syncAllPlaylistsAndSongs() },
            onSelectMusicFolders = viewModel::setSelectedMusicFolderIds,
            onReloadMusicFolders = { viewModel.reloadMusicFolders() },
            onSyncPlaylist = { viewModel.syncPlaylistSongs(it) },
            onDeletePlaylist = { viewModel.deletePlaylist(it) },
            onOpenPlaylist = { viewModel.openPlaylist(it) },
            onOpenStreamingSettings = onOpenStreamingSettings,
            onLogout = { accountToRemove = account },
            cardShape = cardShape,
            lazyListState = lazyListState,
            topBar = topBar
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DashboardContent(
    playlists: ImmutableList<NavidromePlaylistEntity>?,
    hasNoPlaylists: Boolean,
    isSyncing: Boolean,
    syncProgress: Float?,
    syncMessage: NavidromeSyncMessage?,
    playlistSyncs: ImmutableMap<String, NavidromePlaylistSyncStatus>,
    librarySongs: ImmutableList<Song>,
    musicFolders: NavidromeMusicFoldersState,
    selectedMusicFolderIds: Set<String>,
    librarySelectionNeedsSync: Boolean,
    account: NavidromeAccountSummary?,
    readOnlyPlaylistIds: Set<String>,
    lastSyncTime: Long,
    accountsSection: @Composable () -> Unit,
    onSyncAll: () -> Unit,
    onSelectMusicFolders: (accountId: String, folderIds: Set<String>) -> Unit,
    onReloadMusicFolders: () -> Unit,
    onSyncPlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenStreamingSettings: () -> Unit,
    onLogout: () -> Unit,
    cardShape: Shape,
    lazyListState: LazyListState,
    topBar: CollapsibleTopBarState
) {
    // A switched-off account doesn't sync.
    val canSync = !isSyncing && account?.enabled == true

    // Deleting removes the playlist from the server too, so it is confirmed first.
    var playlistPendingDelete by remember { mutableStateOf<NavidromePlaylistEntity?>(null) }
    playlistPendingDelete?.let { playlist ->
        AppAlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text(stringResource(R.string.presentation_batch_b_delete_playlist_confirm_title)) },
            text = { Text(stringResource(R.string.subsonic_playlist_delete_confirm_body, playlist.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePlaylist(playlist.id)
                    playlistPendingDelete = null
                }) {
                    Text(stringResource(R.string.delete_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // One scrolling list, so the servers, settings and playlists all fit on small screens.
    LazyColumn(
        state = lazyListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = screenContentPadding(
            topBar = topBar,
            top = 8.dp,
            bottom = MiniPlayerHeight +
                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
        )
    ) {
        item(key = "local_network") {
            LocalNetworkAccessCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        item(key = "sync_message") {
        AnimatedVisibility(
            visible = syncMessage != null,
            enter = slideInVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium)
            ) + fadeIn(),
            exit = fadeOut()
        ) {
            rememberLastShown(syncMessage)?.let { message ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = cardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = if (message.isError)
                            MaterialTheme.colorScheme.errorContainer
                        else
                            MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSyncing && syncProgress == null) {
                                LoadingIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = LocalContentColor.current
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = RoundedSans,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSyncing && syncProgress != null) {
                                Text(
                                    text = "${(syncProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = RoundedSans,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        
                        if (isSyncing && syncProgress != null) {
                            Spacer(Modifier.height(12.dp))
                            LinearWavyProgressIndicator(
                                progress = { syncProgress },
                                modifier = Modifier.fillMaxWidth(),
                                color = LocalContentColor.current,
                                trackColor = LocalContentColor.current.copy(alpha = 0.2f),
                                waveSpeed = 0.dp,
                            )
                        }
                    }
                }
            }
        }

        }

        item(key = "accounts") { accountsSection() }

        item(key = "account") {
        account?.let { signedIn ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = cardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = R.drawable.ic_navidrome),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = Color.Unspecified
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = signedIn.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = playlists?.let { stringResource(R.string.synced_playlists_count, it.size) }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = RoundedSans,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.dash_last_synced_format, formatTimeAgo(lastSyncTime)),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = RoundedSans,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                        NavidromeServerSummary(
                            capabilities = signedIn.capabilities,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }

        }

        item(key = "menu") {
        SubsonicMenuCard(
            accountId = account?.id,
            isSyncing = isSyncing,
            canSync = canSync,
            musicFolders = musicFolders,
            selectedMusicFolderIds = selectedMusicFolderIds,
            librarySelectionNeedsSync = librarySelectionNeedsSync,
            onSelectMusicFolders = onSelectMusicFolders,
            onReloadMusicFolders = onReloadMusicFolders,
            onSyncAll = onSyncAll,
            onLogout = onLogout,
            cardShape = cardShape
        )

        }

        item(key = "play_queue") { NavidromePlayQueueCard(shape = cardShape) }
        item(key = "streaming") { NavidromeStreamingQualityCard(onClick = onOpenStreamingSettings, shape = cardShape) }

        item(key = "playlists_header") {
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.dash_title_playlists),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold
            )
            if (playlists?.isEmpty() == true) {
                TextButton(onClick = onSyncAll, enabled = canSync, shapes = ButtonDefaults.shapes()) {
                    Icon(
                        Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.dash_action_sync), fontFamily = RoundedSans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        }

        if (hasNoPlaylists) {
            item(key = "playlists_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.CloudQueue,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.dash_playlists_empty_title),
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = RoundedSans,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.dash_playlists_empty_hint_subsonic),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = RoundedSans,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
            }
        } else {
            run {
                items(
                    items = playlists.orEmpty(),
                    key = { "playlist_${it.id}" },
                    contentType = { "navidrome_playlist" }
                ) { playlist ->
                    // While the account is off, its songs are hidden and the server can't be told.
                    val isAccountOn = account?.enabled == true
                    val canDelete = isAccountOn && playlist.id != NavidromeRepository.LIBRARY_PLAYLIST_ID &&
                        playlist.id !in readOnlyPlaylistIds
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        PlaylistCard(
                            playlist = playlist,
                            onSyncClick = { onSyncPlaylist(playlist.id) },
                            onDeleteClick = { if (canDelete) playlistPendingDelete = playlist },
                            onClick = { onOpenPlaylist(playlist.id) },
                            canOpen = isAccountOn,
                            cardShape = cardShape,
                            canSync = canSync,
                            syncStatus = playlistSyncs[playlist.id],
                            canDelete = canDelete
                        )
                    }
                }

                if (librarySongs.isNotEmpty() && account?.enabled == true) {
                    item(key = "library_songs_header") {
                        Text(
                            text = stringResource(R.string.dash_library_playlist_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 24.dp, top = 14.dp, bottom = 4.dp)
                        )
                    }

                    items(
                        items = librarySongs,
                        key = { "song_${it.id}" },
                        contentType = { "navidrome_song" }
                    ) { song ->
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            SongCard(
                                song = song,
                                cardShape = cardShape
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubsonicMenuCard(
    accountId: String?,
    isSyncing: Boolean,
    canSync: Boolean,
    musicFolders: NavidromeMusicFoldersState,
    selectedMusicFolderIds: Set<String>,
    librarySelectionNeedsSync: Boolean,
    onSelectMusicFolders: (accountId: String, folderIds: Set<String>) -> Unit,
    onReloadMusicFolders: () -> Unit,
    onSyncAll: () -> Unit,
    onLogout: () -> Unit,
    cardShape: Shape
) {
    val folders = musicFolders.folders
    var showLibrarySelector by remember(musicFolders.accountId) { mutableStateOf(false) }
    val effectiveSelectedIds = selectedNavidromeMusicFolderIds(folders, selectedMusicFolderIds)
    val selectedFolderNames = remember(folders, effectiveSelectedIds) {
        folders.filter { it.id in effectiveSelectedIds }.map { it.name }.toImmutableList()
    }
    val librarySummary = when {
        musicFolders.loadFailed -> stringResource(R.string.navidrome_libraries_load_failed)
        // Some are selected, but not all of them are known yet.
        folders.isEmpty() && selectedMusicFolderIds.isNotEmpty() -> ""
        folders.isEmpty() -> stringResource(R.string.dash_libraries_all)
        effectiveSelectedIds.size == folders.size -> stringResource(R.string.dash_libraries_all)
        else -> stringResource(
            R.string.dash_libraries_selected_count,
            effectiveSelectedIds.size,
            folders.size
        )
    }

    if (showLibrarySelector && musicFolders.accountId != null) {
        LibrarySelectorSheet(
            musicFolders = folders,
            selectedMusicFolderIds = effectiveSelectedIds,
            onDismiss = { selection ->
                showLibrarySelector = false
                // Nothing selected would mean "all"; leave the choice as it was.
                if (selection.isNotEmpty() && selection != effectiveSelectedIds) {
                    onSelectMusicFolders(musicFolders.accountId, selection)
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.dash_quick_actions),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.dash_quick_actions_subsonic_subtitle),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            NavidromeLibrarySummaryPanel(
                librarySummary = librarySummary,
                selectedFolderNames = selectedFolderNames,
                selectedCount = effectiveSelectedIds.size,
                totalCount = folders.size,
                loadFailed = musicFolders.loadFailed,
                needsSync = librarySelectionNeedsSync,
                enabled = !isSyncing && (folders.size > 1 || musicFolders.loadFailed),
                onClick = { if (musicFolders.loadFailed) onReloadMusicFolders() else showLibrarySelector = true }
            )
            Spacer(modifier = Modifier.height(10.dp))
            NavidromeFavoritesSyncSetting(accountId = accountId, enabled = !isSyncing && accountId != null)
            Spacer(modifier = Modifier.height(16.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSyncAll,
                    shapes = ButtonDefaults.shapes(),
                    enabled = canSync,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    if (isSyncing) {
                        LoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.dash_status_syncing), fontFamily = RoundedSans)
                    } else {
                        Icon(
                            Icons.Rounded.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.dash_action_sync_library), fontFamily = RoundedSans)
                    }
                }

                FilledTonalButton(
                    onClick = onLogout,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.dash_action_disconnect), fontFamily = RoundedSans)
                }
            }
        }
    }
}

@Composable
private fun NavidromeLibrarySummaryPanel(
    librarySummary: String,
    selectedFolderNames: ImmutableList<String>,
    selectedCount: Int,
    totalCount: Int,
    loadFailed: Boolean,
    needsSync: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (needsSync) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val iconContainerColor = if (loadFailed) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val iconColor = if (loadFailed) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        tonalElevation = if (needsSync) 3.dp else 0.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(iconContainerColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (loadFailed) Icons.Rounded.Warning else Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = iconColor
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.dash_libraries_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = librarySummary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = RoundedSans,
                        color = if (needsSync) {
                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (enabled && !loadFailed) {
                    AssistChip(
                        onClick = onClick,
                        label = {
                            Text(
                                stringResource(R.string.dash_libraries_change),
                                fontFamily = RoundedSans
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize)
                            )
                        }
                    )
                }
            }

            if (needsSync || selectedFolderNames.isNotEmpty() || totalCount > 0) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (needsSync) {
                        CloudLibraryTag(
                            text = stringResource(R.string.dash_libraries_sync_needed),
                            icon = Icons.Rounded.Sync,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }

                    if (totalCount > 0) {
                        CloudLibraryTag(
                            text = stringResource(R.string.dash_libraries_selected_count, selectedCount, totalCount)
                        )
                    }

                    selectedFolderNames.take(3).forEach { folderName ->
                        CloudLibraryTag(
                            text = folderName,
                            icon = Icons.Rounded.CheckCircle,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }

                    val hiddenCount = (selectedFolderNames.size - 3).coerceAtLeast(0)
                    if (hiddenCount > 0) {
                        CloudLibraryTag(text = stringResource(R.string.dash_libraries_more_count, hiddenCount))
                    }
                }
            }
        }
    }
}

/** Starts from [selectedMusicFolderIds] and hands the edited selection, which may be empty, to [onDismiss]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySelectorSheet(
    musicFolders: ImmutableList<NavidromeMusicFolder>,
    selectedMusicFolderIds: Set<String>,
    onDismiss: (Set<String>) -> Unit
) {
    val availableIds = remember(musicFolders) { musicFolders.map { it.id }.toSet() }
    var selection by remember { mutableStateOf(selectedMusicFolderIds) }

    AppModalBottomSheet(onDismissRequest = { onDismiss(selection) }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            SheetTitle(
                text = stringResource(R.string.dash_libraries_title),
                contentPadding = PaddingValues(bottom = 4.dp)
            )
            Text(
                text = stringResource(R.string.dash_libraries_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            CloudLibrarySelectorChoice(
                icon = Icons.Rounded.SelectAll,
                title = stringResource(R.string.dash_libraries_all),
                subtitle = stringResource(R.string.dash_libraries_all_subtitle),
                checked = selection.size == availableIds.size,
                enabled = true,
                onClick = { selection = availableIds }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            musicFolders.forEach { folder ->
                CloudLibrarySelectorChoice(
                    icon = Icons.Rounded.LibraryMusic,
                    title = folder.name,
                    subtitle = stringResource(R.string.dash_libraries_folder_subtitle),
                    checked = folder.id in selection,
                    enabled = true,
                    onClick = {
                        selection = if (folder.id in selection) selection - folder.id else selection + folder.id
                    }
                )
            }
        }
    }
}

@Composable
private fun SongCard(
    song: Song,
    cardShape: Shape
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (song.albumArtUriString != null) {
                    SmartImage(
                        model = song.albumArtUriString,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxSize(),
                        targetSize = com.pixel.player.presentation.components.SmartImageListTargetSize
                    )
                } else {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleLabel(song.title),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = artistLabel(song.artist),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = RoundedSans,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PlaylistCard(
    playlist: NavidromePlaylistEntity,
    onSyncClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onClick: () -> Unit,
    canOpen: Boolean,
    cardShape: Shape,
    canSync: Boolean,
    syncStatus: NavidromePlaylistSyncStatus?,
    canDelete: Boolean
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canOpen, onClick = onClick),
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (playlist.coverArtId != null) {
                    SmartImage(
                        model = NavidromeCoverUri.build(playlist.accountId, playlist.coverArtId),
                        contentDescription = playlist.name,
                        contentScale = ContentScale.Crop,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxSize(),
                        targetSize = com.pixel.player.presentation.components.SmartImageListTargetSize
                    )
                } else {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = pluralStringResource(R.plurals.song_count, playlist.songCount, playlist.songCount),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = RoundedSans,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (syncStatus != null) {
                    Text(
                        text = syncStatus.message,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = RoundedSans,
                        color = if (syncStatus.isSyncing) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
            }

            FilledTonalIconButton(
                onClick = onSyncClick,
                shapes = IconButtonDefaults.shapes(),
                enabled = canSync && syncStatus?.isSyncing != true,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Icon(
                    Icons.Rounded.Sync,
                    contentDescription = stringResource(R.string.cd_sync),
                    modifier = Modifier.size(20.dp)
                )
            }

            if (canDelete) {
                Spacer(Modifier.width(8.dp))

                FilledTonalIconButton(
                    onClick = onDeleteClick,
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.cd_remove),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
