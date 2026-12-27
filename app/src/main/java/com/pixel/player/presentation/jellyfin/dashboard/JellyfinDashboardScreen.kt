package com.pixel.player.presentation.jellyfin.dashboard

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.R
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.jellyfin.selectedJellyfinLibraryIds
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.CollapsibleTopBarState
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.CloudLibrarySelectorChoice
import com.pixel.player.presentation.components.CloudLibraryTag
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.LocalNetworkAccessCard
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.jellyfin.JellyfinDisconnectDialog
import com.pixel.player.presentation.jellyfin.auth.JellyfinLoginActivity
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SwitchSettingItem
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.SegmentedRowGap
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.asString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList

@Composable
fun JellyfinDashboardScreen(
    viewModel: JellyfinDashboardViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenPlaylist: (appPlaylistId: String) -> Unit
) {
    val context = LocalContext.current
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val hasNoPlaylists by viewModel.hasNoPlaylists.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val libraries by viewModel.libraries.collectAsStateWithLifecycle()
    val librariesLoadFailed by viewModel.librariesLoadFailed.collectAsStateWithLifecycle()
    val selectedLibraryIds by viewModel.selectedLibraryIds.collectAsStateWithLifecycle()
    val librarySelectionNeedsSync by viewModel.librarySelectionNeedsSync.collectAsStateWithLifecycle()
    val syncFavorites by viewModel.syncFavorites.collectAsStateWithLifecycle()
    val readOnlyPlaylistIds by viewModel.readOnlyPlaylistIds.collectAsStateWithLifecycle()
    val playlistSyncs by viewModel.playlistSyncs.collectAsStateWithLifecycle()
    val sessionExpired by viewModel.sessionExpired.collectAsStateWithLifecycle()
    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()

    // The account was disconnected: nothing is left to show.
    LaunchedEffect(isLoggedIn) { if (!isLoggedIn) onBack() }
    LaunchedEffect(viewModel) { viewModel.openPlaylist.collect { onOpenPlaylist(it) } }

    val cardShape = appCornerShape(20.dp)

    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.auth_jellyfin_title),
        onBackClick = onBack,
        lazyListState = lazyListState
    ) { topBar ->
        JellyfinDashboardContent(
            playlists = playlists,
            hasNoPlaylists = hasNoPlaylists,
            isSyncing = isSyncing,
            syncMessage = syncMessage,
            username = viewModel.username,
            libraries = libraries,
            librariesLoadFailed = librariesLoadFailed,
            selectedLibraryIds = selectedLibraryIds,
            librarySelectionNeedsSync = librarySelectionNeedsSync,
            syncFavorites = syncFavorites,
            readOnlyPlaylistIds = readOnlyPlaylistIds,
            playlistSyncs = playlistSyncs,
            sessionExpired = sessionExpired,
            onSignInAgain = { context.startActivity(Intent(context, JellyfinLoginActivity::class.java)) },
            onToggleSyncFavorites = { viewModel.setSyncFavorites(it) },
            onRetryLibraries = { viewModel.loadLibraries() },
            onSelectLibraries = { viewModel.setSelectedLibraryIds(it) },
            onSyncAll = { viewModel.syncAllPlaylistsAndSongs() },
            onSyncPlaylist = { viewModel.syncPlaylistSongs(it) },
            onDeletePlaylist = { viewModel.deletePlaylist(it) },
            onOpenPlaylist = { viewModel.openPlaylist(it) },
            onLogout = { viewModel.logout() },
            cardShape = cardShape,
            lazyListState = lazyListState,
            topBar = topBar
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JellyfinDashboardContent(
    playlists: ImmutableList<JellyfinPlaylistEntity>?,
    hasNoPlaylists: Boolean,
    isSyncing: Boolean,
    syncMessage: JellyfinDashboardMessage?,
    username: String?,
    libraries: ImmutableList<JellyfinLibrary>,
    librariesLoadFailed: Boolean,
    selectedLibraryIds: Set<String>,
    librarySelectionNeedsSync: Boolean,
    syncFavorites: Boolean,
    readOnlyPlaylistIds: Set<String>,
    playlistSyncs: ImmutableMap<String, JellyfinPlaylistSyncStatus>,
    sessionExpired: Boolean,
    onSignInAgain: () -> Unit,
    onToggleSyncFavorites: (Boolean) -> Unit,
    onRetryLibraries: () -> Unit,
    onSelectLibraries: (Set<String>) -> Unit,
    onSyncAll: () -> Unit,
    onSyncPlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onLogout: () -> Unit,
    cardShape: Shape,
    lazyListState: LazyListState,
    topBar: CollapsibleTopBarState
) {
    // Deleting removes the playlist from the Jellyfin server too, so confirm first.
    var playlistPendingDelete by remember { mutableStateOf<JellyfinPlaylistEntity?>(null) }
    playlistPendingDelete?.let { playlist ->
        AppAlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text(stringResource(R.string.presentation_batch_b_delete_playlist_confirm_title)) },
            text = { Text(stringResource(R.string.jellyfin_playlist_delete_confirm_body, playlist.name)) },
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

    var confirmLogout by remember { mutableStateOf(false) }
    if (confirmLogout) {
        JellyfinDisconnectDialog(
            onDisconnect = {
                confirmLogout = false
                onLogout()
            },
            onDismiss = { confirmLogout = false }
        )
    }

    // One scrolling list, so the account, settings and playlists all fit on small screens.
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
        if (sessionExpired) {
            item(key = "session_expired", contentType = "session_expired") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.jellyfin_session_expired_body),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = RoundedSans
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onSignInAgain, shapes = ButtonDefaults.shapes()) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Login,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.jellyfin_sign_in_again), fontFamily = RoundedSans)
                        }
                    }
                }
            }
        }

        item(key = "local_network", contentType = "local_network") {
            LocalNetworkAccessCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }

        item(key = "sync_message", contentType = "sync_message") {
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
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSyncing) {
                                LoadingIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = LocalContentColor.current
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Text(
                                text = message.text.asString(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = RoundedSans
                            )
                        }
                    }
                }
            }
        }

        username?.let { name ->
            item(key = "account", contentType = "account") {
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
                                .background(Color(0xFF00A4DC)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_jellyfin),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = Color.White
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = name,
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
                        }
                    }
                }
            }
        }

        item(key = "menu", contentType = "menu") {
            JellyfinMenuCard(
                isSyncing = isSyncing,
                libraries = libraries,
                librariesLoadFailed = librariesLoadFailed,
                selectedLibraryIds = selectedLibraryIds,
                librarySelectionNeedsSync = librarySelectionNeedsSync,
                syncFavorites = syncFavorites,
                onToggleSyncFavorites = onToggleSyncFavorites,
                onRetryLibraries = onRetryLibraries,
                onSelectLibraries = onSelectLibraries,
                onSyncAll = onSyncAll,
                onLogout = { confirmLogout = true },
                cardShape = cardShape
            )
        }

        item(key = "playlists_header", contentType = "playlists_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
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
                    TextButton(onClick = onSyncAll, enabled = !isSyncing, shapes = ButtonDefaults.shapes()) {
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
            item(key = "playlists_empty", contentType = "playlists_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_jellyfin),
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
                        text = stringResource(R.string.dash_playlists_empty_hint_jellyfin),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = RoundedSans,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
        } else {
            items(
                items = playlists.orEmpty(),
                key = { "playlist_${it.id}" },
                contentType = { "jellyfin_playlist" }
            ) { playlist ->
                val canDelete = playlist.id !in readOnlyPlaylistIds
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    JellyfinPlaylistCard(
                        playlist = playlist,
                        syncStatus = playlistSyncs[playlist.id],
                        onSyncClick = { onSyncPlaylist(playlist.id) },
                        onDeleteClick = { if (canDelete) playlistPendingDelete = playlist },
                        onClick = { onOpenPlaylist(playlist.id) },
                        cardShape = cardShape,
                        isSyncing = isSyncing,
                        canDelete = canDelete
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JellyfinMenuCard(
    isSyncing: Boolean,
    libraries: ImmutableList<JellyfinLibrary>,
    librariesLoadFailed: Boolean,
    selectedLibraryIds: Set<String>,
    librarySelectionNeedsSync: Boolean,
    syncFavorites: Boolean,
    onToggleSyncFavorites: (Boolean) -> Unit,
    onRetryLibraries: () -> Unit,
    onSelectLibraries: (Set<String>) -> Unit,
    onSyncAll: () -> Unit,
    onLogout: () -> Unit,
    cardShape: Shape
) {
    var showLibrarySelector by remember { mutableStateOf(false) }
    val musicLibraries = remember(libraries) {
        libraries.filter { it.isMusic }.toImmutableList()
    }
    val effectiveSelectedIds = selectedJellyfinLibraryIds(musicLibraries, selectedLibraryIds)
    val selectedLibraryNames = remember(musicLibraries, effectiveSelectedIds) {
        musicLibraries.filter { it.id in effectiveSelectedIds }.map { it.name }.toImmutableList()
    }
    val librarySummary = when {
        librariesLoadFailed -> stringResource(R.string.jellyfin_libraries_load_failed)
        // Some are selected, but not all of them are known yet.
        libraries.isEmpty() && selectedLibraryIds.isNotEmpty() -> ""
        musicLibraries.isEmpty() -> stringResource(R.string.dash_libraries_all)
        effectiveSelectedIds.size == musicLibraries.size -> stringResource(R.string.dash_libraries_all)
        else -> stringResource(
            R.string.dash_libraries_selected_count,
            effectiveSelectedIds.size,
            musicLibraries.size
        )
    }

    if (showLibrarySelector) {
        JellyfinLibrarySelectorSheet(
            libraries = libraries,
            musicLibraries = musicLibraries,
            selectedLibraryIds = effectiveSelectedIds,
            onDismiss = { selection ->
                showLibrarySelector = false
                // Nothing selected would mean "all"; leave the choice as it was.
                if (selection.isNotEmpty() && selection != effectiveSelectedIds) onSelectLibraries(selection)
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
                text = stringResource(R.string.dash_quick_actions_jellyfin_subtitle),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            ExpressiveSettingsGroup {
                JellyfinLibrarySummaryPanel(
                    librarySummary = librarySummary,
                    selectedLibraryNames = selectedLibraryNames,
                    selectedCount = effectiveSelectedIds.size,
                    totalCount = musicLibraries.size,
                    loadFailed = librariesLoadFailed,
                    needsSync = librarySelectionNeedsSync,
                    enabled = !isSyncing && (musicLibraries.size > 1 || librariesLoadFailed),
                    onClick = { if (librariesLoadFailed) onRetryLibraries() else showLibrarySelector = true }
                )
                Spacer(modifier = Modifier.height(SegmentedRowGap))
                SwitchSettingItem(
                    title = stringResource(R.string.dash_jellyfin_sync_favorites_title),
                    subtitle = stringResource(R.string.dash_jellyfin_sync_favorites_subtitle),
                    checked = syncFavorites,
                    onCheckedChange = onToggleSyncFavorites,
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                    enabled = !isSyncing
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSyncAll,
                    shapes = ButtonDefaults.shapes(),
                    enabled = !isSyncing,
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
private fun JellyfinLibrarySummaryPanel(
    librarySummary: String,
    selectedLibraryNames: ImmutableList<String>,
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

    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource),
        enabled = enabled,
        shape = RectangleShape,
        color = containerColor,
        tonalElevation = if (needsSync) 3.dp else 0.dp,
        interactionSource = interactionSource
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

            if (needsSync || selectedLibraryNames.isNotEmpty() || totalCount > 0) {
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

                    selectedLibraryNames.take(3).forEach { libraryName ->
                        CloudLibraryTag(
                            text = libraryName,
                            icon = Icons.Rounded.CheckCircle,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }

                    val hiddenCount = (selectedLibraryNames.size - 3).coerceAtLeast(0)
                    if (hiddenCount > 0) {
                        CloudLibraryTag(text = stringResource(R.string.dash_libraries_more_count, hiddenCount))
                    }
                }
            }
        }
    }
}

/** Starts from [selectedLibraryIds] and hands the edited selection, which may be empty, to [onDismiss]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JellyfinLibrarySelectorSheet(
    libraries: ImmutableList<JellyfinLibrary>,
    musicLibraries: ImmutableList<JellyfinLibrary>,
    selectedLibraryIds: Set<String>,
    onDismiss: (Set<String>) -> Unit
) {
    val availableMusicIds = remember(musicLibraries) { musicLibraries.map { it.id }.toSet() }
    var selection by remember { mutableStateOf(selectedLibraryIds) }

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
                checked = selection.size == availableMusicIds.size,
                enabled = true,
                onClick = { selection = availableMusicIds }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            libraries.forEach { library ->
                if (library.isMusic) {
                    CloudLibrarySelectorChoice(
                        icon = Icons.Rounded.LibraryMusic,
                        title = library.name,
                        subtitle = stringResource(R.string.dash_libraries_folder_subtitle),
                        checked = library.id in selection,
                        enabled = true,
                        onClick = {
                            selection = if (library.id in selection) selection - library.id else selection + library.id
                        }
                    )
                } else {
                    CloudLibrarySelectorChoice(
                        icon = Icons.Rounded.Folder,
                        title = library.name,
                        subtitle = stringResource(R.string.dash_libraries_not_music),
                        checked = false,
                        enabled = false,
                        onClick = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun JellyfinPlaylistCard(
    playlist: JellyfinPlaylistEntity,
    syncStatus: JellyfinPlaylistSyncStatus?,
    onSyncClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onClick: () -> Unit,
    cardShape: Shape,
    isSyncing: Boolean,
    canDelete: Boolean
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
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
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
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
                syncStatus?.message?.let { message ->
                    Text(
                        text = message.text.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = RoundedSans,
                        color = if (message.isError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            FilledTonalIconButton(
                onClick = onSyncClick,
                shapes = IconButtonDefaults.shapes(),
                enabled = !isSyncing && syncStatus?.isSyncing != true,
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
                Spacer(Modifier.width(4.dp))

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
                        contentDescription = stringResource(R.string.delete_action),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
