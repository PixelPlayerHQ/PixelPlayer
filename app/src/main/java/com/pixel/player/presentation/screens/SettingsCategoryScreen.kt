package com.pixel.player.presentation.screens

import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.components.BackupModuleSelectionDialog
import com.pixel.player.presentation.components.BackupPasswordPromptDialog
import java.text.SimpleDateFormat
import java.util.Date
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.text.format.Formatter
import android.widget.Toast
import com.pixel.player.presentation.components.rememberAppMultiplePermissionsState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.pixel.player.R
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.ModuleRestoreDetail
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.model.AudioOutputMode
import com.pixel.player.data.preferences.AppLanguage
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.LaunchTab
import com.pixel.player.data.preferences.LibraryNavigationMode
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.preferences.SongTapAction
import com.pixel.player.data.preferences.SwipeToQueueAction
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.data.preferences.InterfaceAppearance
import com.pixel.player.utils.isIgnoringBatteryOptimizations
import com.pixel.player.utils.openBatteryOptimizationSettings
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.BackupDialogActionButton
import com.pixel.player.presentation.components.CollapsibleCommonTopBar
import com.pixel.player.presentation.components.ExpressiveTopBarContent
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaybackSpeedControls
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.settings.icons.AppIconSelectorItem
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.LyricsRefreshProgress
import com.pixel.player.presentation.viewmodel.M3uSyncViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.SettingsViewModel
import com.pixel.player.presentation.viewmodel.SmartMixViewModel
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.asString
import com.pixel.player.presentation.components.rememberModalSheetState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.screenContentPadding

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun SettingsCategoryScreen(
    categoryId: String,
    highlightKey: String? = null,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    m3uSyncViewModel: M3uSyncViewModel? = null,
    statsViewModel: com.pixel.player.presentation.viewmodel.StatsViewModel? = null,
    smartMixViewModel: SmartMixViewModel? = null,
    onBackClick: () -> Unit
) {
    val category = SettingsCategory.fromId(categoryId) ?: return
    val context = LocalContext.current
    // Defer category-specific ViewModels until their category or dialog is actually opened so
    // browsing Appearance/Playback/etc. never initializes StatsViewModel (playback_history.json),
    // M3uSyncViewModel, or SmartMixViewModel.
    val resolvedM3uSyncViewModel = if (category == SettingsCategory.LIBRARY) {
        m3uSyncViewModel ?: hiltViewModel<M3uSyncViewModel>()
    } else {
        m3uSyncViewModel
    }
    val resolvedSmartMixViewModel = if (category == SettingsCategory.LIBRARY) {
        smartMixViewModel ?: hiltViewModel<SmartMixViewModel>()
    } else {
        smartMixViewModel
    }
    
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val playbackSpeed by settingsViewModel.playbackSpeed.collectAsStateWithLifecycle()
    val isSyncing by settingsViewModel.isSyncing.collectAsStateWithLifecycle()
    val syncProgress by settingsViewModel.syncProgress.collectAsStateWithLifecycle()
    val dataTransferProgress by settingsViewModel.dataTransferProgress.collectAsStateWithLifecycle()
    val m3uSyncState = resolvedM3uSyncViewModel?.state?.collectAsStateWithLifecycle()?.value
    val paletteRegenerateTargets by playerViewModel.paletteRegenerationTargets.collectAsStateWithLifecycle()
    var refreshRequested by remember { mutableStateOf(false) }
    var syncRequestObservedRunning by remember { mutableStateOf(false) }
    var syncIndicatorLabel by remember { mutableStateOf<String?>(null) }
    var showRebuildDatabaseWarning by remember { mutableStateOf(false) }
    var showRegenerateDailyMixDialog by remember { mutableStateOf(false) }
    var showRegenerateStatsDialog by remember { mutableStateOf(false) }
    var showRegenerateAllPalettesDialog by remember { mutableStateOf(false) }
    var showExportDataDialog by rememberSaveable { mutableStateOf(false) }
    var showImportFlow by rememberSaveable { mutableStateOf(false) }
    var exportSections by rememberSaveable(stateSaver = BackupSectionsSaver) {
        mutableStateOf(BackupSection.defaultSelection)
    }
    var showExportEncryptionDialog by rememberSaveable { mutableStateOf(false) }
    var minSongDurationDraft by remember(uiState.minSongDuration) {
        mutableStateOf(uiState.minSongDuration.toFloat())
    }
    var minTracksPerAlbumDraft by remember(uiState.minTracksPerAlbum) {
        mutableStateOf(uiState.minTracksPerAlbum.toFloat())
    }
    var minTracksPerArtistDraft by remember(uiState.minTracksPerArtist) {
        mutableStateOf(uiState.minTracksPerArtist.toFloat())
    }
    var albumArtCacheLimitDraft by remember(uiState.albumArtCacheLimitMb) {
        mutableStateOf(uiState.albumArtCacheLimitMb.toFloat())
    }

    val useFolderAlbumArt by settingsViewModel.useFolderAlbumArt.collectAsStateWithLifecycle()

    // Reading a cover image next to an audio file needs READ_MEDIA_IMAGES on API 33+;
    // READ_MEDIA_AUDIO covers audio files only. Older Android versions use the storage
    // permission also requested during setup; it may have been revoked since then.
    //
    // Request selected-photo access alongside full access on Android 14+. Without it Android's
    // compatibility mode reports a temporary full grant even when only selected photos are
    // readable. Folder discovery needs full access, so a partial grant leaves the setting off.
    val folderArtRefreshingMessage = stringResource(R.string.setcat_folder_album_art_refreshing)
    val folderArtPermissionMessage =
        stringResource(R.string.setcat_folder_album_art_permission_required)
    val enableFolderAlbumArt: () -> Unit = {
        settingsViewModel.setUseFolderAlbumArt(true)
        Toast.makeText(context, folderArtRefreshingMessage, Toast.LENGTH_SHORT).show()
    }
    val folderArtPermissions = remember {
        com.pixel.player.utils.folderArtworkPermissions(Build.VERSION.SDK_INT)
    }
    val imagesPermissionState = rememberAppMultiplePermissionsState(folderArtPermissions) { grants ->
        if (grants[folderArtPermissions.first()] == true) {
            enableFolderAlbumArt()
        } else {
            Toast.makeText(context, folderArtPermissionMessage, Toast.LENGTH_LONG).show()
        }
    }
    // Shown as off when the permission is gone even though the preference is still true: the
    // feature genuinely is not working in that state, and tapping it re-requests access.
    val hasImagesPermission = imagesPermissionState.permissions.any {
        it.permission == folderArtPermissions.first() && it.isGranted
    }
    val onFolderAlbumArtToggled: (Boolean) -> Unit = { enabled ->
        when {
            !enabled -> settingsViewModel.setUseFolderAlbumArt(false)
            hasImagesPermission -> enableFolderAlbumArt()
            else -> imagesPermissionState.launchMultiplePermissionRequest()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = settingsViewModel::onExportFileChosen
    )

    // Unlike GetContent, this can grant access that outlasts the app, for the recent backups.
    val importFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.inspectBackupFile(uri)
    }

    val m3uFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) resolvedM3uSyncViewModel?.selectFolder(uri)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(settingsViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            settingsViewModel.dataTransferEvents.collectLatest { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (resolvedM3uSyncViewModel != null) {
        LaunchedEffect(resolvedM3uSyncViewModel, lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                resolvedM3uSyncViewModel.messages.collectLatest { message ->
                    Toast.makeText(context, message.resolve(context), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(isSyncing, refreshRequested) {
        if (!refreshRequested) return@LaunchedEffect

        if (isSyncing) {
            syncRequestObservedRunning = true
        } else if (syncRequestObservedRunning) {
            Toast.makeText(context, context.getString(R.string.toast_library_sync_finished), Toast.LENGTH_SHORT).show()
            refreshRequested = false
            syncRequestObservedRunning = false
            syncIndicatorLabel = null
        }
    }

    var showPaletteRegenerateSheet by remember { mutableStateOf(false) }
    var isPaletteRegenerateRunning by remember { mutableStateOf(false) }
    var isPaletteBulkRegenerateRunning by remember { mutableStateOf(false) }
    var paletteBulkCompletedCount by remember { mutableStateOf(0) }
    var paletteBulkTotalCount by remember { mutableStateOf(0) }
    var paletteSongSearchQuery by remember { mutableStateOf("") }
    val paletteRegenerateSheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val isAnyPaletteRegenerateRunning = isPaletteRegenerateRunning || isPaletteBulkRegenerateRunning
    val filteredPaletteSongs = remember(paletteRegenerateTargets, paletteSongSearchQuery) {
        val query = paletteSongSearchQuery.trim()
        if (query.isBlank()) {
            paletteRegenerateTargets
        } else {
            paletteRegenerateTargets.filter { song ->
                song.title.contains(query, ignoreCase = true) ||
                    song.displayArtist.contains(query, ignoreCase = true) ||
                    song.album.contains(query, ignoreCase = true)
            }
        }.toImmutableList()
    }

    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()
    
    val categoryTitle = stringResource(category.titleRes)
    val isLongTitle = categoryTitle.length > 13
    
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val maxTopBarHeight = if (isLongTitle) 200.dp else 180.dp

    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = minTopBarHeight,
        maxHeight = maxTopBarHeight
    )
    val collapseFraction = topBarState.collapseFraction
    val nestedScrollConnection = topBarState.nestedScrollConnection
    val titleMaxLines = if (isLongTitle) 2 else 1

    Box(
        modifier =
            Modifier.nestedScroll(nestedScrollConnection).fillMaxSize()
    ) {
        val currentTopBarHeightDp = with(density) { topBarState.heightPx.toDp() }
        
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                top = currentTopBarHeightDp + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            )
        ) {
            item {
               Column(
                    modifier = Modifier.background(Color.Transparent)
               ) {
                    when (category) {
                        SettingsCategory.LIBRARY -> {
                            SettingsSubsection(title = stringResource(R.string.setcat_library_structure)) {
                                SettingsItem(
                                    title = stringResource(R.string.setcat_excluded_directories_title),
                                    subtitle = stringResource(R.string.setcat_excluded_directories_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_library_excluded_directories", highlightKey),
                                    onClick = { navController.navigateSafely(Screen.ExcludedDirectories.route) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.setcat_artists_title),
                                    subtitle = stringResource(R.string.setcat_artists_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_library_artists", highlightKey),
                                    onClick = { navController.navigateSafely(Screen.ArtistSettings.createRoute()) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_group_local_albums_by_title),
                                    subtitle = stringResource(R.string.setcat_group_local_albums_by_title_subtitle),
                                    checked = uiState.groupLocalAlbumsByTitle,
                                    onCheckedChange = settingsViewModel::setGroupLocalAlbumsByTitle,
                                    leadingIcon = { Icon(Icons.Outlined.Album, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_library_group_local_albums_by_title", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_filtering)) {
                                SliderSettingsItem(
                                    label = stringResource(R.string.setcat_min_song_duration),
                                    value = minSongDurationDraft,
                                    valueRange = 0f..120000f,
                                    steps = 23,
                                    onValueChange = { minSongDurationDraft = ((it / 5000f).roundToInt() * 5000).toFloat() },
                                    onValueChangeFinished = {
                                        val selectedDuration = ((minSongDurationDraft / 5000f).roundToInt() * 5000).coerceIn(0, 120000)
                                        if (selectedDuration != uiState.minSongDuration) {
                                            settingsViewModel.setMinSongDuration(selectedDuration)
                                        }
                                    },
                                    valueText = { value -> "${(value / 1000f).roundToInt()}s" },
                                    modifier = Modifier.settingHighlight("item_library_min_duration", highlightKey)
                                )
                                SliderSettingsItem(
                                    label = stringResource(R.string.setcat_min_tracks_per_album),
                                    value = minTracksPerAlbumDraft,
                                    valueRange = 1f..5f,
                                    steps = 3,
                                    onValueChange = { minTracksPerAlbumDraft = it.roundToInt().toFloat() },
                                    onValueChangeFinished = {
                                        val selectedTracks = minTracksPerAlbumDraft.roundToInt().coerceIn(1, 5)
                                        if (selectedTracks != uiState.minTracksPerAlbum) {
                                            settingsViewModel.setMinTracksPerAlbum(selectedTracks)
                                        }
                                    },
                                    valueText = { value -> "${value.roundToInt()}" },
                                    modifier = Modifier.settingHighlight("item_library_min_tracks", highlightKey)
                                )
                                SliderSettingsItem(
                                    label = stringResource(R.string.setcat_min_tracks_per_artist),
                                    value = minTracksPerArtistDraft,
                                    valueRange = 1f..5f,
                                    steps = 3,
                                    onValueChange = { minTracksPerArtistDraft = it.roundToInt().toFloat() },
                                    onValueChangeFinished = {
                                        val selectedTracks = minTracksPerArtistDraft.roundToInt().coerceIn(1, 5)
                                        if (selectedTracks != uiState.minTracksPerArtist) {
                                            settingsViewModel.setMinTracksPerArtist(selectedTracks)
                                        }
                                    },
                                    valueText = { value -> "${value.roundToInt()}" },
                                    modifier = Modifier.settingHighlight("item_library_min_artist_tracks", highlightKey)
                                )
                                SliderSettingsItem(
                                    label = stringResource(R.string.setcat_album_art_cache_limit),
                                    value = albumArtCacheLimitDraft,
                                    valueRange = 50f..1500f,
                                    steps = 28,
                                    onValueChange = { albumArtCacheLimitDraft = ((it / 50f).roundToInt() * 50).toFloat() },
                                    onValueChangeFinished = {
                                        val selectedLimit = ((albumArtCacheLimitDraft / 50f).roundToInt() * 50).coerceIn(50, 1500)
                                        if (selectedLimit != uiState.albumArtCacheLimitMb) {
                                            settingsViewModel.setAlbumArtCacheLimitMb(selectedLimit)
                                        }
                                    },
                                    valueText = { value -> "${value.roundToInt()} MB" },
                                    modifier = Modifier.settingHighlight("item_library_album_art_cache", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_sync_scanning)) {
                                Box(modifier = Modifier.settingHighlight("item_library_refresh", highlightKey)) {
                                RefreshLibraryItem(
                                    isSyncing = isSyncing,
                                    syncProgress = syncProgress,
                                    activeOperationLabel = if (isSyncing) syncIndicatorLabel else null,
                                    onFullSync = {
                                        if (isSyncing) return@RefreshLibraryItem
                                        refreshRequested = true
                                        syncRequestObservedRunning = false
                                        syncIndicatorLabel = context.getString(R.string.setcat_sync_full_rescan_label)
                                        Toast.makeText(context, context.getString(R.string.toast_full_rescan_started), Toast.LENGTH_SHORT).show()
                                        settingsViewModel.fullSyncLibrary()
                                    },
                                    onRebuild = {
                                        if (isSyncing) return@RefreshLibraryItem
                                        showRebuildDatabaseWarning = true
                                    }
                                )
                                }
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_auto_scan_lrc_title),
                                    subtitle = stringResource(R.string.setcat_auto_scan_lrc_subtitle),
                                    checked = uiState.autoScanLrcFiles,
                                    onCheckedChange = { settingsViewModel.setAutoScanLrcFiles(it) },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_library_auto_scan_lrc", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_folder_album_art_title),
                                    subtitle = stringResource(R.string.setcat_folder_album_art_subtitle),
                                    checked = useFolderAlbumArt && hasImagesPermission,
                                    onCheckedChange = onFolderAlbumArtToggled,
                                    leadingIcon = { Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_library_folder_album_art", highlightKey)
                                )
                                SettingsItem(
                                    title = stringResource(R.string.setcat_find_duplicates_title),
                                    subtitle = stringResource(R.string.setcat_find_duplicates_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_library_find_duplicates", highlightKey),
                                    onClick = { navController.navigateSafely(Screen.Duplicates.createRoute()) }
                                )
                            }

                            if (resolvedM3uSyncViewModel != null && m3uSyncState != null) {
                                SettingsSubsection(title = stringResource(R.string.setcat_m3u_sync_section)) {
                                    SwitchSettingItem(
                                        title = stringResource(R.string.setcat_m3u_sync_title),
                                        subtitle = if (m3uSyncState.enabled) {
                                            val folder = remember(m3uSyncState.treeUri) {
                                                m3uSyncState.treeUri
                                                    ?.let(Uri::parse)
                                                    ?.lastPathSegment
                                                    ?.substringAfterLast(':')
                                                    .orEmpty()
                                            }
                                            stringResource(
                                                R.string.setcat_m3u_sync_enabled_subtitle,
                                                folder.ifBlank { stringResource(R.string.setcat_m3u_sync_selected_folder) },
                                            )
                                        } else {
                                            stringResource(R.string.setcat_m3u_sync_disabled_subtitle)
                                        },
                                        checked = m3uSyncState.enabled,
                                        onCheckedChange = { enabled ->
                                            if (enabled) m3uFolderPicker.launch(null) else resolvedM3uSyncViewModel.disable()
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Outlined.Folder,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                            )
                                        },
                                        modifier = Modifier.settingHighlight("item_library_m3u_sync", highlightKey),
                                    )
                                    if (m3uSyncState.enabled) {
                                        SettingsItem(
                                            title = stringResource(R.string.setcat_m3u_sync_now_title),
                                            subtitle = when {
                                                m3uSyncState.syncFailed -> stringResource(R.string.m3u_sync_error)
                                                m3uSyncState.lastReport != null -> {
                                                    val report = m3uSyncState.lastReport
                                                    stringResource(
                                                        R.string.setcat_m3u_sync_result,
                                                        report.changed,
                                                        report.conflicts.size,
                                                        report.unresolvedEntries,
                                                    )
                                                }
                                                else -> stringResource(R.string.setcat_m3u_sync_now_subtitle)
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.Restore,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.secondary,
                                                )
                                            },
                                            trailingIcon = {
                                                if (m3uSyncState.isSyncing) {
                                                    LoadingIndicator(modifier = Modifier.size(20.dp))
                                                }
                                            },
                                            modifier = Modifier.settingHighlight(
                                                "item_library_m3u_sync_now",
                                                highlightKey,
                                            ),
                                            onClick = {
                                                if (!m3uSyncState.isSyncing) resolvedM3uSyncViewModel.syncNow()
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsSubsection(title = stringResource(R.string.mix_title)) {
                                val smartMixHistoryCleared = stringResource(R.string.setcat_smart_mix_history_cleared)
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_smart_mix_history_title),
                                    subtitle = stringResource(R.string.setcat_smart_mix_history_subtitle),
                                    icon = { Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.setcat_smart_mix_history_action),
                                    onPrimaryAction = {
                                        resolvedSmartMixViewModel?.clearHistory {
                                            Toast.makeText(context, smartMixHistoryCleared, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.settingHighlight("item_library_smart_mix_history", highlightKey)
                                )
                            }

                            SettingsSubsection(
                                title = stringResource(R.string.setcat_online_services),
                                addBottomSpace = false
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_external_lyrics_title),
                                    subtitle = stringResource(R.string.setcat_external_lyrics_subtitle),
                                    checked = uiState.externalLyricsEnabled,
                                    onCheckedChange = { settingsViewModel.setExternalLyricsEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_library_external_lyrics", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_external_artist_images_title),
                                    subtitle = stringResource(R.string.setcat_external_artist_images_subtitle),
                                    checked = uiState.externalArtistImagesEnabled,
                                    onCheckedChange = { settingsViewModel.setExternalArtistImagesEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_artist_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_library_external_artist_images", highlightKey)
                                )
                            }

                        }
                        SettingsCategory.APPEARANCE -> {
                            val useSmoothCorners by settingsViewModel.useSmoothCorners.collectAsStateWithLifecycle()

                            SettingsSubsection(title = stringResource(R.string.setcat_global_theme)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_app_language_label),
                                    description = stringResource(R.string.setcat_app_language_desc),
                                    options = AppLanguage.getLanguageOptions(context),
                                    selectedKey = uiState.appLanguageTag,
                                    onSelectionChanged = {
                                        settingsViewModel.setAppLanguage(it)
                                        (context as? Activity)?.recreate()
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Language, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_app_language", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_app_theme_label),
                                    description = stringResource(R.string.setcat_app_theme_desc),
                                    options = mapOf(
                                        AppThemeMode.LIGHT to stringResource(R.string.setcat_theme_light),
                                        AppThemeMode.DARK to stringResource(R.string.setcat_theme_dark),
                                        AppThemeMode.FOLLOW_SYSTEM to stringResource(R.string.setcat_theme_follow_system)
                                    ),
                                    selectedKey = uiState.appThemeMode,
                                    onSelectionChanged = { settingsViewModel.setAppThemeMode(it) },
                                    leadingIcon = { Icon(Icons.Outlined.LightMode, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_app_theme", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_theme_preset_label),
                                    description = stringResource(R.string.setcat_theme_preset_desc),
                                    options = mapOf(
                                        ThemePreset.DEFAULT to stringResource(R.string.setcat_theme_preset_default),
                                        ThemePreset.AMOLED to stringResource(R.string.setcat_theme_preset_amoled)
                                    ),
                                    selectedKey = uiState.themePreset,
                                    onSelectionChanged = { settingsViewModel.setThemePreset(it) },
                                    leadingIcon = { Icon(Icons.Outlined.Contrast, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_theme_preset", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_system_font_title),
                                    subtitle = stringResource(R.string.setcat_system_font_subtitle),
                                    checked = uiState.interfaceAppearance.useSystemFont,
                                    onCheckedChange = settingsViewModel::setUseSystemFont,
                                    leadingIcon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_system_font", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_interface_scale_title),
                                    description = stringResource(R.string.setcat_interface_scale_subtitle),
                                    options = InterfaceAppearance.scaleOptions.associate {
                                        it.toString() to stringResource(R.string.setcat_interface_scale_percent, it)
                                    },
                                    selectedKey = uiState.interfaceAppearance.scalePercent.toString(),
                                    onSelectionChanged = { it.toIntOrNull()?.let(settingsViewModel::setInterfaceScale) },
                                    leadingIcon = { Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_interface_scale", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_global_now_playing_theme_title),
                                    subtitle = stringResource(R.string.setcat_global_now_playing_theme_subtitle),
                                    checked = uiState.globalNowPlayingThemeEnabled,
                                    onCheckedChange = settingsViewModel::setGlobalNowPlayingThemeEnabled,
                                    leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_global_now_playing_theme", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_smooth_corners_title),
                                    subtitle = stringResource(R.string.setcat_smooth_corners_subtitle),
                                    checked = useSmoothCorners,
                                    onCheckedChange = settingsViewModel::setUseSmoothCorners,
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_rounded_corner_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_smooth_corners", highlightKey)
                                )
                                SettingsItem(
                                    title = stringResource(R.string.blur_settings_title),
                                    subtitle = stringResource(R.string.blur_settings_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.BlurOn, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.BlurSettings.createRoute()) },
                                    modifier = Modifier.settingHighlight("item_appearance_blur_settings", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_show_scrollbar_title),
                                    subtitle = stringResource(R.string.setcat_show_scrollbar_subtitle),
                                    checked = uiState.showScrollbar,
                                    onCheckedChange = { settingsViewModel.setShowScrollbar(it) },
                                    leadingIcon = { Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_show_scrollbar", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.app_icon_section)) {
                                AppIconSelectorItem(
                                    modifier = Modifier.settingHighlight("item_appearance_app_icon", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_now_playing)) {
                                SettingsItem(
                                    title = stringResource(R.string.setcat_now_playing),
                                    subtitle = stringResource(R.string.now_playing_settings_entry_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.NowPlayingSettings.createRoute()) },
                                    modifier = Modifier.settingHighlight("item_appearance_now_playing", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_home_collage)) {
                                CollageSelectorItem(
                                    label = stringResource(R.string.setcat_collage_pattern_label),
                                    description = stringResource(R.string.setcat_collage_pattern_desc),
                                    pattern = uiState.collagePattern,
                                    onClick = { navController.navigateSafely(Screen.CollageSettings.createRoute()) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_view_column_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_collage_pattern", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_navigation_bar)) {
                                NavBarStyleSelectorItem(
                                    selectedStyle = uiState.navBarStyle,
                                    onOpenScreen = { navController.navigateSafely(Screen.NavBarStyleSettings.createRoute()) }
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_lyrics_screen)) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_immersive_lyrics_title),
                                    subtitle = stringResource(R.string.setcat_immersive_lyrics_subtitle),
                                    checked = uiState.immersiveLyricsEnabled,
                                    onCheckedChange = { settingsViewModel.setImmersiveLyricsEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_immersive_lyrics", highlightKey)
                                )

                                if (uiState.immersiveLyricsEnabled) {
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.setcat_auto_hide_delay_label),
                                        description = stringResource(R.string.setcat_auto_hide_delay_desc),
                                        options = mapOf(
                                            "3000" to stringResource(R.string.setcat_lyrics_delay_3s),
                                            "4000" to stringResource(R.string.setcat_lyrics_delay_4s),
                                            "5000" to stringResource(R.string.setcat_lyrics_delay_5s),
                                            "6000" to stringResource(R.string.setcat_lyrics_delay_6s)
                                        ),
                                        selectedKey = uiState.immersiveLyricsTimeout.toString(),
                                        onSelectionChanged = { settingsViewModel.setImmersiveLyricsTimeout(it.toLong()) },
                                        leadingIcon = { Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.secondary) },
                                        modifier = Modifier.settingHighlight("item_appearance_lyrics_auto_hide_delay", highlightKey)
                                    )
                                }
                            }

                            SettingsSubsection(
                                title = stringResource(R.string.setcat_app_navigation_section),
                                addBottomSpace = false
                            ) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_default_tab_label),
                                    description = stringResource(R.string.setcat_default_tab_desc),
                                    options = mapOf(
                                        LaunchTab.HOME to stringResource(R.string.tab_home),
                                        LaunchTab.SEARCH to stringResource(R.string.search),
                                        LaunchTab.LIBRARY to stringResource(R.string.tab_library),
                                    ),
                                    selectedKey = uiState.launchTab,
                                    onSelectionChanged = { settingsViewModel.setLaunchTab(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.tab_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_default_tab", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_library_navigation_label),
                                    description = stringResource(R.string.setcat_library_navigation_desc),
                                    options = mapOf(
                                        LibraryNavigationMode.TAB_ROW to stringResource(R.string.setcat_library_nav_tab_row),
                                        LibraryNavigationMode.COMPACT_PILL to stringResource(R.string.setcat_library_nav_compact_pill)
                                    ),
                                    selectedKey = uiState.libraryNavigationMode,
                                    onSelectionChanged = { settingsViewModel.setLibraryNavigationMode(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_library_music_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_appearance_library_navigation", highlightKey)
                                )
                            }
                        }
                        SettingsCategory.PLAYBACK -> {
                            SettingsSubsection(title = stringResource(R.string.setcat_background_playback)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_keep_playing_label),
                                    description = stringResource(R.string.setcat_keep_playing_desc),
                                    options = mapOf("true" to stringResource(R.string.label_on), "false" to stringResource(R.string.label_off)),
                                    selectedKey = if (uiState.keepPlayingInBackground) "true" else "false",
                                    onSelectionChanged = { settingsViewModel.setKeepPlayingInBackground(it.toBoolean()) },
                                    leadingIcon = { Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_keep_playing", highlightKey)
                                )
                                SettingsItem(
                                    title = stringResource(R.string.setcat_battery_optimization_title),
                                    subtitle = stringResource(R.string.setcat_battery_optimization_subtitle),
                                    onClick = {
                                        when {
                                            isIgnoringBatteryOptimizations(context) -> Toast.makeText(
                                                context,
                                                context.getString(R.string.setcat_toast_battery_already_disabled),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            !openBatteryOptimizationSettings(context) -> Toast.makeText(
                                                context,
                                                context.getString(R.string.setcat_toast_battery_settings_unavailable),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_all_inclusive_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_battery_optimization", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_keep_screen_awake_title),
                                    subtitle = stringResource(R.string.setcat_keep_screen_awake_subtitle),
                                    checked = uiState.keepScreenAwakeWhilePlaying,
                                    onCheckedChange = {
                                        settingsViewModel.setKeepScreenAwakeWhilePlaying(it)
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.LightMode,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                        )
                                    },
                                    modifier = Modifier.settingHighlight(
                                        "item_playback_keep_screen_awake",
                                        highlightKey,
                                    ),
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_replaygain_section)) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_replaygain_enable_title),
                                    subtitle = stringResource(R.string.setcat_replaygain_enable_subtitle),
                                    checked = uiState.replayGainEnabled,
                                    onCheckedChange = { settingsViewModel.setReplayGainEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_replaygain", highlightKey)
                                )
                                AnimatedVisibility(
                                    visible = uiState.replayGainEnabled,
                                    enter = expandVertically(animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(animationSpec = spring(stiffness = 400f)),
                                    exit = shrinkVertically(animationSpec = spring(stiffness = 500f)) + fadeOut(animationSpec = spring(stiffness = 500f))
                                ) {
                                    ThemeSelectorItem(
                                        label = stringResource(R.string.setcat_gain_mode_label),
                                        description = stringResource(R.string.setcat_gain_mode_desc),
                                        options = mapOf("track" to stringResource(R.string.setcat_gain_mode_track), "album" to stringResource(R.string.setcat_gain_mode_album)),
                                        selectedKey = if (uiState.replayGainUseAlbumGain) "album" else "track",
                                        onSelectionChanged = { settingsViewModel.setReplayGainUseAlbumGain(it == "album") },
                                        leadingIcon = { Icon(painterResource(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                        modifier = Modifier.settingHighlight("item_playback_gain_mode", highlightKey)
                                    )
                                }
                                LoudnessAnalysisSettingItems(uiState, settingsViewModel, highlightKey)
                            }

                            SettingsSubsection(title = stringResource(R.string.engine_playback_extras_section)) {
                                PlaybackExtrasSettingItems(uiState, settingsViewModel, highlightKey)
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_headphones)) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_headphones_resume_title),
                                    subtitle = stringResource(R.string.setcat_headphones_resume_subtitle),
                                    checked = uiState.resumeOnHeadsetReconnect,
                                    onCheckedChange = { settingsViewModel.setResumeOnHeadsetReconnect(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_headset_resume", highlightKey)
                                )
                                BluetoothAutoPlaySettingItems(uiState, settingsViewModel, highlightKey)
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_qs_tile_section)) {
                                PlayMusicTileSettingItem(uiState, settingsViewModel, highlightKey)
                                SwitchSettingItem(
                                    title = stringResource(R.string.automation_allow_title),
                                    subtitle = stringResource(R.string.automation_allow_subtitle),
                                    checked = uiState.allowAutomationApps,
                                    onCheckedChange = { settingsViewModel.setAllowAutomationApps(it) },
                                    leadingIcon = { Icon(Icons.Rounded.SettingsRemote, null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_allow_automation", highlightKey)
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_queue_transitions)) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_crossfade_label),
                                    description = stringResource(R.string.setcat_crossfade_desc),
                                    options = mapOf("true" to stringResource(R.string.label_enabled), "false" to stringResource(R.string.label_disabled)),
                                    selectedKey = if (uiState.isCrossfadeEnabled) "true" else "false",
                                    onSelectionChanged = { settingsViewModel.setCrossfadeEnabled(it.toBoolean()) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_align_justify_space_even_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_crossfade", highlightKey)
                                )
                                if (uiState.isCrossfadeEnabled) {
                                    SliderSettingsItem(
                                        label = stringResource(R.string.setcat_crossfade_duration),
                                        value = uiState.crossfadeDuration.toFloat(),
                                        valueRange = 1000f..12000f,
                                        steps = 10,
                                        onValueChange = {
                                            val snappedMs = ((it / 1000f).roundToInt() * 1000).coerceIn(1000, 12000)
                                            settingsViewModel.setCrossfadeDuration(snappedMs)
                                        },
                                        valueText = { value -> "${(value / 1000f).roundToInt()}s" },
                                        modifier = Modifier.settingHighlight("item_playback_crossfade_duration", highlightKey)
                                    )
                                    SwitchSettingItem(
                                        title = stringResource(R.string.setcat_smart_crossfade_title),
                                        subtitle = stringResource(R.string.setcat_smart_crossfade_subtitle),
                                        checked = uiState.smartCrossfadeEnabled,
                                        onCheckedChange = { settingsViewModel.setSmartCrossfadeEnabled(it) },
                                        leadingIcon = { Icon(painterResource(R.drawable.rounded_align_justify_space_even_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                        modifier = Modifier.settingHighlight("item_playback_smart_crossfade", highlightKey)
                                    )
                                }
                                val playPauseFadeDisabledLabel =
                                    stringResource(R.string.label_disabled)
                                val playPauseFadeResources = LocalResources.current
                                SliderSettingsItem(
                                    label = stringResource(R.string.setcat_play_pause_fade_duration),
                                    value = uiState.playPauseFadeDurationMs.toFloat(),
                                    valueRange = 0f..2000f,
                                    steps = 19,
                                    onValueChange = {
                                        val snappedMs = ((it / 100f).roundToInt() * 100).coerceIn(0, 2000)
                                        settingsViewModel.setPlayPauseFadeDurationMs(snappedMs)
                                    },
                                    valueText = { value ->
                                        val roundedMs = value.roundToInt()
                                        if (roundedMs <= 0) {
                                            playPauseFadeDisabledLabel
                                        } else {
                                            playPauseFadeResources.getString(
                                                R.string.setcat_play_pause_fade_duration_value,
                                                roundedMs
                                            )
                                        }
                                    },
                                    modifier = Modifier.settingHighlight(
                                        "item_playback_play_pause_fade_duration",
                                        highlightKey
                                    )
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .settingHighlight("item_playback_speed", highlightKey)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                ) {
                                    PlaybackSpeedControls(
                                        speed = playbackSpeed,
                                        onSpeedChange = settingsViewModel::setPlaybackSpeed,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_audio_output_mode_title),
                                    description = stringResource(R.string.setcat_audio_output_mode_description),
                                    options = linkedMapOf(
                                        AudioOutputMode.SYSTEM_DEFAULT.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_system_default),
                                        AudioOutputMode.DIRECT.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_direct),
                                        AudioOutputMode.PCM_FLOAT.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_pcm_float),
                                        AudioOutputMode.BIT_PERFECT_USB.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_bit_perfect_usb)
                                    ),
                                    optionDescriptions = mapOf(
                                        AudioOutputMode.SYSTEM_DEFAULT.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_system_default_description),
                                        AudioOutputMode.DIRECT.storageKey to
                                            stringResource(R.string.setcat_audio_output_mode_direct_description),
                                        AudioOutputMode.PCM_FLOAT.storageKey to if (uiState.pcmFloatOutputSupported) {
                                            stringResource(R.string.setcat_audio_output_mode_pcm_float_description)
                                        } else {
                                            stringResource(R.string.setcat_audio_output_mode_pcm_float_unsupported)
                                        },
                                        AudioOutputMode.BIT_PERFECT_USB.storageKey to if (uiState.bitPerfectUsbOutputSupported) {
                                            stringResource(R.string.setcat_audio_output_mode_bit_perfect_usb_description)
                                        } else {
                                            stringResource(R.string.setcat_audio_output_mode_bit_perfect_usb_unsupported)
                                        }
                                    ),
                                    disabledOptionKeys = buildSet {
                                        if (!uiState.pcmFloatOutputSupported) add(AudioOutputMode.PCM_FLOAT.storageKey)
                                        if (!uiState.bitPerfectUsbOutputSupported) {
                                            add(AudioOutputMode.BIT_PERFECT_USB.storageKey)
                                        }
                                    },
                                    selectedKey = uiState.audioOutputMode.storageKey,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setAudioOutputMode(
                                            AudioOutputMode.fromStorageKey(key)
                                        )
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.outline_high_quality_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_audio_output_mode", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_persistent_shuffle_title),
                                    subtitle = stringResource(R.string.setcat_persistent_shuffle_subtitle),
                                    checked = uiState.persistentShuffleEnabled,
                                    onCheckedChange = { settingsViewModel.setPersistentShuffleEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_persistent_shuffle", highlightKey)
                                )
                                SettingsItem(
                                    title = stringResource(R.string.shuffle_mode_title),
                                    subtitle = shuffleModeName(uiState.shuffleMode),
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_playback_shuffle_mode", highlightKey),
                                    onClick = { navController.navigateSafely(Screen.ShuffleModeSettings.route) }
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.shuffle_rule_favor_liked_title),
                                    subtitle = stringResource(R.string.shuffle_rule_favor_liked_subtitle),
                                    checked = uiState.shuffleFavorLiked,
                                    onCheckedChange = { settingsViewModel.setShuffleFavorLiked(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_favorite_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_shuffle_favor_liked", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.shuffle_rule_spread_artists_title),
                                    subtitle = stringResource(R.string.shuffle_rule_spread_artists_subtitle),
                                    checked = uiState.shuffleSpreadArtists,
                                    onCheckedChange = { settingsViewModel.setShuffleSpreadArtists(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_person_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_shuffle_spread_artists", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.search_continuous_playback),
                                    subtitle = stringResource(R.string.search_continuous_playback_description),
                                    checked = uiState.searchContinuousPlayback,
                                    onCheckedChange = { settingsViewModel.setSearchContinuousPlayback(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_search_continuous", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_show_queue_history_title),
                                    subtitle = stringResource(R.string.setcat_show_queue_history_subtitle),
                                    checked = uiState.showQueueHistory,
                                    onCheckedChange = { settingsViewModel.setShowQueueHistory(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_show_queue_history", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_circular_queue_title),
                                    subtitle = stringResource(R.string.settings_circular_queue_subtitle),
                                    checked = uiState.circularQueuePlayback,
                                    onCheckedChange = { settingsViewModel.setCircularQueuePlayback(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_all_inclusive_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_circular_queue", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.settings_keep_playing_title),
                                    subtitle = stringResource(R.string.settings_keep_playing_subtitle),
                                    checked = uiState.keepPlayingSimilarSongs,
                                    onCheckedChange = { settingsViewModel.setKeepPlayingSimilarSongs(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_playback_keep_playing_similar", highlightKey)
                                )
                            }

                        }
                        SettingsCategory.BEHAVIOR -> {
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_folders)
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_folder_back_gesture_title),
                                    subtitle = stringResource(R.string.setcat_folder_back_gesture_subtitle),
                                    checked = uiState.folderBackGestureNavigation,
                                    onCheckedChange = { settingsViewModel.setFolderBackGestureNavigation(it) },
                                    leadingIcon = {
                                        Icon(
                                            painterResource(R.drawable.rounded_touch_app_24),
                                            null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    modifier = Modifier.settingHighlight("item_behavior_folder_back_gesture", highlightKey)
                                )
                            }
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_player_gestures)
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_tap_bg_closes_title),
                                    subtitle = stringResource(R.string.setcat_tap_bg_closes_subtitle),
                                    checked = uiState.tapBackgroundClosesPlayer,
                                    onCheckedChange = { settingsViewModel.setTapBackgroundClosesPlayer(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_touch_app_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_tap_bg_closes", highlightKey)
                                )
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_mini_player_swipe_to_skip_title),
                                    subtitle = stringResource(R.string.setcat_mini_player_swipe_to_skip_subtitle),
                                    checked = uiState.miniPlayerSwipeToSkip,
                                    onCheckedChange = { settingsViewModel.setMiniPlayerSwipeToSkip(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_skip_next_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_mini_swipe_skip", highlightKey)
                                )
                            }
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_song_lists)
                            ) {
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_swipe_to_queue_title),
                                    description = stringResource(R.string.setcat_swipe_to_queue_description),
                                    options = linkedMapOf(
                                        SwipeToQueueAction.ADD_TO_QUEUE.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_add),
                                        SwipeToQueueAction.PLAY_NEXT.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_next),
                                        SwipeToQueueAction.OFF.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_off)
                                    ),
                                    optionDescriptions = mapOf(
                                        SwipeToQueueAction.ADD_TO_QUEUE.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_add_description),
                                        SwipeToQueueAction.PLAY_NEXT.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_next_description),
                                        SwipeToQueueAction.OFF.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_off_description)
                                    ),
                                    selectedKey = uiState.swipeToQueueAction.storageKey,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setSwipeToQueueAction(
                                            SwipeToQueueAction.fromStorageKey(key)
                                        )
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_swipe_to_queue", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_song_tap_action_title),
                                    description = stringResource(R.string.setcat_song_tap_action_description),
                                    options = linkedMapOf(
                                        SongTapAction.PLAY_NOW.storageKey to
                                            stringResource(R.string.setcat_song_tap_action_play_now),
                                        SongTapAction.PLAY_NEXT.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_next),
                                        SongTapAction.ADD_TO_QUEUE.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_add),
                                        SongTapAction.ASK.storageKey to
                                            stringResource(R.string.setcat_song_tap_action_ask)
                                    ),
                                    optionDescriptions = mapOf(
                                        SongTapAction.PLAY_NOW.storageKey to
                                            stringResource(R.string.setcat_song_tap_action_play_now_description),
                                        SongTapAction.PLAY_NEXT.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_next_description),
                                        SongTapAction.ADD_TO_QUEUE.storageKey to
                                            stringResource(R.string.setcat_swipe_to_queue_add_description),
                                        SongTapAction.ASK.storageKey to
                                            stringResource(R.string.setcat_song_tap_action_ask_description)
                                    ),
                                    selectedKey = uiState.songTapAction.storageKey,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setSongTapAction(
                                            SongTapAction.fromStorageKey(key)
                                        )
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_touch_app_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_song_tap_action", highlightKey)
                                )
                            }
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_playback_behavior)
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_autoplay_on_skip_title),
                                    subtitle = stringResource(R.string.setcat_autoplay_on_skip_subtitle),
                                    checked = uiState.autoplayOnSkip,
                                    onCheckedChange = { settingsViewModel.setAutoplayOnSkip(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_play_arrow_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_autoplay_skip", highlightKey)
                                )
                                ThemeSelectorItem(
                                    label = stringResource(R.string.setcat_previous_button_title),
                                    description = stringResource(R.string.setcat_previous_button_description),
                                    options = linkedMapOf(
                                        PreviousButtonBehavior.RESTART_TRACK.storageKey to
                                            stringResource(R.string.setcat_previous_button_restart_track),
                                        PreviousButtonBehavior.PREVIOUS_TRACK.storageKey to
                                            stringResource(R.string.setcat_previous_button_previous_track)
                                    ),
                                    optionDescriptions = mapOf(
                                        PreviousButtonBehavior.RESTART_TRACK.storageKey to
                                            stringResource(R.string.setcat_previous_button_restart_track_description),
                                        PreviousButtonBehavior.PREVIOUS_TRACK.storageKey to
                                            stringResource(R.string.setcat_previous_button_previous_track_description)
                                    ),
                                    selectedKey = uiState.previousButtonBehavior.storageKey,
                                    onSelectionChanged = { key ->
                                        settingsViewModel.setPreviousButtonBehavior(
                                            PreviousButtonBehavior.fromStorageKey(key)
                                        )
                                    },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_skip_previous_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_previous_button", highlightKey)
                                )
                            }
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_haptics),
                                addBottomSpace = false
                            ) {
                                SwitchSettingItem(
                                    title = stringResource(R.string.setcat_haptic_feedback_title),
                                    subtitle = stringResource(R.string.setcat_haptic_feedback_subtitle),
                                    checked = uiState.hapticsEnabled,
                                    onCheckedChange = { settingsViewModel.setHapticsEnabled(it) },
                                    leadingIcon = { Icon(painterResource(R.drawable.rounded_touch_app_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    modifier = Modifier.settingHighlight("item_behavior_haptics", highlightKey)
                                )
                            }
                        }
                        SettingsCategory.BACKUP_RESTORE -> {
                            if (!uiState.backupInfoDismissed) {
                                BackupInfoNoticeCard(
                                    onDismiss = { settingsViewModel.setBackupInfoDismissed(true) }
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_create_backup)) {
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_export_backup_title),
                                    subtitle = stringResource(
                                        R.string.setcat_export_backup_subtitle,
                                        buildBackupSelectionSummary(context, exportSections)
                                    ),
                                    icon = {
                                        Icon(
                                            painter = painterResource(R.drawable.outline_save_24),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    primaryActionLabel = stringResource(R.string.setcat_select_export),
                                    onPrimaryAction = { showExportDataDialog = true },
                                    enabled = !uiState.isDataTransferInProgress,
                                    modifier = Modifier.settingHighlight("item_backup_export", highlightKey)
                                )
                            }

                            SettingsSubsection(
                                title = stringResource(R.string.setcat_restore_backup_section),
                                addBottomSpace = false
                            ) {
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_import_backup_title),
                                    subtitle = stringResource(R.string.setcat_import_backup_subtitle),
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Restore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    primaryActionLabel = stringResource(R.string.setcat_select_restore),
                                    onPrimaryAction = { showImportFlow = true },
                                    enabled = !uiState.isDataTransferInProgress,
                                    modifier = Modifier.settingHighlight("item_backup_import", highlightKey)
                                )
                            }
                        }
                        SettingsCategory.DEVELOPER -> {
                            SettingsSubsection(title = stringResource(R.string.setcat_experiments)) {
                                SettingsItem(
                                    title = stringResource(R.string.setcat_experimental_title),
                                    subtitle = stringResource(R.string.setcat_experimental_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.cd_open), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { navController.navigateSafely(Screen.Experimental.createRoute()) }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.setcat_test_setup_title),
                                    subtitle = stringResource(R.string.setcat_test_setup_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.tertiary) },
                                    modifier = Modifier.settingHighlight("item_developer_test_setup", highlightKey),
                                    onClick = {
                                        settingsViewModel.resetSetupFlow()
                                    }
                                )
                            }

                            SettingsSubsection(title = stringResource(R.string.setcat_maintenance)) {
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_force_daily_mix_title),
                                    subtitle = stringResource(R.string.setcat_force_daily_mix_subtitle),
                                    icon = { Icon(painterResource(R.drawable.rounded_instant_mix_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.setcat_regenerate_daily_mix_action),
                                    onPrimaryAction = { showRegenerateDailyMixDialog = true },
                                    modifier = Modifier.settingHighlight("item_developer_daily_mix", highlightKey)
                                )
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_force_stats_title),
                                    subtitle = stringResource(R.string.setcat_force_stats_subtitle),
                                    icon = { Icon(painterResource(R.drawable.rounded_monitoring_24), null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = stringResource(R.string.setcat_regenerate_stats_action),
                                    onPrimaryAction = { showRegenerateStatsDialog = true },
                                    modifier = Modifier.settingHighlight("item_developer_stats_regen", highlightKey)
                                )
                                ActionSettingsItem(
                                    title = stringResource(R.string.setcat_force_palette_title),
                                    subtitle = if (paletteRegenerateTargets.isEmpty()) {
                                        stringResource(R.string.setcat_force_palette_empty)
                                    } else {
                                        stringResource(R.string.setcat_force_palette_subtitle)
                                    },
                                    icon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
                                    primaryActionLabel = if (isPaletteBulkRegenerateRunning) stringResource(R.string.setcat_regenerating) else stringResource(R.string.setcat_regenerate_all),
                                    onPrimaryAction = { showRegenerateAllPalettesDialog = true },
                                    secondaryActionLabel = stringResource(R.string.setcat_choose_song),
                                    onSecondaryAction = { showPaletteRegenerateSheet = true },
                                    enabled = paletteRegenerateTargets.isNotEmpty() && !isAnyPaletteRegenerateRunning,
                                    modifier = Modifier.settingHighlight("item_developer_palette_regen", highlightKey)
                                )
                            }

                            SettingsSubsection(
                                title = stringResource(R.string.setcat_diagnostics),
                                addBottomSpace = false
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.setcat_trigger_crash_title),
                                    subtitle = stringResource(R.string.setcat_trigger_crash_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
                                    modifier = Modifier.settingHighlight("item_developer_test_crash", highlightKey),
                                    onClick = { settingsViewModel.triggerTestCrash() }
                                )
                            }
                        }
                        SettingsCategory.ABOUT -> {
                            SettingsSubsection(
                                title = stringResource(R.string.setcat_application),
                                addBottomSpace = false
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.setcat_about_pixelplayer_title),
                                    subtitle = stringResource(R.string.setcat_about_pixelplayer_subtitle),
                                    leadingIcon = { Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_about_app", highlightKey),
                                    onClick = { navController.navigateSafely("about") }
                                )
                                SettingsItem(
                                    title = stringResource(R.string.updates_check_row_title),
                                    subtitle = stringResource(R.string.updates_settings_subtitle),
                                    leadingIcon = { Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.secondary) },
                                    trailingIcon = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.settingHighlight("item_updates", highlightKey),
                                    onClick = { navController.navigateSafely(Screen.Updates.route) }
                                )
                            }
                        }
                        SettingsCategory.EQUALIZER -> {
                        }
                        SettingsCategory.DEVICE_CAPABILITIES -> {
                        }

                    }
               }
            }

            item {
                Spacer(Modifier.height(1.dp))
            }
        }

        CollapsibleCommonTopBar(
            collapseFraction = collapseFraction,
            headerHeight = currentTopBarHeightDp,
            onBackClick = onBackClick,
            title = categoryTitle,
            maxLines = titleMaxLines
        )

        var isTransitioning by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(com.pixel.player.presentation.navigation.SCREEN_OPEN_DURATION.toLong())
            isTransitioning = false
        }
        
        if (isTransitioning) {
            Box(modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                   awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                }
            )
        }
    }

    BackupTransferProgressDialogHost(progress = dataTransferProgress)

    if (showPaletteRegenerateSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                if (!isAnyPaletteRegenerateRunning) {
                    showPaletteRegenerateSheet = false
                    paletteSongSearchQuery = ""
                }
            },
            sheetState = paletteRegenerateSheetState
        ) {
            PaletteRegenerateSongSheetContent(
                songs = filteredPaletteSongs,
                isRunning = isPaletteRegenerateRunning,
                searchQuery = paletteSongSearchQuery,
                onSearchQueryChange = { paletteSongSearchQuery = it },
                onClearSearch = { paletteSongSearchQuery = "" },
                onSongClick = { song ->
                    if (isAnyPaletteRegenerateRunning) return@PaletteRegenerateSongSheetContent
                    isPaletteRegenerateRunning = true
                    coroutineScope.launch {
                        val success = playerViewModel.forceRegenerateAlbumPaletteForSong(song)
                        isPaletteRegenerateRunning = false
                        if (success) {
                            showPaletteRegenerateSheet = false
                            paletteSongSearchQuery = ""
                            Toast.makeText(
                                context,
                                context.getString(R.string.dialog_palette_regenerated, song.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                context.getString(R.string.dialog_palette_regenerate_failed, song.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            )
        }
    }

    if (showRegenerateAllPalettesDialog) {
        AlertDialog(
            icon = {
                Icon(
                    Icons.Outlined.Style,
                    null,
                    tint = if (isPaletteBulkRegenerateRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            },
            title = {
                Text(
                    if (isPaletteBulkRegenerateRunning) {
                        stringResource(R.string.dialog_regenerating_palettes_title)
                    } else {
                        stringResource(R.string.dialog_regenerate_palettes_title)
                    }
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (isPaletteBulkRegenerateRunning) {
                            stringResource(R.string.dialog_regenerate_palettes_progress_body, paletteBulkTotalCount)
                        } else {
                            stringResource(R.string.dialog_regenerate_palettes_confirm_body, paletteRegenerateTargets.size)
                        }
                    )

                    if (isPaletteBulkRegenerateRunning) {
                        val progress = if (paletteBulkTotalCount > 0) {
                            paletteBulkCompletedCount.toFloat() / paletteBulkTotalCount.toFloat()
                        } else {
                            0f
                        }

                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(50)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )

                        Text(
                            text = stringResource(R.string.dialog_palette_progress_format, paletteBulkCompletedCount, paletteBulkTotalCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            onDismissRequest = {
                if (!isPaletteBulkRegenerateRunning) {
                    showRegenerateAllPalettesDialog = false
                }
            },
            confirmButton = {
                if (isPaletteBulkRegenerateRunning) {
                    TextButton(
                        onClick = {},
                        enabled = false
                    ) {
                        Text(stringResource(R.string.working_ellipsis), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    TextButton(
                        onClick = {
                            isPaletteBulkRegenerateRunning = true
                            paletteBulkCompletedCount = 0
                            paletteBulkTotalCount = paletteRegenerateTargets.size

                            coroutineScope.launch {
                                var successCount = 0
                                paletteRegenerateTargets.forEachIndexed { index, song ->
                                    if (playerViewModel.forceRegenerateAlbumPaletteForSong(song)) {
                                        successCount++
                                    }
                                    paletteBulkCompletedCount = index + 1
                                }

                                isPaletteBulkRegenerateRunning = false
                                showRegenerateAllPalettesDialog = false

                                val totalCount = paletteRegenerateTargets.size
                                Toast.makeText(
                                    context,
                                    if (successCount == totalCount) {
                                        context.getString(R.string.toast_regenerated_palettes_all, successCount)
                                    } else {
                                        context.getString(R.string.toast_regenerated_palettes_partial, successCount, totalCount)
                                    },
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    ) {
                        Text(stringResource(R.string.dialog_regenerate))
                    }
                }
            },
            dismissButton = {
                if (!isPaletteBulkRegenerateRunning) {
                    TextButton(
                        onClick = { showRegenerateAllPalettesDialog = false }
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        )
    }

    
    if (showRebuildDatabaseWarning) {
        AlertDialog(
            icon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.dialog_rebuild_database_title)) },
            text = { Text(stringResource(R.string.dialog_rebuild_database_message)) },
            onDismissRequest = { showRebuildDatabaseWarning = false },
            confirmButton = { 
                TextButton(
                    onClick = { 
                        showRebuildDatabaseWarning = false
                        refreshRequested = true
                        syncRequestObservedRunning = false
                        syncIndicatorLabel = context.getString(R.string.sync_indicator_rebuilding)
                        Toast.makeText(context, context.getString(R.string.toast_rebuilding_database), Toast.LENGTH_SHORT).show()
                        settingsViewModel.rebuildDatabase() 
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { 
                    Text(stringResource(R.string.rebuild)) 
                } 
            },
            dismissButton = { TextButton(onClick = { showRebuildDatabaseWarning = false }) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showRegenerateDailyMixDialog) {
        AlertDialog(
            icon = { Icon(painterResource(R.drawable.rounded_instant_mix_24), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.dialog_regenerate_daily_mix_title)) },
            text = { Text(stringResource(R.string.dialog_regenerate_daily_mix_body)) },
            onDismissRequest = { showRegenerateDailyMixDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRegenerateDailyMixDialog = false
                        playerViewModel.forceUpdateDailyMix()
                        Toast.makeText(context, context.getString(R.string.toast_daily_mix_regeneration_started), Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(stringResource(R.string.dialog_regenerate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { showRegenerateDailyMixDialog = false }) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showRegenerateStatsDialog) {
        val resolvedStatsViewModel = statsViewModel
            ?: hiltViewModel<com.pixel.player.presentation.viewmodel.StatsViewModel>()
        AlertDialog(
            icon = { Icon(painterResource(R.drawable.rounded_monitoring_24), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.dialog_regenerate_stats_title)) },
            text = { Text(stringResource(R.string.dialog_regenerate_stats_body)) },
            onDismissRequest = { showRegenerateStatsDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRegenerateStatsDialog = false
                        resolvedStatsViewModel.forceRegenerateStats()
                        Toast.makeText(context, context.getString(R.string.toast_stats_regeneration_started), Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text(stringResource(R.string.dialog_regenerate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { showRegenerateStatsDialog = false }) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        )
    }

    if (showExportDataDialog) {
        BackupSectionSelectionDialog(
            operation = BackupOperationType.EXPORT,
            title = stringResource(R.string.setcat_export_backup_title),
            supportingText = stringResource(R.string.backup_dialog_supporting_export),
            selectedSections = exportSections,
            confirmLabel = stringResource(R.string.backup_confirm_export_pxpl),
            inProgress = uiState.isDataTransferInProgress,
            onDismiss = { showExportDataDialog = false },
            onSelectionChanged = { exportSections = it },
            onConfirm = {
                showExportDataDialog = false
                showExportEncryptionDialog = true
            }
        )
    }

    if (showExportEncryptionDialog) {
        BackupEncryptionDialog(
            onDismiss = { showExportEncryptionDialog = false },
            onConfirm = { passphrase ->
                showExportEncryptionDialog = false
                settingsViewModel.prepareExport(exportSections, passphrase)
                val fileName = context.getString(R.string.backup_file_name_format, System.currentTimeMillis())
                exportLauncher.launch(fileName)
            }
        )
    }

    if (uiState.isBackupPasswordLost) {
        BackupEncryptionDialog(
            onDismiss = settingsViewModel::cancelPausedExport,
            onConfirm = { password -> password?.let(settingsViewModel::resumeExport) },
            isPasswordRequired = true
        )
    }

    val pendingEncryptedUri = uiState.pendingEncryptedBackupUri
    if (pendingEncryptedUri != null) {
        BackupPasswordPromptDialog(
            wrongPassword = uiState.wrongBackupPassword,
            isInspecting = uiState.isInspectingBackup,
            onDismiss = { settingsViewModel.dismissEncryptedBackupPrompt() },
            onConfirm = { password ->
                settingsViewModel.inspectBackupFile(Uri.parse(pendingEncryptedUri), password)
            }
        )
    }

    if (showImportFlow) {
        val restorePlan = uiState.restorePlan
        if (restorePlan != null) {
            ImportModuleSelectionDialog(
                plan = restorePlan,
                inProgress = uiState.isDataTransferInProgress,
                onDismiss = {
                    showImportFlow = false
                    settingsViewModel.clearRestorePlan()
                },
                onBack = settingsViewModel::clearRestorePlan,
                onSelectionChanged = { settingsViewModel.updateRestorePlanSelection(it) },
                onConfirm = {
                    settingsViewModel.restoreFromPlan()
                    showImportFlow = false
                }
            )
        } else {
            ImportFileSelectionDialog(
                backupHistory = uiState.backupHistory,
                isInspecting = uiState.isInspectingBackup,
                onDismiss = {
                    showImportFlow = false
                    settingsViewModel.clearRestorePlan()
                },
                onBrowseFile = { importFilePicker.launch(arrayOf("*/*")) },
                onHistoryItemSelected = { entry -> settingsViewModel.inspectBackupFile(entry.uri.toUri()) },
                onRemoveHistoryEntry = { settingsViewModel.removeBackupHistoryEntry(it) }
            )
        }
    }
}

private val BackupSectionsSaver = listSaver<Set<BackupSection>, String>(
    save = { sections -> sections.map { it.key } },
    restore = { keys -> keys.mapNotNullTo(LinkedHashSet(), BackupSection::fromKey) }
)

private fun buildBackupSelectionSummary(context: Context, selected: Set<BackupSection>): String {
    if (selected.isEmpty()) return context.getString(R.string.backup_summary_none)
    val total = BackupSection.entries.size
    return if (selected.size == total) {
        context.getString(R.string.backup_summary_all)
    } else {
        context.getString(R.string.backup_summary_partial, selected.size, total)
    }
}

private fun backupSectionIconRes(section: BackupSection): Int {
    return section.iconRes
}

@Composable
private fun BackupInfoNoticeCard(
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                painter = painterResource(R.drawable.rounded_upload_file_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.backup_how_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.backup_how_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.rounded_close_24),
                    contentDescription = stringResource(R.string.cd_close_notice),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupSectionSelectionDialog(
    operation: BackupOperationType,
    title: String,
    supportingText: String,
    selectedSections: Set<BackupSection>,
    confirmLabel: String,
    inProgress: Boolean,
    onDismiss: () -> Unit,
    onSelectionChanged: (Set<BackupSection>) -> Unit,
    onConfirm: () -> Unit
) {
    val listState = rememberLazyListState()
    val selectedCount = selectedSections.size
    val totalCount = BackupSection.entries.size
    val transitionState = remember { MutableTransitionState(false) }
    var shouldShowDialog by remember { mutableStateOf(true) }
    var onDialogHiddenAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    transitionState.targetState = shouldShowDialog

    fun closeDialog(afterClose: () -> Unit) {
        if (!shouldShowDialog) return
        onDialogHiddenAction = afterClose
        shouldShowDialog = false
    }

    LaunchedEffect(transitionState.currentState, transitionState.targetState) {
        if (!transitionState.currentState && !transitionState.targetState) {
            onDialogHiddenAction?.let { action ->
                onDialogHiddenAction = null
                action()
            }
        }
    }

    if (transitionState.currentState || transitionState.targetState) {
        Dialog(
            onDismissRequest = { closeDialog(onDismiss) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "backup_section_dialog"
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            CenterAlignedTopAppBar(
                                title = {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 24.sp,
                                            textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                                        ),
                                        fontFamily = RoundedSans,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                navigationIcon = {
                                    FilledIconButton(
                                        modifier = Modifier.padding(start = 6.dp),
                                        onClick = { closeDialog(onDismiss) },
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_close)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                        },
                        bottomBar = {
                            BottomAppBar(
                                windowInsets = WindowInsets.navigationBars,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Absolute.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledIconButton(
                                            onClick = { onSelectionChanged(BackupSection.entries.toSet()) },
                                            enabled = !inProgress,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.round_select_all_24),
                                                contentDescription = stringResource(R.string.cd_select_all)
                                            )
                                        }
                                        FilledIconButton(
                                            onClick = { onSelectionChanged(emptySet()) },
                                            enabled = !inProgress,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.baseline_deselect_24),
                                                contentDescription = stringResource(R.string.cd_clear_selection)
                                            )
                                        }
                                    }

                                    BackupDialogActionButton(
                                        onClick = { closeDialog(onConfirm) },
                                        enabled = selectedCount > 0,
                                        isWorking = inProgress,
                                        modifier = Modifier.padding(end = 6.dp),
                                        containerColor = if (operation == BackupOperationType.EXPORT) {
                                            MaterialTheme.colorScheme.tertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                        contentColor = if (operation == BackupOperationType.EXPORT) {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    ) {
                                        if (inProgress) {
                                            LoadingIndicator(modifier = Modifier.height(20.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (operation == BackupOperationType.EXPORT) stringResource(R.string.backup_exporting) else stringResource(R.string.backup_importing),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        } else {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    painter = painterResource(
                                                        if (operation == BackupOperationType.EXPORT) {
                                                            R.drawable.outline_save_24
                                                        } else {
                                                            R.drawable.rounded_upload_file_24
                                                        }
                                                    ),
                                                    contentDescription = confirmLabel
                                                )

                                                Text(
                                                    text = if (operation == BackupOperationType.EXPORT) {
                                                        stringResource(R.string.setcat_export_backup_title)
                                                    } else {
                                                        stringResource(R.string.setcat_import_backup_title)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .padding(innerPadding)
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = supportingText,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = stringResource(R.string.backup_sections_selected_format, selectedCount, totalCount),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (inProgress) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            LoadingIndicator(modifier = Modifier.height(24.dp))
                                            Text(
                                                text = stringResource(R.string.backup_transfer_in_progress),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(BackupSection.entries, key = { it.key }, contentType = { "backup_section" }) { section ->
                                    val isSelected = section in selectedSections
                                    BackupSectionSelectableCard(
                                        section = section,
                                        selected = isSelected,
                                        enabled = !inProgress,
                                        onToggle = {
                                            onSelectionChanged(
                                                if (isSelected) selectedSections - section else selectedSections + section
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun BackupSectionSelectableCard(
    section: BackupSection,
    selected: Boolean,
    enabled: Boolean,
    detail: ModuleRestoreDetail? = null,
    onToggle: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
        } else {
            Color.Transparent
        },
        label = "backup_section_border"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 2.5.dp else 1.dp,
        label = "backup_section_border_width"
    )
    val iconContainerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "backup_section_icon_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "backup_section_icon_tint"
    )

    Surface(
        onClick = onToggle,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(width = borderWidth, color = borderColor),
        tonalElevation = if (selected) 2.dp else 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = iconContainerColor,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(backupSectionIconRes(section)),
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(section.labelRes),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = RoundedSans
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(section.descriptionRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detail != null && detail.entryCount > 0) {
                        Text(
                            text = stringResource(R.string.backup_entries_will_replace, detail.entryCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                Switch(
                    checked = selected,
                    onCheckedChange = { onToggle() },
                    enabled = enabled,
                    thumbContent = {
                        AnimatedContent(
                            targetState = selected,
                            transitionSpec = { fadeIn(tween(100)) togetherWith fadeOut(tween(100)) },
                            label = "switch_thumb_icon"
                        ) { isSelected ->
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize)
                            )
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        checkedIconColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        uncheckedIconColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }
        }
    }
}

private const val BackupTransferDialogMinimumVisibilityMs = 1500L

@Composable
private fun BackupTransferProgressDialogHost(progress: BackupTransferProgressUpdate?) {
    var visibleProgress by remember { mutableStateOf<BackupTransferProgressUpdate?>(null) }
    var visibleSinceMs by remember { mutableStateOf(0L) }
    var isHoldingForMinimumTime by remember { mutableStateOf(false) }

    LaunchedEffect(progress) {
        if (progress != null) {
            if (visibleProgress == null || isHoldingForMinimumTime) {
                visibleSinceMs = SystemClock.elapsedRealtime()
            }
            isHoldingForMinimumTime = false
            visibleProgress = progress
            return@LaunchedEffect
        }

        val currentVisibleProgress = visibleProgress ?: return@LaunchedEffect
        isHoldingForMinimumTime = true
        val elapsed = SystemClock.elapsedRealtime() - visibleSinceMs
        val remaining = BackupTransferDialogMinimumVisibilityMs - elapsed
        if (remaining > 0) {
            delay(remaining)
        }
        if (visibleProgress == currentVisibleProgress) {
            visibleProgress = null
            visibleSinceMs = 0L
        }
        isHoldingForMinimumTime = false
    }

    visibleProgress?.let { currentProgress ->
        BackupTransferProgressDialog(progress = currentProgress)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupTransferProgressDialog(progress: BackupTransferProgressUpdate) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300),
        label = "BackupTransferProgress"
    )
    val progressPercent = (animatedProgress * 100f).roundToInt().coerceIn(0, 100)
    val statusText = when (progress.operation) {
        BackupOperationType.EXPORT -> stringResource(R.string.backup_exporting)
        else -> stringResource(R.string.backup_importing)
    }
    val stepText = stringResource(
        R.string.backup_step_format,
        progress.step.coerceAtLeast(1),
        progress.totalSteps
    )

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (progress.operation == BackupOperationType.EXPORT) {
                        stringResource(R.string.backup_dialog_creating)
                    } else {
                        stringResource(R.string.backup_dialog_restoring)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )

                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator(
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.84f),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.presentation_batch_f_percent, progressPercent),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = MaterialTheme.typography.labelLarge.fontSize * 1.4f
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }

                LinearWavyProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )

                Text(
                    text = progress.title.asString(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.presentation_batch_f_status_bullet_step, statusText, stepText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                AnimatedContent(
                    targetState = progress.detail.asString(),
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "BackupStepDetail"
                ) { animatedDetail ->
                    Text(
                        text = animatedDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                progress.section?.let { section ->
                    Text(
                        text = stringResource(section.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportFileSelectionDialog(
    backupHistory: ImmutableList<BackupHistoryEntry>,
    isInspecting: Boolean,
    onDismiss: () -> Unit,
    onBrowseFile: () -> Unit,
    onHistoryItemSelected: (BackupHistoryEntry) -> Unit,
    onRemoveHistoryEntry: (BackupHistoryEntry) -> Unit
) {
    val context = LocalContext.current
    val transitionState = remember { MutableTransitionState(false) }
    var shouldShowDialog by remember { mutableStateOf(true) }
    var onDialogHiddenAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    transitionState.targetState = shouldShowDialog

    fun closeDialog(afterClose: () -> Unit) {
        if (!shouldShowDialog) return
        onDialogHiddenAction = afterClose
        shouldShowDialog = false
    }

    LaunchedEffect(transitionState.currentState, transitionState.targetState) {
        if (!transitionState.currentState && !transitionState.targetState) {
            onDialogHiddenAction?.let { action ->
                onDialogHiddenAction = null
                action()
            }
        }
    }

    if (transitionState.currentState || transitionState.targetState) {
        Dialog(
            onDismissRequest = { closeDialog(onDismiss) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "import_file_selection_dialog"
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentWindowInsets = WindowInsets.systemBars,
                        topBar = {
                            CenterAlignedTopAppBar(
                                title = {
                                    Text(
                                        text = stringResource(R.string.import_backup_toolbar_title),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 24.sp,
                                            textGeometricTransform = TextGeometricTransform(scaleX = 1.2f),
                                        ),
                                        fontFamily = RoundedSans,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                navigationIcon = {
                                    FilledIconButton(
                                        modifier = Modifier.padding(start = 6.dp),
                                        onClick = { closeDialog(onDismiss) },
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_close)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                        },
                        bottomBar = {
                            BottomAppBar(
                                windowInsets = WindowInsets.navigationBars,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BackupDialogActionButton(
                                        onClick = onBrowseFile,
                                        enabled = true,
                                        isWorking = isInspecting
                                    ) {
                                        if (isInspecting) {
                                            LoadingIndicator(modifier = Modifier.height(20.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.import_inspecting),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.rounded_upload_file_24),
                                                contentDescription = null
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.import_browse_file),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .padding(innerPadding)
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.import_backup_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (backupHistory.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.import_recent_backups),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (backupHistory.isEmpty()) {
                                    item {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            shape = RoundedCornerShape(18.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(24.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Restore,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(36.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                                )
                                                Text(
                                                    text = stringResource(R.string.import_no_recent_title),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = stringResource(R.string.import_no_recent_subtitle),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    items(backupHistory, key = { it.uri }, contentType = { "backup_history_card" }) { entry ->
                                        BackupHistoryCard(
                                            entry = entry,
                                            context = context,
                                            enabled = !isInspecting,
                                            onSelect = { onHistoryItemSelected(entry) },
                                            onRemove = { onRemoveHistoryEntry(entry) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val BackupHistoryDateFormatters =
    java.util.concurrent.ConcurrentHashMap<java.util.Locale, java.time.format.DateTimeFormatter>()

@Composable
private fun BackupHistoryCard(
    entry: BackupHistoryEntry,
    context: Context,
    enabled: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) {
    val unknownShort = stringResource(R.string.presentation_batch_f_unknown_short)
    val dateText = remember(entry.createdAt) {
        val locale = java.util.Locale.getDefault()
        val formatter = BackupHistoryDateFormatters.computeIfAbsent(locale) {
            java.time.format.DateTimeFormatter
            .ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT)
            .withLocale(it)
        }
        java.time.Instant.ofEpochMilli(entry.createdAt)
            .atZone(java.time.ZoneId.systemDefault())
            .format(formatter)
    }
    val sizeText = remember(entry.sizeBytes) {
        if (entry.sizeBytes > 0) Formatter.formatShortFileSize(context, entry.sizeBytes) else ""
    }
    val moduleCount = entry.modules.size

    Surface(
        onClick = onSelect,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.rounded_upload_file_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = RoundedSans
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = dateText +
                            if (sizeText.isNotEmpty()) {
                                stringResource(R.string.presentation_batch_f_dot_space_suffix, sizeText)
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onRemove,
                    enabled = enabled,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.cd_remove_from_history),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.backup_history_modules_line,
                        moduleCount,
                        entry.appVersion.ifEmpty { unknownShort },
                        entry.schemaVersion
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
        }
    }
}


@Composable
private fun ImportModuleSelectionDialog(
    plan: RestorePlan,
    inProgress: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onSelectionChanged: (Set<BackupSection>) -> Unit,
    onConfirm: () -> Unit
) {
    BackupModuleSelectionDialog(
        plan = plan,
        inProgress = inProgress,
        onDismiss = onDismiss,
        onBack = onBack,
        onSelectionChanged = onSelectionChanged,
        onConfirm = onConfirm
    )
}
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaletteRegenerateSongSheetContent(
    songs: ImmutableList<Song>,
    isRunning: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSongClick: (Song) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.palette_force_regenerate_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.palette_force_regenerate_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !isRunning,
            placeholder = { Text(stringResource(R.string.search_songs_by_title_artist_album)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(
                        onClick = onClearSearch,
                        enabled = !isRunning
                    ) {
                        Icon(Icons.Outlined.ClearAll, contentDescription = stringResource(R.string.cd_clear_search))
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        )

        if (isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.palette_regenerating_progress),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (songs.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.search_no_songs_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(songs, key = { it.id }, contentType = { "song_item" }) { song ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isRunning) { onSongClick(song) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.displayArtist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (song.album.isNotBlank()) {
                                Text(
                                    text = song.album,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Optional-encryption step shown between section selection and the actual
 * export. Confirms with `null` for a plain backup or the passphrase when the
 * user enables encryption. With [isPasswordRequired] it asks again for the password of an
 * encrypted backup that lost it.
 */
@Composable
private fun BackupEncryptionDialog(
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
    isPasswordRequired: Boolean = false
) {
    // Survives a restart of the activity, unlike the passwords: they mustn't get into saved state,
    // and an encrypted backup mustn't silently become a plain one.
    var encryptEnabled by rememberSaveable { mutableStateOf(isPasswordRequired) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    val passwordTooShort = encryptEnabled && password.isNotEmpty() && password.length < 4
    val passwordsMismatch = encryptEnabled && confirmPassword.isNotEmpty() && password != confirmPassword
    val canConfirm = !encryptEnabled || (password.length >= 4 && password == confirmPassword)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_encrypt_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            if (isPasswordRequired) R.string.backup_password_lost else R.string.backup_encrypt_subtitle
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isPasswordRequired) {
                        Switch(
                            checked = encryptEnabled,
                            onCheckedChange = { encryptEnabled = it }
                        )
                    }
                }
                if (encryptEnabled) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.backup_password_hint)) },
                        singleLine = true,
                        isError = passwordTooShort,
                        supportingText = if (passwordTooShort) {
                            { Text(stringResource(R.string.backup_password_too_short)) }
                        } else null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text(stringResource(R.string.backup_password_confirm_hint)) },
                        singleLine = true,
                        isError = passwordsMismatch,
                        supportingText = if (passwordsMismatch) {
                            { Text(stringResource(R.string.backup_password_mismatch)) }
                        } else null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canConfirm,
                onClick = { onConfirm(if (encryptEnabled) password else null) }
            ) { Text(stringResource(R.string.backup_confirm_export_pxpl), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    )
}

@Composable
private fun SettingsSubsectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsSubsection(
    title: String,
    addBottomSpace: Boolean = true,
    content: @Composable () -> Unit
) {
    SettingsSubsectionHeader(title)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Transparent),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
    }
    if (addBottomSpace) {
        Spacer(modifier = Modifier.height(10.dp))
    }
}
