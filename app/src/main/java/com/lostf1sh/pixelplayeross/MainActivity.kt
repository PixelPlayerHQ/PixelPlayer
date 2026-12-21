package com.lostf1sh.pixelplayeross

import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import com.lostf1sh.pixelplayeross.utils.traceSection
import android.app.SearchManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.CallSuper
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerSheetState
import com.lostf1sh.pixelplayeross.presentation.components.BlurEffectCache
import androidx.compose.ui.draw.drawWithContent
import kotlin.math.roundToInt

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.lostf1sh.pixelplayeross.data.preferences.AppThemeMode
import com.lostf1sh.pixelplayeross.data.preferences.NavBarStyle
import com.lostf1sh.pixelplayeross.data.preferences.sanitizeNavBarCornerRadius
import com.lostf1sh.pixelplayeross.data.preferences.SidebarShortcutKeys
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreset
import com.lostf1sh.pixelplayeross.data.preferences.InterfaceAppearance
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.MusicService
import com.lostf1sh.pixelplayeross.data.service.auto.AutoMediaBrowseTree
import com.lostf1sh.pixelplayeross.data.service.auto.AutoVoiceRequest
import com.lostf1sh.pixelplayeross.data.worker.SyncManager
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress
import com.lostf1sh.pixelplayeross.presentation.components.AllFilesAccessDialog
import com.lostf1sh.pixelplayeross.presentation.components.AppSidebarDrawer
import com.lostf1sh.pixelplayeross.presentation.components.CrashReportDialog
import com.lostf1sh.pixelplayeross.presentation.components.DismissUndoBar
import com.lostf1sh.pixelplayeross.presentation.components.DrawerDestination
import com.lostf1sh.pixelplayeross.presentation.components.EmbeddedLyricsIssueDialog
import com.lostf1sh.pixelplayeross.presentation.navidrome.favorites.NavidromeFavoriteLinkPromptHost
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerBottomSpacer
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.PlayerInternalNavigationBar
import com.lostf1sh.pixelplayeross.presentation.components.PlayerNavigationRail
import com.lostf1sh.pixelplayeross.presentation.components.SmartMixHost
import com.lostf1sh.pixelplayeross.presentation.components.UnifiedPlayerSheetV2
import com.lostf1sh.pixelplayeross.presentation.components.calculatePlayerSheetCollapsedTargetY
import com.lostf1sh.pixelplayeross.presentation.components.resolveNavBarOccupiedHeight
import com.lostf1sh.pixelplayeross.presentation.components.resolveNavBarSurfaceHeight
import com.lostf1sh.pixelplayeross.presentation.components.sanitizeNavigationBarBottomInset
import com.lostf1sh.pixelplayeross.presentation.navigation.AppNavigation
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.components.WhatsNewDialog
import com.lostf1sh.pixelplayeross.presentation.screens.SetupScreen
import com.lostf1sh.pixelplayeross.presentation.viewmodel.MainViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.splash.PixelPlayerSplash
import com.lostf1sh.pixelplayeross.ui.theme.PixelPlayerTheme
import com.lostf1sh.pixelplayeross.ui.theme.resolveAppWideNowPlayingColorSchemePair
import com.lostf1sh.pixelplayeross.ui.theme.LocalShowScrollbar
import com.lostf1sh.pixelplayeross.utils.AppLocaleManager
import com.lostf1sh.pixelplayeross.utils.CrashHandler
import com.lostf1sh.pixelplayeross.utils.LogUtils
import com.lostf1sh.pixelplayeross.utils.PhoneOrientationPolicy
import com.lostf1sh.pixelplayeross.utils.shouldKeepScreenAwake
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.lostf1sh.pixelplayeross.presentation.settings.icons.AppIconSwitcher
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import com.lostf1sh.pixelplayeross.presentation.utils.AppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.NoOpHapticFeedback
import com.lostf1sh.pixelplayeross.utils.CrashLogData
import javax.annotation.concurrent.Immutable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map


@Immutable
data class BottomNavItem(
    /** Shown as the tab label and content description, so it follows the app language. */
    @StringRes val labelResId: Int,
    @DrawableRes val iconResId: Int,
    @DrawableRes val selectedIconResId: Int? = null,
    val screen: Screen
)

/** Top-level destinations shared by the bottom navigation bar and the navigation rail. */
internal val MainNavItems: ImmutableList<BottomNavItem> = persistentListOf(
    BottomNavItem(R.string.tab_home, R.drawable.rounded_home_24, R.drawable.home_24_rounded_filled, Screen.Home),
    BottomNavItem(R.string.search, R.drawable.rounded_search_24, R.drawable.rounded_search_24, Screen.Search),
    BottomNavItem(R.string.tab_library, R.drawable.rounded_library_music_24, R.drawable.round_library_music_24, Screen.Library)
)

private data class DismissUndoBarSlice(
    val isVisible: Boolean = false,
    val durationMillis: Long = 4000L
)

private const val SYSTEM_SPLASH_HANDOFF_MS = 150L

/** Blur radius, in pixels, behind the fully expanded player when player expansion blur is on. */
private const val PlayerExpansionBlurMaxPx = 120f

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val playerViewModel: PlayerViewModel by viewModels()
    private val mainViewModel: MainViewModel by viewModels()
    private var isUIVisiblyReady = false
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var syncManager: SyncManager
    @Inject
    lateinit var autoMediaBrowseTree: AutoMediaBrowseTree
    @Inject
    lateinit var appIconSwitcher: AppIconSwitcher
    private val _pendingPlaylistNavigation = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val _pendingShuffleAll = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val _pendingUpdatesNavigation = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Flips when the system splash view is removed; PixelPlayerSplash starts animating then. */
    private val systemSplashGone = mutableStateOf(false)

    private val requestAllFilesAccessLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
    }

    @CallSuper
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    @OptIn(ExperimentalPermissionsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        LogUtils.d(this, "onCreate")
        val splashScreen = installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)

        // Recents shows this task with MainActivity's (default) icon; match the chosen one.
        lifecycleScope.launch { appIconSwitcher.current().showInRecents(this@MainActivity) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    combine(
                        userPreferencesRepository.keepScreenAwakeWhilePlayingFlow,
                        playerViewModel.stablePlayerState
                            .map { state -> state.isPlaying }
                            .distinctUntilChanged(),
                        ::shouldKeepScreenAwake,
                    ).distinctUntilChanged().collect { keepAwake ->
                        if (keepAwake) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                } finally {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }

        splashScreen.setKeepOnScreenCondition { false }

        val isBenchmarkMode = intent.getBooleanExtra("is_benchmark", false)

        // The animated splash plays on fresh launches only (not on recreation), and never
        // when the user has turned animations off or a benchmark is timing startup.
        val playAnimatedSplash = savedInstanceState == null &&
            !isBenchmarkMode &&
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        if (playAnimatedSplash) {
            // PixelPlayerSplash's first frame is the system splash's last one, so the system view
            // only needs a short fade to cover device-specific icon rendering differences.
            splashScreen.setOnExitAnimationListener { provider ->
                provider.view.animate()
                    .alpha(0f)
                    .setDuration(SYSTEM_SPLASH_HANDOFF_MS)
                    .withEndAction {
                        provider.remove()
                        systemSplashGone.value = true
                    }
                    .start()
            }
        }
        val shouldBenchmarkRebuildDatabase =
            isBenchmarkMode && intent.getBooleanExtra("benchmark_rebuild_database", false)
        Timber.tag("PixelPlayerBenchmark").i(
            "onCreate benchmark=$isBenchmarkMode rebuildDatabase=$shouldBenchmarkRebuildDatabase"
        )
        if (shouldBenchmarkRebuildDatabase) {
            lifecycleScope.launch {
                userPreferencesRepository.setInitialSetupDone(true)
                Timber.tag("PixelPlayerBenchmark").i("Enqueueing benchmark database rebuild")
                syncManager.rebuildDatabase()
                delay(1_500L)
                playerViewModel.prepareBenchmarkPlayerFromLibrary()
            }
        }

        setContent {
            val systemDarkTheme = isSystemInDarkTheme()
            val appThemeMode by themePreferencesRepository.appThemeModeFlow.collectAsStateWithLifecycle(initialValue = AppThemeMode.FOLLOW_SYSTEM)
            val themePreset by themePreferencesRepository.themePresetFlow.collectAsStateWithLifecycle(initialValue = ThemePreset.DEFAULT)
            val interfaceAppearance by themePreferencesRepository.interfaceAppearanceFlow.collectAsStateWithLifecycle(initialValue = InterfaceAppearance())
            val useDarkTheme = when (appThemeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                else -> systemDarkTheme
            }
            val globalNowPlayingThemeEnabled by themePreferencesRepository
                .globalNowPlayingThemeEnabledFlow
                .collectAsStateWithLifecycle(initialValue = false)
            val appWideNowPlayingScheme by remember(playerViewModel, globalNowPlayingThemeEnabled) {
                if (!globalNowPlayingThemeEnabled) {
                    flowOf<com.lostf1sh.pixelplayeross.presentation.viewmodel.ColorSchemePair?>(null)
                } else {
                    var lastValidSongId: String? = null
                    var lastValidScheme: com.lostf1sh.pixelplayeross.presentation.viewmodel.ColorSchemePair? = null
                    combine(
                        playerViewModel.activePlayerColorSchemePair,
                        playerViewModel.currentThemedAlbumArtUri,
                        playerViewModel.stablePlayerState
                            .map { Triple(it.currentSong?.id, it.currentSong?.albumArtUriString, it.isPlaying) }
                            .distinctUntilChanged()
                    ) { activeScheme, themedUri, (songId, artworkUri, isPlaying) ->
                        val currentSongScheme = activeScheme.takeIf {
                            !artworkUri.isNullOrBlank() && artworkUri == themedUri
                        }
                        when {
                            songId == null -> {
                                lastValidSongId = null
                                lastValidScheme = null
                            }
                            currentSongScheme != null -> {
                                lastValidSongId = songId
                                lastValidScheme = currentSongScheme
                            }
                        }
                        resolveAppWideNowPlayingColorSchemePair(
                            enabled = true,
                            currentSongId = songId,
                            isPlaying = isPlaying,
                            currentSongScheme = currentSongScheme,
                            lastValidSongId = lastValidSongId,
                            lastValidScheme = lastValidScheme
                        )
                    }.distinctUntilChanged()
                }
            }.collectAsStateWithLifecycle(initialValue = null)
            val isSetupComplete by mainViewModel.isSetupComplete.collectAsStateWithLifecycle()
            
            var showCrashReportDialog by remember { mutableStateOf(false) }
            var crashLogData by remember { mutableStateOf<CrashLogData?>(null) }
            
            val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            @OptIn(ExperimentalPermissionsApi::class)
            val permissionState = rememberMultiplePermissionsState(permissions = permissions)
            val permissionsValid = permissionState.allPermissionsGranted
            val showSetupScreen = remember(isSetupComplete, permissionsValid, isBenchmarkMode) {
                when {
                    isBenchmarkMode -> false
                    isSetupComplete == null -> null
                    else -> !isSetupComplete!! || !permissionsValid
                }
            }

            LaunchedEffect(showSetupScreen) {
                if (showSetupScreen == false) {
                     LogUtils.i(this, "Setup complete/skipped and permissions valid. Starting sync.")
                     mainViewModel.startSync()
                }
            }

            LaunchedEffect(Unit) {
                if (!isBenchmarkMode) {
                    val pendingCrash = withContext(Dispatchers.IO) {
                        if (CrashHandler.hasCrashLog()) CrashHandler.getCrashLog() else null
                    }
                    if (pendingCrash != null) {
                        crashLogData = pendingCrash
                        showCrashReportDialog = true
                    }
                }
            }

            PixelPlayerTheme(
                darkTheme = useDarkTheme,
                colorSchemePairOverride = appWideNowPlayingScheme,
                themePreset = themePreset,
                interfaceAppearance = interfaceAppearance
            ) {
                var contentVisible by remember { mutableStateOf(false) }
                val contentAlpha by animateFloatAsState(
                    targetValue = if (contentVisible) 1f else 0f,
                    animationSpec = tween(600, easing = LinearOutSlowInEasing),
                    label = "AppContentAlpha"
                )

                LaunchedEffect(Unit) {
                    delay(100)
                    contentVisible = true
                }

                var showAnimatedSplash by remember { mutableStateOf(playAnimatedSplash) }

                Box(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha },
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (showSetupScreen == null) {
                            SetupGateLoadingScreen()
                        } else {
                            AnimatedContent(
                                targetState = showSetupScreen,
                                transitionSpec = {
                                    if (targetState) {
                                        fadeIn(animationSpec = tween(400)) togetherWith fadeOut(animationSpec = tween(400))
                                    } else {
                                        scaleIn(initialScale = 0.95f, animationSpec = tween(450)) + fadeIn(animationSpec = tween(450)) togetherWith
                                                slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(450)) + fadeOut(animationSpec = tween(450))
                                    }
                                },
                                label = "SetupTransition"
                            ) { shouldShowSetup ->
                                if (shouldShowSetup) {
                                    SetupScreen(onSetupComplete = {
                                    })
                                } else {
                                    MainAppContent(playerViewModel, mainViewModel)
                                }
                            }
                        }

                        if (showCrashReportDialog && crashLogData != null) {
                            CrashReportDialog(
                                crashLog = crashLogData!!,
                                onDismiss = {
                                    CrashHandler.clearCrashLog()
                                    crashLogData = null
                                    showCrashReportDialog = false
                                }
                            )
                        } else if (!isBenchmarkMode && !showAnimatedSplash && showSetupScreen == false) {
                            var showUpdate by rememberSaveable(BuildConfig.VERSION_CODE) { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                if (showUpdate) return@LaunchedEffect
                                val upgradedInstall = withContext(Dispatchers.IO) {
                                    val info = packageManager.getPackageInfo(packageName, 0)
                                    info.lastUpdateTime > info.firstInstallTime
                                }
                                showUpdate = userPreferencesRepository.consumeUpdateNotice(
                                    BuildConfig.VERSION_CODE,
                                    upgradedInstall = upgradedInstall
                                )
                            }
                            val whatsNewProgress = remember { Animatable(0f) }
                            WhatsNewDialog(
                                open = showUpdate,
                                anchor = null,
                                openProgress = whatsNewProgress,
                                updated = true,
                                onDismiss = { showUpdate = false },
                                onClosed = {},
                            )
                        }
                    }

                    if (showAnimatedSplash) {
                        PixelPlayerSplash(
                            systemSplashGone = systemSplashGone.value,
                            onFinished = { showAnimatedSplash = false }
                        )
                    }
                }
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        when {
            intent.action == MainActivityIntentContract.ACTION_SHUFFLE_ALL -> {
                Timber.tag("TileDebug").d("handleIntent: ACTION_SHUFFLE_ALL received")
                playerViewModel.triggerShuffleAllFromTile()
                intent.action = null
            }
            
            intent.action == MainActivityIntentContract.ACTION_OPEN_PLAYLIST -> {
                intent.getStringExtra(MainActivityIntentContract.EXTRA_PLAYLIST_ID)?.let { playlistId ->
                    _pendingPlaylistNavigation.value = playlistId
                }
                intent.action = null
            }

            intent.action == MainActivityIntentContract.ACTION_OPEN_UPDATES -> {
                _pendingUpdatesNavigation.value = true
                intent.action = null
            }

            intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                playFromVoiceSearch(intent)
                intent.action = null
            }

            intent.getBooleanExtra("ACTION_SHOW_PLAYER", false) -> {
                playerViewModel.showPlayer()
            }

            intent.action == android.content.Intent.ACTION_VIEW && intent.data != null -> {
                intent.data?.let { uri ->
                    persistUriPermissionIfNeeded(intent, uri)
                    playerViewModel.playExternalUri(uri)
                }
                clearExternalIntentPayload(intent)
            }

            intent.action == android.content.Intent.ACTION_SEND && intent.type?.startsWith("audio/") == true -> {
                resolveStreamUri(intent)?.let { uri ->
                    persistUriPermissionIfNeeded(intent, uri)
                    playerViewModel.playExternalUri(uri)
                }
                clearExternalIntentPayload(intent)
            }
            
            intent.action == "com.pixel.player.ACTION_PLAY_SONG" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                     intent.getParcelableExtra("song", com.lostf1sh.pixelplayeross.data.model.Song::class.java)?.let { song ->
                         playerViewModel.playSong(song)
                     }
                } else {
                     @Suppress("DEPRECATION")
                     intent.getParcelableExtra<com.lostf1sh.pixelplayeross.data.model.Song>("song")?.let { song ->
                         playerViewModel.playSong(song)
                     }
                }
                intent.action = null
            }
        }
    }
    
    /**
     * "Play … on PixelPlayer" from a voice assistant, resolved like an Android Auto voice
     * request. An empty query plays recently played songs, or the library.
     */
    private fun playFromVoiceSearch(intent: Intent) {
        val query = intent.getStringExtra(SearchManager.QUERY).orEmpty().trim()
        val request = AutoVoiceRequest.from(query, intent.extras)
        lifecycleScope.launch {
            val queue = autoMediaBrowseTree.voiceQueue(request)
            if (queue == null) {
                playerViewModel.sendToast(
                    if (query.isEmpty()) getString(R.string.no_valid_songs)
                    else getString(R.string.search_no_results_for_query, query)
                )
                return@launch
            }
            playerViewModel.playSongs(
                songsToPlay = queue.songs,
                startSong = queue.songs[queue.startIndex],
                queueName = query.ifEmpty { getString(R.string.app_name) },
                playlistId = queue.playlistId
            )
        }
    }

    private fun resolveStreamUri(intent: Intent): android.net.Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)?.let { return it }
        } else {
            @Suppress("DEPRECATION")
            val legacyUri = intent.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)
            if (legacyUri != null) return legacyUri
        }

        intent.clipData?.let { clipData ->
            if (clipData.itemCount > 0) {
                return clipData.getItemAt(0).uri
            }
        }

        return intent.data
    }

    private fun persistUriPermissionIfNeeded(intent: Intent, uri: android.net.Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            val hasPersistablePermission = intent.flags and android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0
            if (hasPersistablePermission) {
                val takeFlags = intent.flags and (android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                if (takeFlags != 0) {
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (securityException: SecurityException) {
                        Timber.tag("MainActivity").w(securityException, "Unable to persist URI permission for $uri")
                    } catch (illegalArgumentException: IllegalArgumentException) {
                        Timber.tag("MainActivity").w(illegalArgumentException, "Persistable URI permission not granted for $uri")
                    }
                }
            }
        }
    }

    private fun clearExternalIntentPayload(intent: Intent) {
        intent.data = null
        intent.clipData = null
        intent.removeExtra(android.content.Intent.EXTRA_STREAM)
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun SetupGateLoadingScreen() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularWavyProgressIndicator()
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.setup_gate_preparing),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Composable
    private fun MainAppContent(
        playerViewModel: PlayerViewModel,
        mainViewModel: MainViewModel
    ) = traceSection("MainActivity.MainAppContent") {
        val navController = rememberNavController()
        val isSyncing by mainViewModel.isSyncing.collectAsStateWithLifecycle()
        val hasCompletedInitialSync by mainViewModel.hasCompletedInitialSync.collectAsStateWithLifecycle()
        val syncProgress by mainViewModel.syncProgress.collectAsStateWithLifecycle()

        val context = LocalContext.current
        LaunchedEffect(Unit) {
            mainViewModel.syncFailed.collect {
                Toast.makeText(
                    context,
                    context.getString(R.string.sync_failed_toast),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        val isMediaControllerReady by playerViewModel.isMediaControllerReady.collectAsStateWithLifecycle()
        
        val pendingPlaylistNav by _pendingPlaylistNavigation.collectAsStateWithLifecycle()
        var processedPlaylistId by remember { mutableStateOf<String?>(null) }
        
        LaunchedEffect(pendingPlaylistNav, isMediaControllerReady) {
            val playlistId = pendingPlaylistNav
            if (playlistId != null && playlistId != processedPlaylistId && isMediaControllerReady) {
                processedPlaylistId = playlistId
                var success = false
                var attempts = 0
                while (!success && attempts < 50) {
                    try {
                        success = navController.navigateSafely(Screen.PlaylistDetail.createRoute(playlistId))
                        if (success) {
                            _pendingPlaylistNavigation.value = null
                        } else {
                            delay(100)
                            attempts++
                        }
                    } catch (e: IllegalArgumentException) {
                        delay(100)
                        attempts++
                    }
                }
            } else if (playlistId == null) {
                processedPlaylistId = null
            }
        }

        val pendingUpdatesNav by _pendingUpdatesNavigation.collectAsStateWithLifecycle()
        LaunchedEffect(pendingUpdatesNav) {
            if (!pendingUpdatesNav) return@LaunchedEffect
            // The NavHost may not be attached yet when the activity is cold-started from the notification.
            repeat(50) {
                if (navController.navigateSafely(Screen.Updates.route)) {
                    _pendingUpdatesNavigation.value = false
                    return@LaunchedEffect
                }
                delay(100)
            }
            _pendingUpdatesNavigation.value = false
        }

        var canShowLoadingIndicator by remember { mutableStateOf(false) }
        var loadingShownTimestamp by remember { mutableStateOf(0L) }
        val minimumDisplayDuration = 1500L

        val shouldPotentiallyShowLoading = isSyncing && !hasCompletedInitialSync

        LaunchedEffect(shouldPotentiallyShowLoading) {
            if (shouldPotentiallyShowLoading) {
                delay(300L)
                if (mainViewModel.isSyncing.value && !mainViewModel.hasCompletedInitialSync.value) {
                    canShowLoadingIndicator = true
                    loadingShownTimestamp = System.currentTimeMillis()
                }
            } else {
                if (canShowLoadingIndicator && loadingShownTimestamp > 0) {
                    val elapsed = System.currentTimeMillis() - loadingShownTimestamp
                    val remaining = minimumDisplayDuration - elapsed
                    if (remaining > 0) {
                        delay(remaining)
                    }
                }
                canShowLoadingIndicator = false
                loadingShownTimestamp = 0L
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            MainUI(playerViewModel, navController)

            if (canShowLoadingIndicator) {
                LoadingOverlay(syncProgress)
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Composable
    private fun MainUI(
        playerViewModel: PlayerViewModel,
        navController: NavHostController
    ) = traceSection("MainActivity.MainUI") {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        var isSearchBarActive by rememberSaveable { mutableStateOf(false) }
        val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
        val useNavigationRail =
            windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

        val routesWithHiddenNavigationBar = remember {
            setOf(
                Screen.Settings.route,
                Screen.Accounts.route,
                Screen.PlaylistDetail.route,
                Screen.DailyMixScreen.route,
                Screen.RecentlyPlayed.route,
                Screen.GenreDetail.route,
                Screen.AlbumDetail.route,
                Screen.ArtistDetail.route,
                Screen.DJSpace.route,
                Screen.NavBarStyleSettings.route,
                Screen.NowPlayingSettings.route,
                Screen.BlurSettings.route,
                Screen.ShuffleModeSettings.route,
                Screen.PlaylistImport.route,
                Screen.About.route,
                Screen.Licenses.route,
                Screen.Stats.route,
                Screen.Radio.route,
                Screen.Recap.route,
                Screen.RecapHub.route,
                Screen.EditTransition.route,
                Screen.Experimental.route,
                Screen.LyricsSettings.route,
                Screen.ArtistSettings.route,
                Screen.Equalizer.route,
                Screen.AdvancedAudio.route,
                Screen.HeadphoneCorrection.route,
                Screen.SettingsCategory.route,
                Screen.DelimiterConfig.route,
                Screen.PaletteStyle.route,
                Screen.CollageSettings.route,
                Screen.RecentlyPlayed.route,
                Screen.DeviceCapabilities.route,
                Screen.EasterEgg.route,
                Screen.WordDelimiterConfig.route,
                Screen.ExcludedDirectories.route,
                Screen.AudioBookmarks.route,
                Screen.AudioBookmarkFolder.route,
                Screen.Updates.route
            )
        }
        val shouldHideNavigationBar by remember(currentRoute, isSearchBarActive) {
            derivedStateOf {
                if (currentRoute == Screen.Search.route && isSearchBarActive) {
                    true
                } else {
                    currentRoute?.let { route ->
                        routesWithHiddenNavigationBar.any { hiddenRoute ->
                            if (hiddenRoute.contains("{")) {
                                route.startsWith(hiddenRoute.substringBefore("{"))
                            } else {
                                route == hiddenRoute
                            }
                        }
                    } ?: false
                }
            }
        }

        val navBarStyle by playerViewModel.navBarStyle.collectAsStateWithLifecycle()
        val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
        val navBarCornerRadiusRaw by playerViewModel.navBarCornerRadius.collectAsStateWithLifecycle()
        val navBarCornerRadius = sanitizeNavBarCornerRadius(navBarCornerRadiusRaw)
        val useSmoothCorners by playerViewModel.useSmoothCorners.collectAsStateWithLifecycle()
        val isMiniPlayerDismissing by playerViewModel.isMiniPlayerDismissing.collectAsStateWithLifecycle()
        val hapticsEnabled by playerViewModel.hapticsEnabled.collectAsStateWithLifecycle()
        val rootView = LocalView.current
        val platformHapticFeedback = LocalHapticFeedback.current
        val appHapticsConfig = remember(hapticsEnabled) {
            AppHapticsConfig(enabled = hapticsEnabled)
        }
        val scopedHapticFeedback = remember(platformHapticFeedback, appHapticsConfig.enabled) {
            if (appHapticsConfig.enabled) platformHapticFeedback else NoOpHapticFeedback
        }

        val systemNavBarInset = sanitizeNavigationBarBottomInset(
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        )

        LaunchedEffect(hapticsEnabled, rootView) {
            rootView.isHapticFeedbackEnabled = hapticsEnabled
            rootView.rootView?.isHapticFeedbackEnabled = hapticsEnabled
        }

        val horizontalPadding = if (navBarStyle == NavBarStyle.DEFAULT) {
            if (systemNavBarInset > 30.dp) 14.dp else systemNavBarInset
        } else {
            0.dp
        }
        val animatedBottomBarPadding by animateDpAsState(
            targetValue = if (navBarStyle == NavBarStyle.FULL_WIDTH) 0.dp else systemNavBarInset,
            animationSpec = tween(400),
            label = "BottomBarPadding"
        )
        val bottomBarPadding = animatedBottomBarPadding
        val navBarHeight = resolveNavBarSurfaceHeight(navBarStyle, systemNavBarInset, navBarCompactMode)
        val navBarOccupiedHeight = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode, useNavigationRail)
        val navBarVisibilityProgressState = animateFloatAsState(
            targetValue = if (shouldHideNavigationBar) 0f else 1f,
            animationSpec = tween(
                durationMillis = 220,
                easing = LinearOutSlowInEasing
            ),
            label = "NavBarVisibilityProgress"
        )
        val shouldRenderNavigationBar by remember(shouldHideNavigationBar, navBarVisibilityProgressState) {
            derivedStateOf {
                !shouldHideNavigationBar || navBarVisibilityProgressState.value > 0.01f
            }
        }
        val isNavBarEffectivelyHidden by remember(shouldHideNavigationBar, navBarVisibilityProgressState, useNavigationRail) {
            derivedStateOf {
                useNavigationRail || (shouldHideNavigationBar && navBarVisibilityProgressState.value <= 0.01f)
            }
        }

        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val scope = rememberCoroutineScope()

        LaunchedEffect(userPreferencesRepository) {
            userPreferencesRepository.clearDeprecatedPlayerSheetPreference()
        }

        val showScrollbar by userPreferencesRepository.showScrollbarFlow.collectAsStateWithLifecycle(initialValue = true)

        CompositionLocalProvider(
            LocalAppHapticsConfig provides appHapticsConfig,
            LocalHapticFeedback provides scopedHapticFeedback,
            LocalShowScrollbar provides showScrollbar
        ) {
            val sidebarShortcuts by userPreferencesRepository.sidebarShortcutsFlow
                .collectAsStateWithLifecycle(initialValue = SidebarShortcutKeys.DEFAULT)
            AppSidebarDrawer(
                drawerState = drawerState,
                selectedRoute = currentRoute ?: Screen.Home.route,
                enabledShortcuts = sidebarShortcuts,
                onShortcutsChanged = { shortcuts ->
                    scope.launch { userPreferencesRepository.setSidebarShortcuts(shortcuts) }
                },
                onDestinationSelected = { destination ->
                    scope.launch {
                        drawerState.animateTo(
                            targetValue = DrawerValue.Closed,
                            anim = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                    when (destination) {
                        DrawerDestination.Home -> navController.navigateSafely(Screen.Home.route) {
                            popUpTo(Screen.Home.route) { inclusive = true }
                        }
                        DrawerDestination.Radio -> navController.navigateSafely(Screen.Radio.route)
                        DrawerDestination.Stats -> navController.navigateSafely(Screen.Stats.route)
                        DrawerDestination.Equalizer -> navController.navigateSafely(Screen.Equalizer.route)
                        DrawerDestination.Bookmarks -> navController.navigateSafely(Screen.AudioBookmarks.route)
                        DrawerDestination.Settings -> navController.navigateSafely(Screen.Settings.route)
                    }
                }
        ) {
            val railVisible = useNavigationRail && !shouldHideNavigationBar
            val animatedRailContentCornerRadius by animateDpAsState(
                targetValue = if (railVisible) navBarCornerRadius.dp else 0.dp,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "ScaffoldCornerRadiusForRail"
            )
            val animatedRailOffset by animateDpAsState(
                targetValue = if (railVisible) 80.dp else 0.dp,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "MiniPlayerRailOffset"
            )

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val containerHeight = this.maxHeight
                val containerWidth = this.maxWidth
                val screenHeightPx = remember(containerHeight, density) {
                    with(density) { containerHeight.toPx() }
                }

                val showPlayerContentInitially by remember {
                    playerViewModel.stablePlayerState
                        .map { it.currentSong?.id != null }
                        .distinctUntilChanged()
                }.collectAsStateWithLifecycle(initialValue = false)
                // The recap story is full screen; its own Play button closes it so the
                // player shows up again.
                val routesWithHiddenMiniPlayer = remember {
                    // The nav bar style screen draws its own stand-in mini player in the preview.
                    setOf(Screen.NavBarStyleSettings.route, Screen.Recap.route)
                }
                val shouldHideMiniPlayer = currentRoute in routesWithHiddenMiniPlayer

                val miniPlayerH = with(density) { MiniPlayerHeight.toPx() }
                val totalSheetHeightWhenContentCollapsedPx = if (showPlayerContentInitially && !shouldHideMiniPlayer) miniPlayerH else 0f
                val spacerPx = with(density) { MiniPlayerBottomSpacer.toPx() }

                val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
                val playerExpansionBlurActive = blurPreferences.playerExpansionBlurActive &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                // Read only in the draw and layer phases below, so a back gesture never
                // recomposes this tree.
                val playerSheetState = playerViewModel.sheetState.collectAsStateWithLifecycle()
                val predictiveBackCollapseFraction =
                    playerViewModel.predictiveBackCollapseFraction.collectAsStateWithLifecycle()
                val expansionBlurCache = remember { BlurEffectCache() }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (playerExpansionBlurActive) {
                                Modifier
                                    .drawWithContent {
                                        // Once the player is settled fully open it covers this
                                        // tree, so skip re-running the blur for content that
                                        // cannot be seen. Any drag or back gesture draws again.
                                        val fullyCovered =
                                            playerSheetState.value == PlayerSheetState.EXPANDED &&
                                                predictiveBackCollapseFraction.value <= 0f &&
                                                playerViewModel.playerContentExpansionFraction.value >= 0.999f
                                        if (!fullyCovered) drawContent()
                                    }
                                    .graphicsLayer {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            val fraction = (
                                                playerViewModel.playerContentExpansionFraction.value *
                                                    (1f - predictiveBackCollapseFraction.value)
                                                ).coerceIn(0f, 1f)
                                            // 2px steps: the cached RenderEffect is rebuilt only
                                            // when the blur crosses a step.
                                            val quantizedPx = (fraction * PlayerExpansionBlurMaxPx / 2f).roundToInt() * 2f
                                            renderEffect = expansionBlurCache.get(quantizedPx)
                                        }
                                    }
                            } else {
                                Modifier
                            }
                        )
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    if (useNavigationRail) {
                        AnimatedVisibility(
                            visible = !shouldHideNavigationBar,
                            enter = expandHorizontally(
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                            ) + fadeIn(animationSpec = tween(180)),
                            exit = shrinkHorizontally(
                                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                            ) + fadeOut(animationSpec = tween(140))
                        ) {
                            val onSearchIconDoubleTap = remember(playerViewModel) {
                                { playerViewModel.onSearchNavIconDoubleTapped() }
                            }
                            PlayerNavigationRail(
                                navController = navController,
                                navItems = MainNavItems,
                                currentRoute = currentRoute,
                                onSearchIconDoubleTap = onSearchIconDoubleTap
                            )
                        }
                    }

                    Scaffold(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (useNavigationRail) {
                                    Modifier.clip(
                                        RoundedCornerShape(
                                            topStart = animatedRailContentCornerRadius,
                                            bottomStart = animatedRailContentCornerRadius
                                        )
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                bottomBar = {
                    // Reserves the bar's height for innerPadding; the bar itself is drawn above
                    // the player sheet further down.
                    if (!useNavigationRail && shouldRenderNavigationBar) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(navBarOccupiedHeight)
                        )
                    }
                }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AppNavigation(
                            playerViewModel = playerViewModel,
                            navController = navController,
                            paddingValues = innerPadding,
                            userPreferencesRepository = userPreferencesRepository,
                            onSearchBarActiveChange = { isSearchBarActive = it },
                            onOpenSidebar = {
                                scope.launch {
                                    drawerState.animateTo(
                                        targetValue = DrawerValue.Open,
                                        anim = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                            }
                        )

                        val dismissUndoBarSlice by remember {
                            playerViewModel.playerUiState
                                .map { state ->
                                    DismissUndoBarSlice(
                                        isVisible = state.showDismissUndoBar,
                                        durationMillis = state.undoBarVisibleDuration
                                    )
                                }
                                .distinctUntilChanged()
                        }.collectAsStateWithLifecycle(initialValue = DismissUndoBarSlice())
                        val onUndoDismissPlaylist = remember(playerViewModel) {
                            { playerViewModel.undoDismissPlaylist() }
                        }
                        val onCloseDismissUndoBar = remember(playerViewModel) {
                            { playerViewModel.hideDismissUndoBar() }
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = dismissUndoBarSlice.isVisible,
                            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerBottomSpacer)
                                .padding(horizontal = horizontalPadding)
                        ) {
                            DismissUndoBar(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(MiniPlayerHeight)
                                    .padding(horizontal = 14.dp),
                                onUndo = onUndoDismissPlaylist,
                                onClose = onCloseDismissUndoBar,
                                durationMillis = dismissUndoBarSlice.durationMillis
                            )
                        }

                        val embeddedLyricsIssue by playerViewModel.embeddedLyricsIssue.collectAsStateWithLifecycle()
                        embeddedLyricsIssue?.let { issue ->
                            EmbeddedLyricsIssueDialog(
                                issue = issue,
                                onUseOnline = playerViewModel::useOnlineLyricsForUnreadableEmbedded,
                                onKeepEmbedded = playerViewModel::keepEmbeddedLyricsOnly,
                                onDismiss = playerViewModel::dismissEmbeddedLyricsIssue
                            )
                        }

                        NavidromeFavoriteLinkPromptHost()

                        SmartMixHost(
                            playerViewModel = playerViewModel,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerHeight)
                                .padding(horizontal = horizontalPadding)
                        )
                    }
                }
                }

                // Overlay the dim scrim and player sheet above both the navigation rail and main
                // scaffold so expanding Now Playing covers the full window smoothly without
                // unmounting the rail or shifting layout width mid-transition.
                val isExpandedOrExpanding by remember {
                    derivedStateOf {
                        playerViewModel.playerContentExpansionFraction.value > 0.01f
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = isExpandedOrExpanding,
                    enter = fadeIn(animationSpec = tween(durationMillis = 350)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 350)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerLowest.copy(
                                    alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.35f else 0.6f
                                )
                            )
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    playerViewModel.collapsePlayerSheet()
                                }
                            }
                    )
                }

                val miniPlayerWidth = 460.dp
                val miniPlayerPaddingStart: Dp
                val miniPlayerPaddingEnd: Dp
                if (useNavigationRail) {
                    val contentWidth = (containerWidth - animatedRailOffset).coerceAtLeast(0.dp)
                    val centeredPadding = maxOf(12.dp, (contentWidth - miniPlayerWidth) / 2)
                    miniPlayerPaddingStart = animatedRailOffset + centeredPadding
                    miniPlayerPaddingEnd = centeredPadding
                } else {
                    miniPlayerPaddingStart = horizontalPadding
                    miniPlayerPaddingEnd = horizontalPadding
                }

                PlayerSheetHost(
                    playerViewModel = playerViewModel,
                    screenHeightPx = screenHeightPx,
                    collapsedContentHeightPx = totalSheetHeightWhenContentCollapsedPx,
                    spacerPx = spacerPx,
                    useNavigationRail = useNavigationRail,
                    systemNavBarInset = systemNavBarInset,
                    navBarOccupiedHeight = navBarOccupiedHeight,
                    navBarVisibilityProgressState = navBarVisibilityProgressState,
                    collapsedStateHorizontalPadding = miniPlayerPaddingStart,
                    collapsedStateHorizontalPaddingStart = miniPlayerPaddingStart,
                    collapsedStateHorizontalPaddingEnd = miniPlayerPaddingEnd,
                    hideMiniPlayer = shouldHideMiniPlayer,
                    containerHeight = containerHeight,
                    containerWidth = containerWidth,
                    navController = navController,
                    isNavBarHidden = isNavBarEffectivelyHidden
                )

                // Phones draw the bottom bar here, above the player sheet. The sheet's container
                // spans the strip below the mini player, so in the Scaffold's bottomBar slot the
                // navigation items sat under it and never received taps (#272).
                if (!useNavigationRail && shouldRenderNavigationBar) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        val currentSongId by remember {
                            playerViewModel.stablePlayerState
                                .map { it.currentSong?.id }
                                .distinctUntilChanged()
                        }.collectAsStateWithLifecycle(initialValue = null)
                        val showPlayerContentArea = currentSongId != null
                        val navBarElevation = 3.dp

                        val animatedNavBarCornerRadius = animateDpAsState(
                            targetValue = navBarCornerRadius.dp,
                            animationSpec = tween(400),
                            label = "NavBarCornerRadius"
                        )

                        val animatedDefaultTopCornerRadius = animateDpAsState(
                            targetValue = if (showPlayerContentArea && !isMiniPlayerDismissing) 10.dp else navBarCornerRadius.dp,
                            animationSpec = tween(400),
                            label = "NavBarDefaultTopCornerRadius"
                        )

                        var componentHeightPx by remember { mutableStateOf(0) }
                        val shadowOverflowPx = remember(navBarElevation, density) {
                            with(density) { (navBarElevation * 8).toPx() }
                        }
                        val bottomBarPaddingPx = remember(bottomBarPadding, density) {
                            with(density) { bottomBarPadding.toPx() }
                        }
                        val navBarElevationPx = remember(navBarElevation, density) {
                            with(density) { navBarElevation.toPx() }
                        }
                        val navBarShapeCache = remember { NavBarShapeCache() }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(navBarOccupiedHeight)
                                .clipToBounds()
                        ) {
                            val onSearchIconDoubleTap = remember(playerViewModel) {
                                { playerViewModel.onSearchNavIconDoubleTapped() }
                            }

                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(bottom = bottomBarPadding)
                                    .onSizeChanged { componentHeightPx = it.height }
                                    .graphicsLayer {
                                        val expansionHide = if (showPlayerContentArea) {
                                            playerViewModel.playerContentExpansionFraction.value.coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                        val routeHide = (1f - navBarVisibilityProgressState.value).coerceIn(0f, 1f)
                                        val hideFraction = maxOf(expansionHide, routeHide)
                                        translationY = (componentHeightPx + shadowOverflowPx + bottomBarPaddingPx) * hideFraction
                                        alpha = 1f
                                    }
                                    .height(navBarHeight)
                                    .padding(horizontal = horizontalPadding)
                                    .graphicsLayer {
                                        val fraction = playerViewModel.playerContentExpansionFraction.value
                                        val topDp = when {
                                            navBarStyle == NavBarStyle.DEFAULT -> animatedDefaultTopCornerRadius.value
                                            navBarStyle == NavBarStyle.FULL_WIDTH -> lerp(navBarCornerRadius.dp, 26.dp, fraction)
                                            showPlayerContentArea -> if (fraction < 0.2f) {
                                                lerp(navBarCornerRadius.dp, 26.dp, (fraction / 0.2f).coerceIn(0f, 1f))
                                            } else {
                                                26.dp
                                            }
                                            else -> navBarCornerRadius.dp
                                        }
                                        val bottomDp = when (navBarStyle) {
                                            NavBarStyle.FULL_WIDTH -> 0.dp
                                            else -> animatedNavBarCornerRadius.value
                                        }
                                        shape = navBarShapeCache.get(this, topDp.toPx(), bottomDp.toPx(), useSmoothCorners)
                                        clip = true
                                        shadowElevation = navBarElevationPx
                                    },
                                color = NavigationBarDefaults.containerColor
                            ) {
                                PlayerInternalNavigationBar(
                                    navController = navController,
                                    navItems = MainNavItems,
                                    currentRoute = currentRoute,
                                    navBarStyle = navBarStyle,
                                    compactMode = navBarCompactMode,
                                    bottomBarPadding = bottomBarPadding,
                                    onSearchIconDoubleTap = onSearchIconDoubleTap,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun LoadingOverlay(syncProgress: SyncProgress) {
        val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
            targetValue = syncProgress.progress,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessLow
            ),
            label = "SyncProgressAnimation"
        )
        
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f))
                .clickable(enabled = false, onClick = {}),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                CircularWavyProgressIndicator()
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.sync_preparing_library),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                
                if (syncProgress.hasProgress) {
                    Spacer(modifier = Modifier.height(16.dp))
                    androidx.compose.material3.LinearWavyProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.sync_scanned_count,
                            syncProgress.currentCount,
                            syncProgress.totalCount
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }


    @Composable
    private fun PlayerSheetHost(
        playerViewModel: PlayerViewModel,
        screenHeightPx: Float,
        collapsedContentHeightPx: Float,
        spacerPx: Float,
        useNavigationRail: Boolean,
        systemNavBarInset: Dp,
        navBarOccupiedHeight: Dp,
        navBarVisibilityProgressState: State<Float>,
        collapsedStateHorizontalPadding: Dp,
        collapsedStateHorizontalPaddingStart: Dp,
        collapsedStateHorizontalPaddingEnd: Dp,
        hideMiniPlayer: Boolean,
        containerHeight: Dp,
        containerWidth: Dp,
        navController: NavHostController,
        isNavBarHidden: Boolean
    ) {
        val density = LocalDensity.current
        val visibleNavBarOccupiedHeight = navBarOccupiedHeight * navBarVisibilityProgressState.value
        val bottomMargin = if (useNavigationRail) {
            systemNavBarInset
        } else if (visibleNavBarOccupiedHeight > systemNavBarInset) {
            visibleNavBarOccupiedHeight
        } else {
            systemNavBarInset
        }
        val bottomMarginPx = with(density) { bottomMargin.toPx() }
        val sheetCollapsedTargetY = calculatePlayerSheetCollapsedTargetY(
            containerHeightPx = screenHeightPx,
            collapsedContentHeightPx = collapsedContentHeightPx,
            bottomMarginPx = bottomMarginPx,
            bottomSpacerPx = spacerPx
        )
        UnifiedPlayerSheetV2(
            playerViewModel = playerViewModel,
            sheetCollapsedTargetY = sheetCollapsedTargetY,
            collapsedStateHorizontalPadding = collapsedStateHorizontalPadding,
            collapsedStateHorizontalPaddingStart = collapsedStateHorizontalPaddingStart,
            collapsedStateHorizontalPaddingEnd = collapsedStateHorizontalPaddingEnd,
            hideMiniPlayer = hideMiniPlayer,
            containerHeight = containerHeight,
            containerWidth = containerWidth,
            navController = navController,
            isNavBarHidden = isNavBarHidden
        )
    }

    override fun onStart() {
        super.onStart()
        LogUtils.d(this, "onStart")
        playerViewModel.onMainActivityStart()
    }

    override fun onStop() {
        super.onStop()
        LogUtils.d(this, "onStop")
    }

    override fun onResume() {
        super.onResume()
    }

    // configChanges keeps this activity alive across fold/unfold, so re-check the phone lock here.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        PhoneOrientationPolicy.apply(this)
    }


}

/**
 * Returns a cached Shape instance for a quantized (top, bottom) radius pair.
 * Because the instance identity is stable while the radii don't move past a
 * sub-pixel threshold, the graphics layer reuses its cached Outline between
 * frames and only re-clips when the radius actually changes.
 */
private class NavBarShapeCache {
    private var lastTopPx: Float = Float.NaN
    private var lastBottomPx: Float = Float.NaN
    private var lastSmooth: Boolean = true
    private var cached: androidx.compose.ui.graphics.Shape = RectangleShape

    fun get(
        density: androidx.compose.ui.unit.Density,
        topPx: Float,
        bottomPx: Float,
        smooth: Boolean
    ): androidx.compose.ui.graphics.Shape {
        if (smooth == lastSmooth &&
            !lastTopPx.isNaN() &&
            kotlin.math.abs(topPx - lastTopPx) < 0.5f &&
            kotlin.math.abs(bottomPx - lastBottomPx) < 0.5f
        ) {
            return cached
        }
        lastTopPx = topPx
        lastBottomPx = bottomPx
        lastSmooth = smooth
        cached = with(density) {
            DynamicSmoothCornerShape(
                useSmoothCorners = smooth,
                topRadius = topPx.toDp(),
                bottomRadius = bottomPx.toDp()
            )
        }
        return cached
    }
}

/**
 * Fixed-radius corner shape. Swaps AbsoluteSmoothCornerShape for a plain
 * RoundedCornerShape when smooth corners are disabled in settings. The radius
 * values are identical in both branches, so the animated radius behavior is
 * unchanged regardless of which delegate is active. The resulting Outline is
 * cached per (size, layoutDirection) so repeated draws are cheap.
 */
private class DynamicSmoothCornerShape(
    private val useSmoothCorners: Boolean,
    private val topRadius: androidx.compose.ui.unit.Dp,
    private val bottomRadius: androidx.compose.ui.unit.Dp
) : androidx.compose.ui.graphics.Shape {

    private var cachedSize: androidx.compose.ui.geometry.Size =
        androidx.compose.ui.geometry.Size.Unspecified
    private var cachedLayoutDirection: androidx.compose.ui.unit.LayoutDirection? = null
    private var cachedOutline: androidx.compose.ui.graphics.Outline? = null

    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        cachedOutline?.let {
            if (cachedSize == size && cachedLayoutDirection == layoutDirection) return it
        }

        val delegate: androidx.compose.ui.graphics.Shape = if (useSmoothCorners) {
            AbsoluteSmoothCornerShape(
                cornerRadiusTL = topRadius,
                smoothnessAsPercentTL = 60,
                cornerRadiusTR = topRadius,
                smoothnessAsPercentTR = 60,
                cornerRadiusBL = bottomRadius,
                smoothnessAsPercentBL = 60,
                cornerRadiusBR = bottomRadius,
                smoothnessAsPercentBR = 60
            )
        } else {
            RoundedCornerShape(
                topStart = topRadius,
                topEnd = topRadius,
                bottomEnd = bottomRadius,
                bottomStart = bottomRadius
            )
        }

        return delegate.createOutline(size, layoutDirection, density).also {
            cachedSize = size
            cachedLayoutDirection = layoutDirection
            cachedOutline = it
        }
    }
}
