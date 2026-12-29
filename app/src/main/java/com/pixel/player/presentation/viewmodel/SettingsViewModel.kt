package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.backup.BackupManager
import com.pixel.player.data.backup.format.BackupEncryptedException
import com.pixel.player.data.backup.format.BackupWrongPassphraseException
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.model.AudioOutputMode
import com.pixel.player.data.model.SongMenu
import com.pixel.player.data.preferences.AlbumCardStyle
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.BlurPreferences
import com.pixel.player.data.preferences.CueFoldersPreferences
import com.pixel.player.data.preferences.FolderGrants
import com.pixel.player.data.preferences.CarouselStyle
import com.pixel.player.data.preferences.DEFAULT_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.MiniPlayerProgressStyle
import com.pixel.player.data.preferences.NowPlayingControlsPreferences
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.data.preferences.PlayerToolbarButton
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.data.preferences.LibraryNavigationMode
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.preferences.AutoPlaySource
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.SongTapAction
import com.pixel.player.data.preferences.SwipeToQueueAction
import com.pixel.player.data.preferences.PlayPauseFadeDurations
import com.pixel.player.data.preferences.DEFAULT_LYRICS_BLUR_STRENGTH
import com.pixel.player.data.preferences.DEFAULT_LYRICS_DUET_LAYOUT_ENABLED
import com.pixel.player.data.preferences.DEFAULT_LYRICS_FONT_SIZE_SP
import com.pixel.player.data.preferences.DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS
import com.pixel.player.data.preferences.DEFAULT_SHOW_LYRICS_ON_PLAYER
import com.pixel.player.data.preferences.LyricsWordHighlightStyle
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.data.preferences.InterfaceAppearance
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.AlbumArtCacheManager
import com.pixel.player.utils.FolderArtworkSettingsCoordinator
import com.pixel.player.utils.userText
import com.pixel.player.data.preferences.AlbumArtQuality
import com.pixel.player.data.preferences.AlbumArtColorAccuracy
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.preferences.CollageMotion
import com.pixel.player.data.preferences.CollagePattern
import com.pixel.player.data.preferences.CollageSpacing
import com.pixel.player.data.preferences.FullPlayerLoadingTweaks
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.repository.LyricsRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.data.worker.SyncProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import timber.log.Timber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import com.pixel.player.di.AppScope
import javax.inject.Inject

import com.pixel.player.R
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.data.preferences.LaunchTab
import com.pixel.player.data.model.Song
import com.pixel.player.data.service.player.HiFiCapabilityChecker
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

data class SettingsUiState(
    val appThemeMode: String = AppThemeMode.FOLLOW_SYSTEM,
    val globalNowPlayingThemeEnabled: Boolean = false,
    val themePreset: String = ThemePreset.DEFAULT,
    val interfaceAppearance: InterfaceAppearance = InterfaceAppearance(),
    val blurPreferences: BlurPreferences = BlurPreferences(),
    val playerThemePreference: String = ThemePreference.ALBUM_ART,
    val albumArtPaletteStyle: AlbumArtPaletteStyle = AlbumArtPaletteStyle.default,
    val albumArtColorAccuracy: Int = AlbumArtColorAccuracy.DEFAULT,
    val mockGenresEnabled: Boolean = false,
    val navBarCornerRadius: Int = DEFAULT_NAV_BAR_CORNER_RADIUS,
    val navBarStyle: String = NavBarStyle.DEFAULT,
    val navBarCompactMode: Boolean = false,
    val carouselStyle: String = CarouselStyle.NO_PEEK,
    val libraryNavigationMode: String = LibraryNavigationMode.TAB_ROW,
    val albumCardStyle: AlbumCardStyle = AlbumCardStyle.FADE,
    val launchTab: String = LaunchTab.HOME,
    val keepPlayingInBackground: Boolean = true,
    val keepScreenAwakeWhilePlaying: Boolean = false,
    val resumeOnHeadsetReconnect: Boolean = false,
    val bluetoothAutoPlay: Boolean = false,
    val bluetoothAutoPlaySource: AutoPlaySource = AutoPlaySource.DEFAULT,
    val qsTilePlaySource: AutoPlaySource = AutoPlaySource.DEFAULT,
    val allowAutomationApps: Boolean = false,
    val shuffleFavorLiked: Boolean = false,
    val shuffleSpreadArtists: Boolean = false,
    val showQueueHistory: Boolean = true,
    val isCrossfadeEnabled: Boolean = false,
    val smartCrossfadeEnabled: Boolean = false,
    val audioOutputMode: AudioOutputMode = AudioOutputMode.SYSTEM_DEFAULT,
    val pcmFloatOutputSupported: Boolean = true,
    val bitPerfectUsbOutputSupported: Boolean = false,
    val crossfadeDuration: Int = 2000,
    val playPauseFadeDurations: PlayPauseFadeDurations = PlayPauseFadeDurations(),
    val persistentShuffleEnabled: Boolean = false,
    val shuffleMode: ShuffleMode = ShuffleMode.CURRENT_QUEUE,
    val searchContinuousPlayback: Boolean = false,
    val folderBackGestureNavigation: Boolean = true,
    val lyricsSourcePreference: LyricsSourcePreference = LyricsSourcePreference.EMBEDDED_FIRST,
    val autoScanLrcFiles: Boolean = false,
    val externalLyricsEnabled: Boolean = false,
    val externalArtistImagesEnabled: Boolean = false,
    val appRebrandDialogShown: Boolean = false,
    val fullPlayerLoadingTweaks: FullPlayerLoadingTweaks = FullPlayerLoadingTweaks(),
    val showPlayerFileInfo: Boolean = true,
    val showScrollbar: Boolean = true,
    val useSmoothCorners: Boolean = false,
    val albumArtQuality: AlbumArtQuality = AlbumArtQuality.HIGH,
    val albumArtCacheLimitMb: Int = 200,
    val tapBackgroundClosesPlayer: Boolean = false,
    val miniPlayerSwipeToSkip: Boolean = false,
    val nowPlayingControls: NowPlayingControlsPreferences = NowPlayingControlsPreferences(),
    val autoplayOnSkip: Boolean = true,
    val circularQueuePlayback: Boolean = false,
    val keepPlayingSimilarSongs: Boolean = false,
    val previousButtonBehavior: PreviousButtonBehavior = PreviousButtonBehavior.DEFAULT,
    val chapterSkipEnabled: Boolean = true,
    val swipeToQueueAction: SwipeToQueueAction = SwipeToQueueAction.DEFAULT,
    val songTapAction: SongTapAction = SongTapAction.DEFAULT,
    val songMenu: SongMenu = SongMenu.DEFAULT,
    val hapticsEnabled: Boolean = true,
    val immersiveLyricsEnabled: Boolean = false,
    val immersiveLyricsTimeout: Long = 4000L,
    val useAnimatedLyrics: Boolean = false,
    val animatedLyricsBlurEnabled: Boolean = true,
    val animatedLyricsBlurStrength: Float = DEFAULT_LYRICS_BLUR_STRENGTH,
    val lyricsFontSizeSp: Float = DEFAULT_LYRICS_FONT_SIZE_SP,
    val lyricsWordHighlightStyle: LyricsWordHighlightStyle = LyricsWordHighlightStyle.DEFAULT,
    val lyricsDuetLayoutEnabled: Boolean = DEFAULT_LYRICS_DUET_LAYOUT_ENABLED,
    val showLyricsBackgroundVocals: Boolean = DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS,
    val showLyricsOnPlayer: Boolean = DEFAULT_SHOW_LYRICS_ON_PLAYER,
    val lyricsAlwaysKeepScreenOn: Boolean = false,
    val backupInfoDismissed: Boolean = false,
    val isDataTransferInProgress: Boolean = false,
    val restorePlan: RestorePlan? = null,
    val backupHistory: ImmutableList<BackupHistoryEntry> = persistentListOf(),
    val isInspectingBackup: Boolean = false,
    // Encrypted backup password prompt state
    val pendingEncryptedBackupUri: String? = null,
    val wrongBackupPassword: Boolean = false,
    /** The app was restarted while the user chose the file of an encrypted backup. */
    val isBackupPasswordLost: Boolean = false,
    val collagePattern: CollagePattern = CollagePattern.default,
    val collageAutoRotate: Boolean = false,
    val collageMotion: CollageMotion = CollageMotion.default,
    val collageSpacing: CollageSpacing = CollageSpacing.default,
    val minSongDuration: Int = 10000,
    val minTracksPerAlbum: Int = 1,
    val groupLocalAlbumsByTitle: Boolean = false,
    val minTracksPerArtist: Int = 1,
    val replayGainEnabled: Boolean = false,
    val replayGainUseAlbumGain: Boolean = false,
    val loudnessAnalysisEnabled: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val rhythmHapticsEnabled: Boolean = false
)

/** A user playlist that Bluetooth auto play or the Play music tile can start. */
data class AutoPlayPlaylistOption(val id: String, val name: String)

data class FailedSongInfo(
    val id: String,
    val title: String,
    val artist: String
)

data class LyricsRefreshProgress(
    val totalSongs: Int = 0,
    val currentCount: Int = 0,
    val savedCount: Int = 0,
    val notFoundCount: Int = 0,
    val skippedCount: Int = 0,
    val isComplete: Boolean = false,
    val failedSongs: List<FailedSongInfo> = emptyList()
) {
    val hasProgress: Boolean get() = totalSongs > 0
    val progress: Float get() = if (totalSongs > 0) currentCount.toFloat() / totalSongs else 0f
    val hasFailedSongs: Boolean get() = failedSongs.isNotEmpty()
}

private sealed interface SettingsUiUpdate {
    data class Group1(
        val appRebrandDialogShown: Boolean,
        val appThemeMode: String,
        val playerThemePreference: String,
        val albumArtPaletteStyle: AlbumArtPaletteStyle,
        val albumArtColorAccuracy: Int,
        val mockGenresEnabled: Boolean,
        val navBarCornerRadius: Int,
        val navBarStyle: String,
        val navBarCompactMode: Boolean,
        val libraryNavigationMode: String,
        val carouselStyle: String,
        val launchTab: String,
        val showPlayerFileInfo: Boolean,
        val globalNowPlayingThemeEnabled: Boolean
    ) : SettingsUiUpdate
    
    data class Group2(
        val keepPlayingInBackground: Boolean,
        val resumeOnHeadsetReconnect: Boolean,
        val showQueueHistory: Boolean,
        val isCrossfadeEnabled: Boolean,
        val crossfadeDuration: Int,
        val persistentShuffleEnabled: Boolean,
        val folderBackGestureNavigation: Boolean,
        val lyricsSourcePreference: LyricsSourcePreference,
        val autoScanLrcFiles: Boolean,
        val hapticsEnabled: Boolean,
        val immersiveLyricsEnabled: Boolean,
        val immersiveLyricsTimeout: Long,
        val animatedLyricsBlurEnabled: Boolean,
        val animatedLyricsBlurStrength: Float
    ) : SettingsUiUpdate
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val themePreferencesRepository: ThemePreferencesRepository,
    private val colorSchemeProcessor: ColorSchemeProcessor,
    private val syncManager: SyncManager,
    private val lyricsRepository: LyricsRepository,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val navidromeAccountsLoader: NavidromeAccountsLoader,
    private val backupManager: BackupManager,
    private val folderArtworkSettingsCoordinator: FolderArtworkSettingsCoordinator,
    private val cueFoldersPreferences: CueFoldersPreferences,
    private val folderGrants: FolderGrants,
    @ApplicationContext private val context: Context,
    @AppScope private val appScope: CoroutineScope,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val pendingBackupExport = PendingBackupExport(savedStateHandle)
    private val _uiState = MutableStateFlow(
        SettingsUiState(isBackupPasswordLost = pendingBackupExport.fileAwaitingPassword != null)
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val isSyncing: StateFlow<Boolean> = syncManager.isSyncing
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val syncProgress: StateFlow<SyncProgress> = syncManager.syncProgress
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SyncProgress()
        )

    /** Recent settings searches, newest first. */
    val settingsSearchHistory: StateFlow<List<String>> = userPreferencesRepository.settingsSearchHistoryFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun recordSettingsSearch(query: String) {
        viewModelScope.launch { userPreferencesRepository.addSettingsSearchHistory(query) }
    }

    fun removeSettingsSearch(query: String) {
        viewModelScope.launch { userPreferencesRepository.removeSettingsSearchHistory(query) }
    }

    fun clearSettingsSearchHistory() {
        viewModelScope.launch { userPreferencesRepository.clearSettingsSearchHistory() }
    }

    private val _dataTransferEvents = Channel<String>(Channel.BUFFERED)
    val dataTransferEvents: Flow<String> = _dataTransferEvents.receiveAsFlow()

    init {
        viewModelScope.launch {
            backupManager.getBackupHistory().collect { history ->
                _uiState.update { it.copy(backupHistory = history.toImmutableList()) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.collagePatternFlow.collect { pattern ->
                _uiState.update { it.copy(collagePattern = pattern) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.collageAutoRotateFlow.collect { autoRotate ->
                _uiState.update { it.copy(collageAutoRotate = autoRotate) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.collageMotionFlow.collect { motion ->
                _uiState.update { it.copy(collageMotion = motion) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.collageSpacingFlow.collect { spacing ->
                _uiState.update { it.copy(collageSpacing = spacing) }
            }
        }

        viewModelScope.launch {
            themePreferencesRepository.themePresetFlow.collect { preset ->
                _uiState.update { it.copy(themePreset = preset) }
            }
        }
        viewModelScope.launch {
            themePreferencesRepository.interfaceAppearanceFlow.collect { appearance ->
                _uiState.update { it.copy(interfaceAppearance = appearance) }
            }
        }
        viewModelScope.launch {
            themePreferencesRepository.blurPreferencesFlow
                .distinctUntilChanged()
                .collect { blur -> _uiState.update { it.copy(blurPreferences = blur) } }
        }
    }

    private val _dataTransferProgress = MutableStateFlow<BackupTransferProgressUpdate?>(null)
    val dataTransferProgress: StateFlow<BackupTransferProgressUpdate?> = _dataTransferProgress.asStateFlow()

    init {
        viewModelScope.launch {
            // The first check opens an AudioTrack.
            val pcmFloatSupported = withContext(Dispatchers.IO) { HiFiCapabilityChecker.isSupported() }
            _uiState.update {
                it.copy(
                    pcmFloatOutputSupported = pcmFloatSupported,
                    bitPerfectUsbOutputSupported =
                        AudioOutputMode.isBitPerfectUsbAvailable(pcmFloatSupported = pcmFloatSupported)
                )
            }
            userPreferencesRepository.audioOutputModeFlow.collect { mode ->
                _uiState.update { it.copy(audioOutputMode = it.supportedOrDefault(mode)) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.albumCardStyleFlow.collect { style ->
                _uiState.update { it.copy(albumCardStyle = style) }
            }
        }

        viewModelScope.launch {
            combine<Any?, SettingsUiUpdate.Group1>(
                userPreferencesRepository.appRebrandDialogShownFlow,
                themePreferencesRepository.appThemeModeFlow,
                themePreferencesRepository.playerThemePreferenceFlow,
                themePreferencesRepository.albumArtPaletteStyleFlow,
                themePreferencesRepository.albumArtColorAccuracyFlow,
                userPreferencesRepository.mockGenresEnabledFlow,
                userPreferencesRepository.navBarCornerRadiusFlow,
                userPreferencesRepository.navBarStyleFlow,
                userPreferencesRepository.navBarCompactModeFlow,
                userPreferencesRepository.libraryNavigationModeFlow,
                userPreferencesRepository.carouselStyleFlow,
                userPreferencesRepository.launchTabFlow,
                userPreferencesRepository.showPlayerFileInfoFlow,
                themePreferencesRepository.globalNowPlayingThemeEnabledFlow
            ) { values ->
                SettingsUiUpdate.Group1(
                    appRebrandDialogShown = values[0] as Boolean,
                    appThemeMode = values[1] as String,
                    playerThemePreference = values[2] as String,
                    albumArtPaletteStyle = values[3] as AlbumArtPaletteStyle,
                    albumArtColorAccuracy = values[4] as Int,
                    mockGenresEnabled = values[5] as Boolean,
                    navBarCornerRadius = values[6] as Int,
                    navBarStyle = values[7] as String,
                    navBarCompactMode = values[8] as Boolean,
                    libraryNavigationMode = values[9] as String,
                    carouselStyle = values[10] as String,
                    launchTab = values[11] as String,
                    showPlayerFileInfo = values[12] as Boolean,
                    globalNowPlayingThemeEnabled = values[13] as Boolean
                )
            }.collect { update ->
                _uiState.update { state ->
                    state.copy(
                        appRebrandDialogShown = update.appRebrandDialogShown,
                        appThemeMode = update.appThemeMode,
                        playerThemePreference = update.playerThemePreference,
                        albumArtPaletteStyle = update.albumArtPaletteStyle,
                        albumArtColorAccuracy = update.albumArtColorAccuracy,
                        mockGenresEnabled = update.mockGenresEnabled,
                        navBarCornerRadius = update.navBarCornerRadius,
                        navBarStyle = update.navBarStyle,
                        navBarCompactMode = update.navBarCompactMode,
                        libraryNavigationMode = update.libraryNavigationMode,
                        carouselStyle = update.carouselStyle,
                        launchTab = update.launchTab,
                        showPlayerFileInfo = update.showPlayerFileInfo,
                        globalNowPlayingThemeEnabled = update.globalNowPlayingThemeEnabled
                    )
                }
            }
        }
        
        viewModelScope.launch {
            combine<Any?, SettingsUiUpdate.Group2>(
                userPreferencesRepository.keepPlayingInBackgroundFlow,
                userPreferencesRepository.resumeOnHeadsetReconnectFlow,
                userPreferencesRepository.showQueueHistoryFlow,
                userPreferencesRepository.isCrossfadeEnabledFlow,
                userPreferencesRepository.crossfadeDurationFlow,
                userPreferencesRepository.persistentShuffleEnabledFlow,
                userPreferencesRepository.folderBackGestureNavigationFlow,
                userPreferencesRepository.lyricsSourcePreferenceFlow,
                userPreferencesRepository.autoScanLrcFilesFlow,
                userPreferencesRepository.hapticsEnabledFlow,
                userPreferencesRepository.immersiveLyricsEnabledFlow,
                userPreferencesRepository.immersiveLyricsTimeoutFlow,
                userPreferencesRepository.animatedLyricsBlurEnabledFlow,
                userPreferencesRepository.animatedLyricsBlurStrengthFlow
            ) { values ->
                SettingsUiUpdate.Group2(
                    keepPlayingInBackground = values[0] as Boolean,
                    resumeOnHeadsetReconnect = values[1] as Boolean,
                    showQueueHistory = values[2] as Boolean,
                    isCrossfadeEnabled = values[3] as Boolean,
                    crossfadeDuration = values[4] as Int,
                    persistentShuffleEnabled = values[5] as Boolean,
                    folderBackGestureNavigation = values[6] as Boolean,
                    lyricsSourcePreference = values[7] as LyricsSourcePreference,
                    autoScanLrcFiles = values[8] as Boolean,
                    hapticsEnabled = values[9] as Boolean,
                    immersiveLyricsEnabled = values[10] as Boolean,
                    immersiveLyricsTimeout = values[11] as Long,
                    animatedLyricsBlurEnabled = values[12] as Boolean,
                    animatedLyricsBlurStrength = values[13] as Float
                )
            }.collect { update ->
                _uiState.update { state ->
                    state.copy(
                        keepPlayingInBackground = update.keepPlayingInBackground,
                        resumeOnHeadsetReconnect = update.resumeOnHeadsetReconnect,
                        showQueueHistory = update.showQueueHistory,
                        isCrossfadeEnabled = update.isCrossfadeEnabled,
                        crossfadeDuration = update.crossfadeDuration,
                        persistentShuffleEnabled = update.persistentShuffleEnabled,
                        folderBackGestureNavigation = update.folderBackGestureNavigation,
                        lyricsSourcePreference = update.lyricsSourcePreference,
                        autoScanLrcFiles = update.autoScanLrcFiles,
                        hapticsEnabled = update.hapticsEnabled,
                        immersiveLyricsEnabled = update.immersiveLyricsEnabled,
                        immersiveLyricsTimeout = update.immersiveLyricsTimeout,
                        animatedLyricsBlurEnabled = update.animatedLyricsBlurEnabled,
                        animatedLyricsBlurStrength = update.animatedLyricsBlurStrength
                    )
                }
            }
        }
        
        viewModelScope.launch {
            userPreferencesRepository.smartCrossfadeEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(smartCrossfadeEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.playPauseFadeDurationsFlow.collect { durations ->
                _uiState.update { it.copy(playPauseFadeDurations = durations) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.shuffleModeFlow.collect { mode ->
                _uiState.update { it.copy(shuffleMode = mode) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.searchContinuousPlaybackFlow.collect { enabled ->
                _uiState.update { it.copy(searchContinuousPlayback = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.keepScreenAwakeWhilePlayingFlow.collect { enabled ->
                _uiState.update { it.copy(keepScreenAwakeWhilePlaying = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.fullPlayerLoadingTweaksFlow.collect { tweaks ->
                _uiState.update { it.copy(fullPlayerLoadingTweaks = tweaks) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.useAnimatedLyricsFlow.collect { enabled ->
                _uiState.update { it.copy(useAnimatedLyrics = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.lyricsAlwaysKeepScreenOnFlow.collect { enabled ->
                _uiState.update { it.copy(lyricsAlwaysKeepScreenOn = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.showLyricsOnPlayerFlow.collect { enabled ->
                _uiState.update { it.copy(showLyricsOnPlayer = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.lyricsFontSizeFlow.collect { fontSizeSp ->
                _uiState.update { it.copy(lyricsFontSizeSp = fontSizeSp) }
            }
        }

        viewModelScope.launch {
            combine(
                userPreferencesRepository.lyricsWordHighlightStyleFlow,
                userPreferencesRepository.lyricsDuetLayoutEnabledFlow,
                userPreferencesRepository.showLyricsBackgroundVocalsFlow
            ) { highlightStyle, duetLayoutEnabled, showBackgroundVocals ->
                Triple(highlightStyle, duetLayoutEnabled, showBackgroundVocals)
            }.collect { (highlightStyle, duetLayoutEnabled, showBackgroundVocals) ->
                _uiState.update {
                    it.copy(
                        lyricsWordHighlightStyle = highlightStyle,
                        lyricsDuetLayoutEnabled = duetLayoutEnabled,
                        showLyricsBackgroundVocals = showBackgroundVocals
                    )
                }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.externalLyricsEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(externalLyricsEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.externalArtistImagesEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(externalArtistImagesEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.backupInfoDismissedFlow.collect { dismissed ->
                _uiState.update { it.copy(backupInfoDismissed = dismissed) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.albumArtQualityFlow.collect { quality ->
                _uiState.update { it.copy(albumArtQuality = quality) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.albumArtCacheLimitMbFlow.collect { limitMb ->
                _uiState.update { it.copy(albumArtCacheLimitMb = limitMb) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.tapBackgroundClosesPlayerFlow.collect { enabled ->
                _uiState.update { it.copy(tapBackgroundClosesPlayer = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.miniPlayerSwipeToSkipFlow.collect { enabled ->
                _uiState.update { it.copy(miniPlayerSwipeToSkip = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.nowPlayingControlsFlow.collect { controls ->
                _uiState.update { it.copy(nowPlayingControls = controls) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.autoplayOnSkipFlow.collect { enabled ->
                _uiState.update { it.copy(autoplayOnSkip = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.circularQueuePlaybackFlow.collect { enabled ->
                _uiState.update { it.copy(circularQueuePlayback = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.keepPlayingSimilarSongsFlow.collect { enabled ->
                _uiState.update { it.copy(keepPlayingSimilarSongs = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.previousButtonBehaviorFlow.collect { behavior ->
                _uiState.update { it.copy(previousButtonBehavior = behavior) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.chapterSkipEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(chapterSkipEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.swipeToQueueActionFlow.collect { action ->
                _uiState.update { it.copy(swipeToQueueAction = action) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.songTapActionFlow.collect { action ->
                _uiState.update { it.copy(songTapAction = action) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.songMenuFlow.collect { menu ->
                _uiState.update { it.copy(songMenu = menu) }
            }
        }

        viewModelScope.launch {
            combine(
                userPreferencesRepository.bluetoothAutoPlayFlow,
                userPreferencesRepository.bluetoothAutoPlaySourceFlow,
                userPreferencesRepository.qsTilePlaySourceFlow,
                ::Triple
            ).collect { (enabled, bluetoothSource, tileSource) ->
                _uiState.update {
                    it.copy(
                        bluetoothAutoPlay = enabled,
                        bluetoothAutoPlaySource = bluetoothSource,
                        qsTilePlaySource = tileSource
                    )
                }
            }
        }

        viewModelScope.launch {
            combine(
                userPreferencesRepository.allowAutomationAppsFlow,
                userPreferencesRepository.shuffleFavorLikedFlow,
                userPreferencesRepository.shuffleSpreadArtistsFlow,
                ::Triple
            ).collect { (automation, favorLiked, spreadArtists) ->
                _uiState.update {
                    it.copy(
                        allowAutomationApps = automation,
                        shuffleFavorLiked = favorLiked,
                        shuffleSpreadArtists = spreadArtists
                    )
                }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.minSongDurationFlow.collect { duration ->
                _uiState.update { it.copy(minSongDuration = duration) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.minTracksPerAlbumFlow.collect { minTracks ->
                _uiState.update { it.copy(minTracksPerAlbum = minTracks) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.groupLocalAlbumsByTitleFlow.collect { enabled ->
                _uiState.update { it.copy(groupLocalAlbumsByTitle = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.minTracksPerArtistFlow.collect { minTracks ->
                _uiState.update { it.copy(minTracksPerArtist = minTracks) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.replayGainEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(replayGainEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.replayGainUseAlbumGainFlow.collect { useAlbum ->
                _uiState.update { it.copy(replayGainUseAlbumGain = useAlbum) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.loudnessAnalysisEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(loudnessAnalysisEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.skipSilenceEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(skipSilenceEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.rhythmHapticsEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(rhythmHapticsEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.showScrollbarFlow.collect { enabled ->
                _uiState.update { it.copy(showScrollbar = enabled) }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.useSmoothCornersFlow.collect { enabled ->
                _uiState.update { it.copy(useSmoothCorners = enabled) }
            }
        }
    }

    fun setAppRebrandDialogShown(wasShown: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAppRebrandDialogShown(wasShown)
        }
    }

    fun setPlayerThemePreference(preference: String) {
        viewModelScope.launch {
            themePreferencesRepository.setPlayerThemePreference(preference)
        }
    }

    fun setGlobalNowPlayingThemeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            themePreferencesRepository.setGlobalNowPlayingThemeEnabled(enabled)
        }
    }

    fun setThemePreset(preset: String) {
        viewModelScope.launch {
            themePreferencesRepository.setThemePreset(preset)
        }
    }

    fun setUseSystemFont(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setUseSystemFont(enabled) }
    }

    fun setInterfaceScale(scalePercent: Int) {
        viewModelScope.launch { themePreferencesRepository.setInterfaceScale(scalePercent) }
    }

    fun setBlurEnabled(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setBlurEnabled(enabled) }
    }

    fun setPlayerExpansionBlur(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setPlayerExpansionBlur(enabled) }
    }

    fun setNavigationBlur(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setNavigationBlur(enabled) }
    }

    fun setPlayerCoverBackground(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setPlayerCoverBackground(enabled) }
    }

    fun setBottomSheetBlur(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setBottomSheetBlur(enabled) }
    }

    fun setNavBarBlur(enabled: Boolean) {
        viewModelScope.launch { themePreferencesRepository.setNavBarBlur(enabled) }
    }

    fun setAlbumArtPaletteStyle(style: AlbumArtPaletteStyle) {
        viewModelScope.launch {
            themePreferencesRepository.setAlbumArtPaletteStyle(style)
        }
    }

    fun setAlbumArtPaletteSettings(
        style: AlbumArtPaletteStyle,
        accuracyLevel: Int
    ) {
        viewModelScope.launch {
            themePreferencesRepository.setAlbumArtPaletteSettings(style, accuracyLevel)
        }
    }

    suspend fun getAlbumArtPalettePreview(
        uriString: String,
        style: AlbumArtPaletteStyle,
        accuracyLevel: Int
    ): ColorSchemePair? {
        return colorSchemeProcessor.getPreviewColorScheme(
            albumArtUri = uriString,
            paletteStyle = style,
            colorAccuracyLevel = accuracyLevel
        )
    }

    fun setCollagePattern(pattern: CollagePattern) {
        viewModelScope.launch {
            userPreferencesRepository.setCollagePattern(pattern)
        }
    }

    fun setCollageAutoRotate(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setCollageAutoRotate(enabled)
        }
    }

    fun setCollageMotion(motion: CollageMotion) {
        viewModelScope.launch {
            userPreferencesRepository.setCollageMotion(motion)
        }
    }

    fun setCollageSpacing(spacing: CollageSpacing) {
        viewModelScope.launch {
            userPreferencesRepository.setCollageSpacing(spacing)
        }
    }

    fun setAppThemeMode(mode: String) {
        viewModelScope.launch {
            themePreferencesRepository.setAppThemeMode(mode)
        }
    }

    fun setNavBarStyle(style: String) {
        viewModelScope.launch {
            userPreferencesRepository.setNavBarStyle(style)
        }
    }

    fun setNavBarCompactMode(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setNavBarCompactMode(enabled)
        }
    }

    fun setShowScrollbar(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShowScrollbar(enabled)
        }
    }

    fun setLibraryNavigationMode(mode: String) {
        viewModelScope.launch {
            userPreferencesRepository.setLibraryNavigationMode(mode)
        }
    }

    fun setAlbumCardStyle(style: AlbumCardStyle) {
        viewModelScope.launch {
            userPreferencesRepository.setAlbumCardStyle(style)
        }
    }

    fun setCarouselStyle(style: String) {
        viewModelScope.launch {
            userPreferencesRepository.setCarouselStyle(style)
        }
    }

    fun setShowPlayerFileInfo(show: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShowPlayerFileInfo(show)
        }
    }

    fun setLaunchTab(tab: String) {
        viewModelScope.launch {
            userPreferencesRepository.setLaunchTab(tab)
        }
    }

    fun setKeepPlayingInBackground(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setKeepPlayingInBackground(enabled)
        }
    }

    fun setKeepScreenAwakeWhilePlaying(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setKeepScreenAwakeWhilePlaying(enabled)
        }
    }

    fun setResumeOnHeadsetReconnect(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setResumeOnHeadsetReconnect(enabled)
        }
    }

    /** User playlists Bluetooth auto play and the Play music tile can start; read only while shown. */
    val autoPlayPlaylistOptions: StateFlow<List<AutoPlayPlaylistOption>> =
        combine(
            playlistPreferencesRepository.playlistRowsFlow,
            navidromeAccountsLoader.observeSwitchedOffPlaylists()
        ) { playlists, isSwitchedOff ->
            playlists.filterNot { it.isQueueGenerated || isSwitchedOff(it.id) }
                .map { AutoPlayPlaylistOption(it.id, it.name) }
        }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setBluetoothAutoPlay(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setBluetoothAutoPlay(enabled)
        }
    }

    fun setBluetoothAutoPlaySource(source: AutoPlaySource) {
        viewModelScope.launch {
            userPreferencesRepository.setBluetoothAutoPlaySource(source)
        }
    }

    fun setQsTilePlaySource(source: AutoPlaySource) {
        viewModelScope.launch {
            userPreferencesRepository.setQsTilePlaySource(source)
        }
    }

    fun setAudioOutputMode(mode: AudioOutputMode) {
        viewModelScope.launch {
            userPreferencesRepository.setAudioOutputMode(_uiState.value.supportedOrDefault(mode))
        }
    }

    private fun SettingsUiState.supportedOrDefault(mode: AudioOutputMode): AudioOutputMode = when {
        mode == AudioOutputMode.PCM_FLOAT && !pcmFloatOutputSupported -> AudioOutputMode.SYSTEM_DEFAULT
        mode == AudioOutputMode.BIT_PERFECT_USB && !bitPerfectUsbOutputSupported -> AudioOutputMode.SYSTEM_DEFAULT
        else -> mode
    }

    fun setShowQueueHistory(show: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShowQueueHistory(show)
        }
    }

    fun setCrossfadeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setCrossfadeEnabled(enabled)
        }
    }

    fun setCrossfadeDuration(duration: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setCrossfadeDuration(duration)
        }
    }

    fun setPlayFadeDurationMs(durationMs: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setPlayFadeDurationMs(durationMs)
        }
    }

    fun setPauseFadeDurationMs(durationMs: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setPauseFadeDurationMs(durationMs)
        }
    }

    fun setSmartCrossfadeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setSmartCrossfadeEnabled(enabled)
        }
    }

    val playbackSpeed: StateFlow<Float> = userPreferencesRepository.playbackSpeedFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1.0f)

    fun setPlaybackSpeed(speed: Float) {
        viewModelScope.launch {
            userPreferencesRepository.setPlaybackSpeed(speed)
        }
    }

    fun setAllowAutomationApps(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAllowAutomationApps(enabled)
        }
    }

    fun setShuffleFavorLiked(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShuffleFavorLiked(enabled)
        }
    }

    fun setShuffleSpreadArtists(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShuffleSpreadArtists(enabled)
        }
    }

    fun setPersistentShuffleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setPersistentShuffleEnabled(enabled)
        }
    }

    fun setShuffleMode(mode: ShuffleMode) {
        viewModelScope.launch {
            userPreferencesRepository.setShuffleMode(mode)
        }
    }

    fun setSearchContinuousPlayback(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setSearchContinuousPlayback(enabled)
        }
    }

    fun setFolderBackGestureNavigation(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setFolderBackGestureNavigation(enabled)
        }
    }

    fun setLyricsSourcePreference(preference: LyricsSourcePreference) {
        viewModelScope.launch {
            userPreferencesRepository.setLyricsSourcePreference(preference)
        }
    }

    val embeddedLyricsFallbackPolicy: StateFlow<EmbeddedLyricsFallbackPolicy> =
        userPreferencesRepository.embeddedLyricsFallbackPolicyFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EmbeddedLyricsFallbackPolicy.ASK)

    fun setEmbeddedLyricsFallbackPolicy(policy: EmbeddedLyricsFallbackPolicy) {
        viewModelScope.launch {
            userPreferencesRepository.setEmbeddedLyricsFallbackPolicy(policy)
        }
    }

    fun setAutoScanLrcFiles(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAutoScanLrcFiles(enabled)
        }
    }

    fun setExternalLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setExternalLyricsEnabled(enabled)
        }
    }

    fun setExternalArtistImagesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setExternalArtistImagesEnabled(enabled)
        }
    }

    fun setDelayAllFullPlayerContent(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setDelayAllFullPlayerContent(enabled)
        }
    }

    fun setDelayAlbumCarousel(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setDelayAlbumCarousel(enabled)
        }
    }

    fun setDelaySongMetadata(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setDelaySongMetadata(enabled)
        }
    }

    fun setDelayProgressBar(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setDelayProgressBar(enabled)
        }
    }

    fun setDelayControls(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setDelayControls(enabled)
        }
    }

    fun setFullPlayerPlaceholders(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setFullPlayerPlaceholders(enabled)
            if (!enabled) {
                userPreferencesRepository.setTransparentPlaceholders(false)
            }
        }
    }

    fun setTransparentPlaceholders(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setTransparentPlaceholders(enabled)
        }
    }

    fun setFullPlayerPlaceholdersOnClose(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setFullPlayerPlaceholdersOnClose(enabled)
        }
    }

    fun setFullPlayerSwitchOnDragRelease(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setFullPlayerSwitchOnDragRelease(enabled)
        }
    }

    fun setFullPlayerAppearThreshold(thresholdPercent: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setFullPlayerAppearThreshold(thresholdPercent)
        }
    }

    fun setFullPlayerCloseThreshold(thresholdPercent: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setFullPlayerCloseThreshold(thresholdPercent)
        }
    }

    fun setUseAnimatedLyrics(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setUseAnimatedLyrics(enabled)
        }
    }

    fun setAnimatedLyricsBlurEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAnimatedLyricsBlurEnabled(enabled)
        }
    }

    fun setLyricsFontSize(fontSizeSp: Float) {
        viewModelScope.launch {
            userPreferencesRepository.setLyricsFontSize(fontSizeSp)
        }
    }

    fun setAnimatedLyricsBlurStrength(strength: Float) {
        viewModelScope.launch {
            userPreferencesRepository.setAnimatedLyricsBlurStrength(strength)
        }
    }

    fun setLyricsWordHighlightStyle(style: LyricsWordHighlightStyle) {
        viewModelScope.launch {
            userPreferencesRepository.setLyricsWordHighlightStyle(style)
        }
    }

    fun setLyricsDuetLayoutEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setLyricsDuetLayoutEnabled(enabled)
        }
    }

    fun setLyricsAlwaysKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setLyricsAlwaysKeepScreenOn(enabled)
        }
    }

    fun setShowLyricsBackgroundVocals(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShowLyricsBackgroundVocals(enabled)
        }
    }

    fun setShowLyricsOnPlayer(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setShowLyricsOnPlayer(enabled)
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            if (isSyncing.value) return@launch
            syncManager.forceRefresh()
        }
    }




    /**
     * Performs a full library rescan - rescans all files from scratch.
     * Use when songs are missing or metadata is incorrect.
     */
    fun fullSyncLibrary() {
        viewModelScope.launch {
            if (isSyncing.value) return@launch
            syncManager.fullSync()
        }
    }

    fun setMinSongDuration(durationMs: Int) {
        viewModelScope.launch {
            if (durationMs == _uiState.value.minSongDuration) return@launch
            userPreferencesRepository.setMinSongDuration(durationMs)
            syncManager.fullSync(deepScan = false)
        }
    }

    fun setMinTracksPerAlbum(minTracks: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setMinTracksPerAlbum(minTracks)
        }
    }

    fun setGroupLocalAlbumsByTitle(enabled: Boolean) {
        appScope.launch(Dispatchers.Main.immediate) {
            userPreferencesRepository.setGroupLocalAlbumsByTitle(enabled)
            syncManager.forceRefresh()
        }
    }

    fun setMinTracksPerArtist(minTracks: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setMinTracksPerArtist(minTracks)
        }
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setReplayGainEnabled(enabled)
        }
    }

    fun setReplayGainUseAlbumGain(useAlbumGain: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setReplayGainUseAlbumGain(useAlbumGain)
        }
    }

    fun setLoudnessAnalysisEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setLoudnessAnalysisEnabled(enabled)
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setSkipSilenceEnabled(enabled)
        }
    }

    fun setRhythmHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setRhythmHapticsEnabled(enabled)
        }
    }

    fun setImmersiveLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setImmersiveLyricsEnabled(enabled)
        }
    }

    fun setImmersiveLyricsTimeout(timeout: Long) {
        viewModelScope.launch {
            userPreferencesRepository.setImmersiveLyricsTimeout(timeout)
        }
    }

    /**
     * Rebuilds local MediaStore-backed songs from scratch while preserving cloud sources.
     * Local imported lyrics, favorites, and user metadata edits are removed for rebuilt songs.
     * Use when local library data is corrupted or as a last resort.
     */
    fun rebuildDatabase() {
        viewModelScope.launch {
            if (isSyncing.value) return@launch
            syncManager.rebuildDatabase()
        }
    }

    fun setNavBarCornerRadius(radius: Int) {
        viewModelScope.launch { userPreferencesRepository.setNavBarCornerRadius(radius) }
    }
    /**
     * Triggers a test crash to verify the crash handler is working correctly.
     * This should only be used for testing in Developer Options.
     */
    fun triggerTestCrash() {
        throw RuntimeException(context.getString(R.string.dev_test_crash_message))
    }

    fun resetSetupFlow() {
        viewModelScope.launch {
            userPreferencesRepository.setInitialSetupDone(false)
        }
    }

    val useFolderAlbumArt: StateFlow<Boolean> = userPreferencesRepository.useFolderAlbumArtFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setAlbumArtQuality(quality: AlbumArtQuality) {
        viewModelScope.launch {
            userPreferencesRepository.setAlbumArtQuality(quality)
        }
    }

    fun setAlbumArtCacheLimitMb(limitMb: Int) {
        // On the application scope: deleting many covers can take longer than the screen is open.
        appScope.launch {
            userPreferencesRepository.setAlbumArtCacheLimitMb(limitMb)
            AlbumArtCacheManager.applyLimit(context, limitMb.toLong())
        }
    }

    /**
     * Folder covers outrank embedded artwork, so flipping this in either direction invalidates
     * every cached cover and every "no art" marker: they were all resolved under the old
     * precedence. The rescan then rebuilds each song's stored artwork URI.
     */
    fun setUseFolderAlbumArt(enabled: Boolean) {
        viewModelScope.launch {
            folderArtworkSettingsCoordinator.setEnabled(enabled)
        }
    }

    val cueFolders: StateFlow<List<String>> = cueFoldersPreferences.foldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _cueFolderMessages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val cueFolderMessages: SharedFlow<Int> = _cueFolderMessages

    fun addCueFolder(uri: Uri) {
        appScope.launch {
            try {
                require(DocumentsContract.isTreeUri(uri))
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                cueFoldersPreferences.addFolder(uri.toString())
                syncManager.forceRefresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not link CUE folder")
                folderGrants.releaseUnused(uri)
                _cueFolderMessages.tryEmit(R.string.setcat_cue_sheets_folder_error)
            }
        }
    }

    fun removeCueFolders() {
        appScope.launch {
            val folders = cueFoldersPreferences.folders()
            cueFoldersPreferences.clear()
            folders.forEach { folderGrants.releaseUnused(it.toUri()) }
            syncManager.forceRefresh()
        }
    }

    fun setUseSmoothCorners(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setUseSmoothCorners(enabled)
        }
    }

    fun setMiniPlayerSwipeToSkip(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setMiniPlayerSwipeToSkip(enabled)
        }
    }

    fun setMiniPlayerProgressStyle(style: MiniPlayerProgressStyle) {
        viewModelScope.launch {
            userPreferencesRepository.setMiniPlayerProgressStyle(style)
        }
    }

    fun setPlayPauseShapeStyle(style: PlayPauseShapeStyle) {
        viewModelScope.launch {
            userPreferencesRepository.setPlayPauseShapeStyle(style)
        }
    }

    fun setPlayPauseMatchesSkip(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setPlayPauseMatchesSkip(enabled)
        }
    }

    fun setCoverDoubleTapSeek(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setCoverDoubleTapSeek(enabled)
        }
    }

    fun setPlayerToolbarButtons(buttons: List<PlayerToolbarButton>) {
        viewModelScope.launch {
            userPreferencesRepository.setPlayerToolbarButtons(buttons)
        }
    }

    fun resetPlayerToolbarButtons() {
        viewModelScope.launch {
            userPreferencesRepository.resetPlayerToolbarButtons()
        }
    }

    fun setAutoplayOnSkip(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAutoplayOnSkip(enabled)
        }
    }

    fun setCircularQueuePlayback(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setCircularQueuePlayback(enabled)
        }
    }

    fun setKeepPlayingSimilarSongs(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setKeepPlayingSimilarSongs(enabled)
        }
    }

    fun setPreviousButtonBehavior(behavior: PreviousButtonBehavior) {
        viewModelScope.launch {
            userPreferencesRepository.setPreviousButtonBehavior(behavior)
        }
    }

    fun setChapterSkipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setChapterSkipEnabled(enabled)
        }
    }

    fun setSwipeToQueueAction(action: SwipeToQueueAction) {
        viewModelScope.launch {
            userPreferencesRepository.setSwipeToQueueAction(action)
        }
    }

    fun setSongTapAction(action: SongTapAction) {
        viewModelScope.launch {
            userPreferencesRepository.setSongTapAction(action)
        }
    }

    fun setSongMenu(menu: SongMenu) {
        viewModelScope.launch {
            userPreferencesRepository.setSongMenu(menu)
        }
    }

    fun resetSongMenu() {
        viewModelScope.launch {
            userPreferencesRepository.resetSongMenu()
        }
    }

    fun setTapBackgroundClosesPlayer(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setTapBackgroundClosesPlayer(enabled)
        }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setHapticsEnabled(enabled)
        }
    }

    fun setBackupInfoDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setBackupInfoDismissed(dismissed)
        }
    }

    /** Call before the save dialog opens; [onExportFileChosen] starts the export with the result. */
    fun prepareExport(sections: Set<BackupSection>, password: String?) {
        pendingBackupExport.start(sections, password)
    }

    fun onExportFileChosen(uri: Uri?) {
        if (uri == null) {
            pendingBackupExport.clear()
        } else if (pendingBackupExport.passwordLost) {
            pendingBackupExport.fileAwaitingPassword = uri.toString()
            _uiState.update { it.copy(isBackupPasswordLost = true) }
        } else {
            exportAppData(uri, pendingBackupExport.sections, pendingBackupExport.finish())
        }
    }

    /** The user entered the password again for an export that lost it. */
    fun resumeExport(password: String) {
        val uri = pendingBackupExport.fileAwaitingPassword ?: return
        val sections = pendingBackupExport.sections
        pendingBackupExport.clear()
        _uiState.update { it.copy(isBackupPasswordLost = false) }
        exportAppData(uri.toUri(), sections, password)
    }

    fun cancelPausedExport() {
        val uri = pendingBackupExport.fileAwaitingPassword ?: return
        pendingBackupExport.clear()
        _uiState.update { it.copy(isBackupPasswordLost = false) }
        viewModelScope.launch { backupManager.discardExportFile(uri.toUri()) }
    }

    private fun exportAppData(uri: Uri, sections: Set<BackupSection>, passphrase: String?) {
        if (sections.isEmpty() || _uiState.value.isDataTransferInProgress) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDataTransferInProgress = true) }
            _dataTransferProgress.value = BackupTransferProgressUpdate(
                operation = BackupOperationType.EXPORT,
                step = 0,
                totalSteps = 1,
                title = userText(R.string.backup_progress_preparing_backup),
                detail = userText(R.string.backup_progress_starting_backup_task),
            )
            val result = backupManager.export(uri, sections, passphrase) { progress ->
                _dataTransferProgress.value = progress
            }
            result.fold(
                onSuccess = { _dataTransferEvents.send(context.getString(R.string.data_exported_successfully)) },
                onFailure = {
                    _dataTransferEvents.send(
                        context.getString(
                            R.string.export_failed_format,
                            it.userText(fallback = R.string.error_unknown).resolve(context),
                        ),
                    )
                },
            )
            delay(300)
            _uiState.update { it.copy(isDataTransferInProgress = false) }
            _dataTransferProgress.value = null
        }
    }

    private var inspectionJob: Job? = null

    fun inspectBackupFile(uri: Uri, passphrase: String? = null) {
        if (_uiState.value.isInspectingBackup) return
        inspectionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingBackup = true,
                    restorePlan = null,
                    wrongBackupPassword = false
                )
            }
            val result = try {
                backupManager.inspectBackup(uri, passphrase)
            } catch (e: CancellationException) {
                backupManager.discardInspectedBackup(uri)
                throw e
            }
            result.fold(
                onSuccess = { plan ->
                    _uiState.update {
                        it.copy(
                            restorePlan = plan,
                            isInspectingBackup = false,
                            pendingEncryptedBackupUri = null,
                            wrongBackupPassword = false
                        )
                    }
                },
                onFailure = { error ->
                    when (error) {
                        is BackupEncryptedException -> _uiState.update {
                            it.copy(isInspectingBackup = false, pendingEncryptedBackupUri = uri.toString())
                        }
                        is BackupWrongPassphraseException -> _uiState.update {
                            it.copy(
                                isInspectingBackup = false,
                                pendingEncryptedBackupUri = uri.toString(),
                                wrongBackupPassword = true
                            )
                        }
                        else -> {
                            _dataTransferEvents.send(
                                context.getString(
                                    R.string.backup_invalid_format,
                                    error.userText(fallback = R.string.error_unknown).resolve(context),
                                ),
                            )
                            _uiState.update { it.copy(isInspectingBackup = false) }
                        }
                    }
                }
            )
        }
    }

    /** Called when the user dismisses the encrypted-backup password prompt. */
    fun dismissEncryptedBackupPrompt() {
        _uiState.update {
            it.copy(
                pendingEncryptedBackupUri = null,
                wrongBackupPassword = false
            )
        }
    }

    fun updateRestorePlanSelection(selectedModules: Set<BackupSection>) {
        _uiState.update { state ->
            state.restorePlan?.let { plan ->
                state.copy(restorePlan = plan.copy(selectedModules = selectedModules))
            } ?: state
        }
    }

    fun restoreFromPlan() {
        val plan = _uiState.value.restorePlan ?: return
        if (_uiState.value.isDataTransferInProgress) return
        if (plan.selectedModules.isEmpty()) {
            clearRestorePlan()
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isDataTransferInProgress = true, restorePlan = null) }
            _dataTransferProgress.value = BackupTransferProgressUpdate(
                operation = BackupOperationType.IMPORT,
                step = 0,
                totalSteps = 1,
                title = userText(R.string.backup_progress_preparing_restore),
                detail = userText(R.string.backup_progress_starting_task),
            )
            val result = backupManager.restore(plan) { progress ->
                _dataTransferProgress.value = progress
            }
            when (result) {
                is RestoreResult.Success -> {
                    _dataTransferEvents.send(context.getString(R.string.data_restored_successfully))
                    // Not sync(), which skips a library that was synced recently: the restored
                    // settings can need a new scan.
                    syncManager.forceRefresh()
                }
                is RestoreResult.PartialFailure -> {
                    val failedNames = result.failed.entries.joinToString { "${context.getString(it.key.labelRes)}: ${it.value.resolve(context)}" }
                    _dataTransferEvents.send(
                        context.getString(R.string.restore_partial_unresolved_format, failedNames),
                    )
                    if (result.succeeded.isNotEmpty() || !result.rolledBack) {
                        syncManager.forceRefresh()
                    }
                }
                is RestoreResult.TotalFailure -> {
                    _dataTransferEvents.send(context.getString(R.string.restore_failed_format, result.error.resolve(context)))
                }
            }
            delay(300)
            _uiState.update { it.copy(isDataTransferInProgress = false) }
            _dataTransferProgress.value = null
        }
    }

    /** Leaves the import, also while its backup is still being inspected. */
    fun clearRestorePlan() {
        inspectionJob?.cancel()
        _uiState.value.restorePlan?.backupUri?.let { planUri ->
            backupManager.discardInspectedBackup(planUri.toUri())
        }
        _uiState.update {
            it.copy(
                restorePlan = null,
                isInspectingBackup = false,
                pendingEncryptedBackupUri = null,
                wrongBackupPassword = false
            )
        }
    }

    fun removeBackupHistoryEntry(entry: BackupHistoryEntry) {
        viewModelScope.launch {
            backupManager.removeBackupHistoryEntry(entry.uri)
        }
    }

}
