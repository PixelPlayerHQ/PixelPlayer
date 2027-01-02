package com.pixel.player

import com.pixel.player.presentation.navigation.navigateSafely

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import com.pixel.player.utils.traceSection
import android.app.SearchManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.ViewTreeObserver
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
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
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
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import com.pixel.player.presentation.components.halfResolutionBlur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import kotlin.math.roundToInt

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pixel.player.presentation.components.rememberAppMultiplePermissionsState
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.ExpressiveNavBarPreferences
import com.pixel.player.data.preferences.ExpressiveNavBarPreferencesRepository
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.data.preferences.sanitizeNavBarCornerRadius
import com.pixel.player.data.preferences.SidebarShortcutKeys
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.MusicService
import com.pixel.player.data.service.auto.AutoMediaBrowseTree
import com.pixel.player.data.service.auto.AutoVoiceRequest
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.data.worker.SyncProgress
import com.pixel.player.presentation.components.AllFilesAccessDialog
import com.pixel.player.presentation.components.AppSidebarDrawer
import com.pixel.player.presentation.components.CrashReportDialog
import com.pixel.player.presentation.components.DeferredPaddingValues
import com.pixel.player.presentation.components.BulkTagEditStatus
import com.pixel.player.presentation.components.DismissUndoBar
import com.pixel.player.presentation.components.DrawerDestination
import com.pixel.player.presentation.components.EmbeddedLyricsIssueDialog
import com.pixel.player.presentation.components.ExpressiveNavBarDockedHeight
import com.pixel.player.presentation.components.ExpressiveNavBarDrop
import com.pixel.player.presentation.components.ExpressiveNavBarHeight
import com.pixel.player.presentation.components.ExpressiveNavBarMiniPlayerDrop
import com.pixel.player.presentation.components.ExpressiveNavBarMiniPlayerShift
import com.pixel.player.presentation.components.ExpressiveNavBarSideGap
import com.pixel.player.presentation.components.InterruptedSongEditor
import com.pixel.player.presentation.components.BottomSheetBlurHost
import com.pixel.player.presentation.components.LocalSheetContentBlur
import com.pixel.player.presentation.components.blurRadiusInside
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.navidrome.favorites.NavidromeFavoriteLinkPromptHost
import com.pixel.player.presentation.components.MiniPlayerBottomSpacer
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.NavBarBackdropTintAlpha
import com.pixel.player.presentation.components.NavBarCollapseMode
import com.pixel.player.presentation.components.NavBarLayout
import com.pixel.player.presentation.components.NavigationRailWidth
import com.pixel.player.presentation.components.NoNavBarDock
import com.pixel.player.presentation.components.PlayerInternalNavigationBar
import com.pixel.player.presentation.components.PlayerNavigationRail
import com.pixel.player.presentation.components.SmartMixHost
import com.pixel.player.presentation.components.UnifiedPlayerSheetV2
import com.pixel.player.presentation.components.calculatePlayerSheetCollapsedTargetY
import com.pixel.player.presentation.components.expressiveNavBarBounds
import com.pixel.player.presentation.components.focusReachableWhile
import com.pixel.player.presentation.components.navBarBackdrop
import com.pixel.player.presentation.components.rememberNavBarBackdrop
import com.pixel.player.presentation.components.rememberNavBarDock
import com.pixel.player.presentation.components.resolveNavBarBottomGap
import com.pixel.player.presentation.components.resolveNavBarMessageDrop
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import com.pixel.player.presentation.components.resolveNavBarSurfaceHeight
import com.pixel.player.presentation.components.sanitizeNavigationBarBottomInset
import com.pixel.player.presentation.components.scoped.CardShadowShape
import com.pixel.player.presentation.components.scoped.PlayerCardClipShape
import com.pixel.player.presentation.components.scoped.PlayerCardCorners
import com.pixel.player.presentation.components.scoped.collapsedCardSidePadding
import com.pixel.player.presentation.navigation.AppNavigation
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.components.WhatsNewDialog
import com.pixel.player.presentation.resume.LongAudioResumePromptHost
import com.pixel.player.presentation.screens.SetupScreen
import com.pixel.player.presentation.screens.shouldShowSetup
import com.pixel.player.presentation.viewmodel.AppTheme
import com.pixel.player.presentation.viewmodel.MainViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.splash.PixelPlayerSplash
import com.pixel.player.presentation.splash.PixelPlayerSplashState
import com.pixel.player.ui.theme.PixelPlayerTheme
import com.pixel.player.ui.theme.applySystemBarIcons
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.LocalUseSmoothCorners
import com.pixel.player.utils.CrashHandler
import com.pixel.player.utils.InterfaceScale
import com.pixel.player.utils.LogUtils
import com.pixel.player.utils.PhoneOrientationPolicy
import com.pixel.player.utils.audioReadPermission
import com.pixel.player.utils.shouldKeepScreenAwake
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.pixel.player.presentation.settings.icons.AppIconSwitcher
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import com.pixel.player.presentation.utils.AppHapticsConfig
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.LocalCoveredByPlayer
import com.pixel.player.presentation.utils.NoOpHapticFeedback
import com.pixel.player.utils.CrashLogData
import javax.annotation.concurrent.Immutable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.combine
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

/** The mini player stays this narrow, centred, next to a navigation rail. */
private val MiniPlayerMaxWidth = 460.dp

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private companion object {
        /** Also true when only playback kept the process alive after the app was closed. */
        var wasOpenedInThisProcess = false
    }

    private val playerViewModel: PlayerViewModel by viewModels()
    private val mainViewModel: MainViewModel by viewModels()
    /** The system splash waits for these two, so that the first frame shows the app. */
    private var isThemeKnown = false
    private var isFirstScreenComposed = false
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject
    lateinit var expressiveNavBarPreferences: dagger.Lazy<ExpressiveNavBarPreferencesRepository>
    @Inject
    lateinit var syncManager: dagger.Lazy<SyncManager>
    @Inject
    lateinit var autoMediaBrowseTree: dagger.Lazy<AutoMediaBrowseTree>
    @Inject
    lateinit var appIconSwitcher: dagger.Lazy<AppIconSwitcher>
    private val pendingRoute = PendingRoute()

    private val splashState = PixelPlayerSplashState()

    private val requestAllFilesAccessLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
    }

    @CallSuper
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(InterfaceScale.wrapActivityContext(newBase))
    }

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
        lifecycleScope.launch { appIconSwitcher.get().current().showInRecents(this@MainActivity) }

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

        lifecycleScope.launch {
            mainViewModel.appTheme.filterNotNull()
                .map { it.interfaceAppearance.scalePercent }
                .distinctUntilChanged()
                .collect { if (InterfaceScale.store(this@MainActivity, it)) recreate() }
        }

        val isBenchmarkMode = intent.isBenchmarkLaunch()

        // The animated splash plays when the app is opened in a new process, and never when a widget
        // or an opened file has already started the player, or when the user is on the way to
        // something, has turned animations off or a benchmark is timing startup.
        val playAnimatedSplash = savedInstanceState == null &&
            !wasOpenedInThisProcess &&
            !playerViewModel.isPlayerBuilt &&
            intent.isPlainLaunch() &&
            !isBenchmarkMode &&
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        wasOpenedInThisProcess = true
        // The animated splash covers the app while it loads. Without it the system splash has to.
        splashScreen.setKeepOnScreenCondition { !playAnimatedSplash && !(isThemeKnown && isFirstScreenComposed) }
        if (playAnimatedSplash) {
            // PixelPlayerSplash's first frame is the system splash's last one, so the system view
            // only needs a short fade to cover device-specific icon rendering differences.
            splashScreen.setOnExitAnimationListener { provider ->
                undoSplashSystemBars()
                // The app already shows this background underneath. With only the icon left, the
                // fade needs no layer the size of the screen.
                provider.view.background = null
                provider.view.forceHasOverlappingRendering(false)
                provider.view.animate()
                    .alpha(0f)
                    .setDuration(SYSTEM_SPLASH_HANDOFF_MS)
                    .withEndAction {
                        provider.remove()
                        undoSplashSystemBars()
                        splashState.systemSplashGone = true
                    }
                    .start()
            }
        }
        val shouldBenchmarkRebuildDatabase = intent.requestsBenchmarkRebuild()
        Timber.tag("PixelPlayerBenchmark").i(
            "onCreate benchmark=$isBenchmarkMode rebuildDatabase=$shouldBenchmarkRebuildDatabase"
        )
        if (shouldBenchmarkRebuildDatabase) {
            lifecycleScope.launch {
                userPreferencesRepository.setInitialSetupDone(true)
                Timber.tag("PixelPlayerBenchmark").i("Enqueueing benchmark database rebuild")
                syncManager.get().rebuildDatabase()
                delay(1_500L)
                playerViewModel.prepareBenchmarkPlayerFromLibrary()
            }
        }

        setContent {
            val systemDarkTheme = isSystemInDarkTheme()
            val loadedTheme by mainViewModel.appTheme.collectAsStateWithLifecycle()
            val appTheme = loadedTheme ?: AppTheme()
            val useDarkTheme = when (appTheme.mode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                else -> systemDarkTheme
            }
            val globalNowPlayingThemeEnabled = appTheme.nowPlayingThemeEnabled
            val appWideNowPlayingScheme = if (globalNowPlayingThemeEnabled) {
                playerViewModel.currentAlbumArtColorSchemePair.collectAsStateWithLifecycle().value
            } else {
                null
            }
            val isSetupComplete by mainViewModel.isSetupComplete.collectAsStateWithLifecycle()
            
            var showCrashReportDialog by remember { mutableStateOf(false) }
            var crashLogData by remember { mutableStateOf<CrashLogData?>(null) }
            
            val permissionState = rememberAppMultiplePermissionsState(
                permissions = remember { listOf(audioReadPermission) }
            )
            val showSetupScreen = shouldShowSetup(
                isSetupComplete = isSetupComplete,
                hasAudioPermission = permissionState.allPermissionsGranted,
                isBenchmark = isBenchmarkMode
            )
            SideEffect {
                isThemeKnown = loadedTheme != null
                if (showSetupScreen == true) isFirstScreenComposed = true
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
                themePreset = appTheme.preset,
                useSystemFont = appTheme.interfaceAppearance.useSystemFont,
                titleFont = appTheme.titleFont,
                variedAlbumTitles = appTheme.variedAlbumTitles
            ) {
                var showAnimatedSplash by remember { mutableStateOf(playAnimatedSplash) }
                var openedFromSetup by remember { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // The window behind follows the system theme, which can differ from the app's.
                        .background(
                            if (loadedTheme == null) Color.Transparent else MaterialTheme.colorScheme.background
                        )
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent { if (!splashState.hidesApp) drawContent() },
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground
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
                                                slideOutOfContainer(SlideDirection.Start, animationSpec = tween(450)) + fadeOut(animationSpec = tween(450))
                                    }
                                },
                                label = "SetupTransition"
                            ) { shouldShowSetup ->
                                val bottomSheetBlur by mainViewModel.bottomSheetBlur.collectAsStateWithLifecycle()
                                BottomSheetBlurHost(isEnabled = bottomSheetBlur) {
                                    if (shouldShowSetup) {
                                        LaunchedEffect(Unit) { openedFromSetup = true }
                                        SetupScreen(onSetupComplete = {
                                        })
                                    } else {
                                        MainAppContent(playerViewModel, mainViewModel, openedFromSetup)
                                    }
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
                            state = splashState,
                            isAppReady = loadedTheme != null && showSetupScreen != null,
                            onFinished = { showAnimatedSplash = false }
                        )
                    }
                }
            }
        }
        doOnFirstDraw {
            (application as? PixelPlayerApplication)?.onFirstFrame()
            playerViewModel.connectToSession()
        }
        pendingRoute.restoreFrom(savedInstanceState)
        if (intent.isNewRequest(savedInstanceState)) handleIntent(intent)
    }

    /**
     * On Android 12 and 12L core-splashscreen gives the window the bar colors and icons of the XML
     * theme, both when the system splash exits and when its view is removed.
     */
    @Suppress("DEPRECATION")
    private fun undoSplashSystemBars() {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.applySystemBarIcons()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingRoute.saveTo(outState)
    }

    /**
     * Runs [action] once the window has been drawn. A pre-draw does not tell that: the system
     * splash cancels the draw after it for as long as it stays.
     */
    private fun doOnFirstDraw(action: () -> Unit) {
        val decorView = window.decorView
        decorView.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            private var isDrawn = false

            override fun onDraw() {
                if (isDrawn) return
                isDrawn = true
                // A listener cannot be removed during the draw it is called for.
                decorView.post {
                    decorView.viewTreeObserver.removeOnDrawListener(this)
                    action()
                }
            }
        })
    }

    /** Any touch or key means the user has moved on from the tap that asked for the player. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        playerViewModel.cancelFullPlayerRequest()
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
                intent.getStringExtra(MainActivityIntentContract.EXTRA_PLAYLIST_ID)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { playlistId -> pendingRoute.request(Screen.PlaylistDetail.createRoute(playlistId)) }
                intent.action = null
            }

            intent.action == MainActivityIntentContract.ACTION_OPEN_UPDATES -> {
                pendingRoute.request(Screen.Updates.route)
                intent.action = null
            }

            intent.action == MainActivityIntentContract.ACTION_OPEN_DOWNLOADS -> {
                pendingRoute.request(Screen.CloudDownloads.createRoute())
                intent.action = null
            }

            intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                playFromVoiceSearch(intent)
                intent.action = null
            }

            intent.getBooleanExtra("ACTION_SHOW_PLAYER", false) -> {
                playerViewModel.requestFullPlayer()
                intent.removeExtra("ACTION_SHOW_PLAYER")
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
                     intent.getParcelableExtra("song", com.pixel.player.data.model.Song::class.java)?.let { song ->
                         playerViewModel.playSong(song)
                     }
                } else {
                     @Suppress("DEPRECATION")
                     intent.getParcelableExtra<com.pixel.player.data.model.Song>("song")?.let { song ->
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
            val queue = autoMediaBrowseTree.get().voiceQueue(request)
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
        mainViewModel: MainViewModel,
        openedFromSetup: Boolean
    ) = traceSection("MainActivity.MainAppContent") {
        val navController = rememberNavController()
        val isSyncing by mainViewModel.isSyncing.collectAsStateWithLifecycle()
        val hasCompletedInitialSync by mainViewModel.hasCompletedInitialSync.collectAsStateWithLifecycle()
        val isLibraryEmpty by mainViewModel.isLibraryEmpty.collectAsStateWithLifecycle()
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
        LaunchedEffect(Unit) {
            if (userPreferencesRepository.consumeSettingsResetNotice()) {
                Toast.makeText(context, R.string.settings_reset_toast, Toast.LENGTH_LONG).show()
            }
        }

        val requestedRoute by pendingRoute.route.collectAsStateWithLifecycle()
        LaunchedEffect(requestedRoute) {
            val route = requestedRoute ?: return@LaunchedEffect
            // The NavHost may not be attached yet on a cold start.
            while (!this@MainActivity.withStarted { navController.navigateSafely(route) }) {
                delay(100)
            }
            pendingRoute.clear(route)
            // The app may come back with the full player open, which would cover the page.
            playerViewModel.collapsePlayerSheet()
        }

        // Right after setup the first scan is about to start, so cover the empty Home at once.
        var canShowLoadingIndicator by remember { mutableStateOf(openedFromSetup && !hasCompletedInitialSync) }
        var loadingShownTimestamp by remember {
            mutableStateOf(if (canShowLoadingIndicator) System.currentTimeMillis() else 0L)
        }
        val minimumDisplayDuration = 1500L

        // The first scan stores songs as it goes, and the app is usable from the first ones on.
        val shouldPotentiallyShowLoading = isSyncing && !hasCompletedInitialSync && isLibraryEmpty

        LaunchedEffect(shouldPotentiallyShowLoading) {
            if (shouldPotentiallyShowLoading) {
                if (canShowLoadingIndicator) return@LaunchedEffect
                delay(300L)
                if (
                    mainViewModel.isSyncing.value && !mainViewModel.hasCompletedInitialSync.value &&
                    mainViewModel.isLibraryEmpty.value
                ) {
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

        val useSmoothCorners by playerViewModel.useSmoothCorners.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalUseSmoothCorners provides useSmoothCorners) {
            Box(modifier = Modifier.fillMaxSize()) {
                MainUI(playerViewModel, navController)
                InterruptedSongEditor(onSave = playerViewModel::editSongMetadata)

                if (canShowLoadingIndicator) {
                    LoadingOverlay(syncProgress)
                }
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
        val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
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
                Screen.ThemePresetSettings.route,
                Screen.TitleFontsSettings.route,
                Screen.HomeSectionsSettings.route,
                Screen.PlayerLayoutSettings.route,
                Screen.VisualizerSettings.route,
                Screen.Visualizer.route,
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
                Screen.HiddenSongs.route,
                Screen.AudioBookmarks.route,
                Screen.AudioBookmarkFolder.route,
                Screen.CloudDownloads.route,
                Screen.Duplicates.route,
                Screen.NavidromeDashboard.route,
                Screen.NavidromeStreamingSettings.route,
                Screen.JellyfinDashboard.route,
                Screen.YouTubeMusicSettings.route,
                Screen.YouTubeSignIn.route,
                Screen.YouTubeCollection.route,
                Screen.YouTubeArtist.route,
                Screen.YouTubeBrowse.route,
                Screen.YouTubeAccountLibrary.route,
                Screen.Updates.route
            )
        }
        val routeHidesNavigation = remember(currentRoute) {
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
        // The rail stays next to an active search: hiding it would resize the results.
        val shouldHideNavigationBar =
            routeHidesNavigation || (currentRoute == Screen.Search.route && isSearchBarActive)

        val navBarStyle by playerViewModel.navBarStyle.collectAsStateWithLifecycle()
        val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
        val navBarCornerRadiusRaw by playerViewModel.navBarCornerRadius.collectAsStateWithLifecycle()
        val navBarCornerRadius = sanitizeNavBarCornerRadius(navBarCornerRadiusRaw)
        val useSmoothCorners = LocalUseSmoothCorners.current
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

        val isExpressiveNavBar = navBarStyle == NavBarStyle.EXPRESSIVE
        val horizontalPadding = when (navBarStyle) {
            NavBarStyle.DEFAULT -> if (systemNavBarInset > 30.dp) 14.dp else systemNavBarInset
            NavBarStyle.EXPRESSIVE -> ExpressiveNavBarSideGap
            else -> 0.dp
        }
        // 1 while the bar floats above the system inset, 0 while it reaches down to the edge.
        // Animating the share instead of the padding applies a new inset at once.
        val bottomBarLift = animateFloatAsState(
            targetValue = if (navBarStyle == NavBarStyle.FULL_WIDTH) 0f else 1f,
            animationSpec = tween(400),
            label = "BottomBarLift"
        )
        val navBarBottomGap = resolveNavBarBottomGap(navBarStyle, systemNavBarInset)
        val bottomBarPadding = remember(navBarBottomGap, bottomBarLift) {
            DeferredPaddingValues { navBarBottomGap * bottomBarLift.value }
        }
        val navBarHeight = resolveNavBarSurfaceHeight(navBarStyle, systemNavBarInset, navBarCompactMode)
        // What the open bar takes; pages get their own height below, which can be less.
        val navBarOccupiedHeight = resolveNavBarOccupiedHeight(
            NavBarLayout(style = navBarStyle, compactMode = navBarCompactMode),
            systemNavBarInset,
            useNavigationRail
        )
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

        val navBarCollapseMode = if (isExpressiveNavBar && !useNavigationRail) {
            val expressivePreferences by expressiveNavBarPreferences.get().preferencesFlow
                .collectAsStateWithLifecycle(initialValue = ExpressiveNavBarPreferences())
            NavBarCollapseMode.of(navBarStyle, expressivePreferences)
        } else {
            NavBarCollapseMode.Never
        }
        val navBarDock = rememberNavBarDock(navBarCollapseMode)
        if (!routeHidesNavigation && currentRoute != null) {
            LaunchedEffect(navBarDock, currentRoute) { navBarDock.collapse.onTabShown(currentRoute) }
        }
        val isNavBarHidden by rememberUpdatedState(shouldHideNavigationBar)
        val navBarScrollConnection = remember(navBarDock) { navBarDock.scrollConnection { !isNavBarHidden } }
        // Follows the bar out of sight, so that a page without the bar has the mini player at the
        // bottom in its full width. Read only while laying out and drawing.
        val navBarDockProgress: () -> Float = remember(navBarDock, navBarCollapseMode, navBarVisibilityProgressState) {
            if (navBarCollapseMode == NavBarCollapseMode.Never) {
                NoNavBarDock
            } else {
                { navBarDock.progress * navBarVisibilityProgressState.value }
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
                // The drawer knows destinations without their optional arguments.
                selectedRoute = currentRoute?.substringBefore('?') ?: Screen.Home.route,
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
                            popUpTo(Screen.Home.route)
                        }
                        DrawerDestination.Radio -> navController.navigateSafely(Screen.Radio.route)
                        DrawerDestination.Stats -> navController.navigateSafely(Screen.Stats.createRoute())
                        DrawerDestination.Equalizer -> navController.navigateSafely(Screen.Equalizer.route)
                        DrawerDestination.Bookmarks -> navController.navigateSafely(Screen.AudioBookmarks.route)
                        DrawerDestination.Settings -> navController.navigateSafely(Screen.Settings.route)
                    }
                }
        ) {
            val railVisible = useNavigationRail && !routeHidesNavigation
            val railInset = if (railVisible) NavigationRailWidth else 0.dp
            // The rail lies over the content, and only the main tabs, which show it, leave room
            // for it. Resizing the content with the rail would lay out both sliding screens again
            // on every frame.
            val railColor = MaterialTheme.colorScheme.surfaceContainer
            val screenColor = MaterialTheme.colorScheme.background
            val mainTabModifier = remember(useNavigationRail, navBarCornerRadius, railColor, screenColor) {
                if (useNavigationRail) {
                    Modifier
                        .fillMaxSize()
                        .background(railColor)
                        .padding(start = NavigationRailWidth)
                        .clip(
                            RoundedCornerShape(
                                topStart = navBarCornerRadius.dp,
                                bottomStart = navBarCornerRadius.dp
                            )
                        )
                        .background(screenColor)
                } else {
                    Modifier
                }
            }
            val animatedRailOffset = animateDpAsState(
                targetValue = railInset,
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
                // player shows up again. The visualizer is too, with controls of its own.
                val routesWithHiddenMiniPlayer = remember {
                    // The nav bar style screen draws its own stand-in mini player in the preview.
                    setOf(Screen.NavBarStyleSettings.route, Screen.Recap.route, Screen.Visualizer.route)
                }
                val shouldHideMiniPlayer = currentRoute in routesWithHiddenMiniPlayer

                val miniPlayerH = with(density) { MiniPlayerHeight.toPx() }
                val totalSheetHeightWhenContentCollapsedPx = if (showPlayerContentInitially && !shouldHideMiniPlayer) miniPlayerH else 0f
                val spacerPx = with(density) { MiniPlayerBottomSpacer.toPx() }

                val blurPreferences by playerViewModel.blurPreferences.collectAsStateWithLifecycle()
                val navBarBackdrop = rememberNavBarBackdrop(
                    isActive = blurPreferences.navBarBlurActive && !useNavigationRail && shouldRenderNavigationBar
                )
                val isNavBarAlwaysCollapsed = navBarCollapseMode == NavBarCollapseMode.Always
                val navBarLayout = NavBarLayout(
                    style = navBarStyle,
                    compactMode = navBarCompactMode,
                    isAlwaysCollapsed = isNavBarAlwaysCollapsed,
                    // Only then does it matter, and only then may it recompose the pages.
                    hasMiniPlayer = isNavBarAlwaysCollapsed && showPlayerContentInitially,
                    isTranslucent = blurPreferences.navBarBlurActive && !useNavigationRail &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    dockProgress = navBarDockProgress
                )
                val pageBottomBarHeight =
                    resolveNavBarOccupiedHeight(navBarLayout, systemNavBarInset, useNavigationRail)
                // Messages above the bar and the mini player follow both when the bar collapses.
                fun messageDrop(dockedDrop: Dp): Modifier = if (!isExpressiveNavBar || useNavigationRail) {
                    Modifier
                } else {
                    Modifier.offset {
                        val drop = resolveNavBarMessageDrop(
                            occupiedHeight = pageBottomBarHeight,
                            openHeight = navBarOccupiedHeight,
                            dockedDrop = dockedDrop,
                            dockProgress = navBarDockProgress(),
                            navBarVisibility = navBarVisibilityProgressState.value
                        )
                        IntOffset(0, drop.roundToPx())
                    }
                }
                // Read only in the draw and layer phases below, so a drag or back gesture never
                // recomposes this tree.
                val playerSheetState = playerViewModel.sheetState.collectAsStateWithLifecycle()
                val sheetBlurRadiusPx = LocalSheetContentBlur.current.radiusPx
                // 2px steps: the blur effect is rebuilt only when the radius crosses a step.
                val expansionBlurRadiusPx = remember(playerViewModel, sheetBlurRadiusPx) {
                    derivedStateOf {
                        val fraction = playerViewModel.playerContentExpansionFraction.value
                        val radius = blurRadiusInside(sheetBlurRadiusPx.value, fraction * PlayerExpansionBlurMaxPx)
                        (radius / 2f).roundToInt() * 2f
                    }
                }
                val playerFullyCoversContent = remember(playerViewModel, playerSheetState) {
                    derivedStateOf {
                        playerSheetState.value == PlayerSheetState.EXPANDED &&
                            playerViewModel.playerContentExpansionFraction.value >= 0.999f
                    }
                }
                val isContentReachable = remember(playerSheetState) {
                    { playerSheetState.value != PlayerSheetState.EXPANDED }
                }
                // An open player still shows on these screens, until it has closed completely.
                val hideMiniPlayer by remember(shouldHideMiniPlayer, playerViewModel, playerSheetState) {
                    derivedStateOf {
                        shouldHideMiniPlayer &&
                            playerSheetState.value != PlayerSheetState.EXPANDED &&
                            playerViewModel.playerContentExpansionFraction.value == 0f
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (blurPreferences.playerExpansionBlurActive &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            ) {
                                remember(expansionBlurRadiusPx, playerFullyCoversContent) {
                                    Modifier
                                        .drawWithContent {
                                            // Once the player is settled fully open it covers this
                                            // tree, so skip re-running the blur for content that
                                            // cannot be seen. Any drag or back gesture draws again.
                                            if (!playerFullyCoversContent.value) drawContent()
                                        }
                                        .halfResolutionBlur(expansionBlurRadiusPx)
                                }
                            } else {
                                Modifier
                            }
                        )
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .focusReachableWhile(isContentReachable)
                        .then(navBarBackdrop?.source ?: Modifier)
                        .then(
                            if (navBarScrollConnection != null) Modifier.nestedScroll(navBarScrollConnection)
                            else Modifier
                        )
                ) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                bottomBar = {
                    // Reserves the bar's height for innerPadding; the bar itself is drawn above
                    // the player sheet further down.
                    if (!useNavigationRail && shouldRenderNavigationBar) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(pageBottomBarHeight)
                        )
                    }
                }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val isContentCovered = remember(playerFullyCoversContent) {
                            derivedStateOf { playerFullyCoversContent.value || splashState.hidesApp }
                        }
                        CompositionLocalProvider(
                            LocalCoveredByPlayer provides isContentCovered,
                            LocalNavBarLayout provides navBarLayout
                        ) {
                            AppNavigation(
                                playerViewModel = playerViewModel,
                                navController = navController,
                                paddingValues = innerPadding,
                                mainTabModifier = mainTabModifier,
                                userPreferencesRepository = userPreferencesRepository,
                                alwaysStartOnHome = remember { intent.isBenchmarkLaunch() },
                                onStartScreenComposed = { isFirstScreenComposed = true },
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
                        }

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
                                .then(messageDrop(ExpressiveNavBarDrop))
                                .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerBottomSpacer)
                                .padding(start = railInset + horizontalPadding, end = horizontalPadding)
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

                        BulkTagEditStatus(
                            progress = playerViewModel.bulkTagEditProgress,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .then(messageDrop(ExpressiveNavBarMiniPlayerDrop))
                                .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerHeight)
                                .padding(start = railInset + horizontalPadding, end = horizontalPadding)
                        )

                        SmartMixHost(
                            playerViewModel = playerViewModel,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .then(messageDrop(ExpressiveNavBarMiniPlayerDrop))
                                .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerHeight)
                                .padding(start = railInset + horizontalPadding, end = horizontalPadding)
                        )
                    }
                }

                    if (useNavigationRail) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = railVisible,
                            modifier = Modifier.align(Alignment.CenterStart),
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
                                modifier = Modifier.background(railColor),
                                onSearchIconDoubleTap = onSearchIconDoubleTap
                            )
                        }
                    }
                }

                // Overlay the dim scrim and player sheet above both the navigation rail and main
                // scaffold so expanding Now Playing covers the full window smoothly without
                // unmounting the rail or shifting layout width mid-transition.
                PlayerScrim(playerViewModel, playerSheetState)

                // Providers, because the rail's offset is animated.
                val miniPlayerSidePadding: () -> Dp = remember(
                    useNavigationRail,
                    containerWidth,
                    animatedRailOffset,
                    navBarStyle,
                    horizontalPadding
                ) {
                    {
                        if (useNavigationRail) {
                            maxOf(12.dp, (containerWidth - animatedRailOffset.value - MiniPlayerMaxWidth) / 2)
                        } else {
                            collapsedCardSidePadding(navBarStyle, horizontalPadding)
                        }
                    }
                }
                val miniPlayerPaddingStart: () -> Dp = remember(
                    useNavigationRail,
                    animatedRailOffset,
                    miniPlayerSidePadding,
                    navBarDockProgress
                ) {
                    {
                        if (useNavigationRail) {
                            animatedRailOffset.value + miniPlayerSidePadding()
                        } else {
                            miniPlayerSidePadding() + ExpressiveNavBarMiniPlayerShift * navBarDockProgress()
                        }
                    }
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
                    navBarBottomGap = navBarBottomGap,
                    navBarDockProgress = navBarDockProgress,
                    collapsedPaddingStart = miniPlayerPaddingStart,
                    collapsedPaddingEnd = miniPlayerSidePadding,
                    hideMiniPlayer = hideMiniPlayer,
                    containerHeight = containerHeight,
                    containerWidth = containerWidth,
                    navController = navController
                )

                LongAudioResumePromptHost(
                    isPlayerOpen = { playerSheetState.value == PlayerSheetState.EXPANDED },
                    bottomPadding = maxOf(navBarOccupiedHeight, systemNavBarInset) +
                        MiniPlayerHeight + MiniPlayerBottomSpacer * 2
                )

                // Phones draw the bottom bar here, above the player sheet. The sheet's container
                // spans the strip below the mini player, so in the Scaffold's bottomBar slot the
                // navigation items sat under it and never received taps (#272).
                if (!useNavigationRail && shouldRenderNavigationBar) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .focusReachableWhile(isContentReachable)
                    ) {
                        val showPlayerContentArea = showPlayerContentInitially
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
                        val navBarElevationPx = remember(navBarElevation, density) {
                            with(density) { navBarElevation.toPx() }
                        }
                        val navBarShapeCache = remember { NavBarShapeCache() }
                        // Fully round once collapsed, whatever the radius of the open bar.
                        val expressiveNavBarRadius: () -> Dp = remember(navBarDock) {
                            {
                                lerp(
                                    animatedNavBarCornerRadius.value.coerceAtMost(ExpressiveNavBarHeight / 2),
                                    ExpressiveNavBarDockedHeight / 2,
                                    navBarDock.progress.coerceIn(0f, 1f)
                                )
                            }
                        }
                        // Read only by the layers below, so a new radius does not recompose the bar.
                        val navBarTopRadius: () -> Dp = remember(
                            navBarStyle,
                            navBarCornerRadius,
                            showPlayerContentArea,
                            expressiveNavBarRadius
                        ) {
                            {
                                val fraction = playerViewModel.playerContentExpansionFraction.value
                                when {
                                    navBarStyle == NavBarStyle.DEFAULT -> animatedDefaultTopCornerRadius.value
                                    navBarStyle == NavBarStyle.FULL_WIDTH -> lerp(navBarCornerRadius.dp, 26.dp, fraction)
                                    isExpressiveNavBar -> expressiveNavBarRadius()
                                    showPlayerContentArea -> if (fraction < 0.2f) {
                                        lerp(navBarCornerRadius.dp, 26.dp, (fraction / 0.2f).coerceIn(0f, 1f))
                                    } else {
                                        26.dp
                                    }
                                    else -> navBarCornerRadius.dp
                                }
                            }
                        }
                        val navBarBottomRadius: () -> Dp = remember(navBarStyle, expressiveNavBarRadius) {
                            {
                                when (navBarStyle) {
                                    NavBarStyle.FULL_WIDTH -> 0.dp
                                    NavBarStyle.EXPRESSIVE -> expressiveNavBarRadius()
                                    else -> animatedNavBarCornerRadius.value
                                }
                            }
                        }
                        val navBarShadowShape = remember(navBarTopRadius, navBarBottomRadius) {
                            CardShadowShape(navBarTopRadius, navBarBottomRadius)
                        }
                        // Smooth corners are clipped with a mask, which a bar that changes its size
                        // would need again in every frame. On a pill they make no difference.
                        val hasSmoothNavBarCorners = useSmoothCorners && !isExpressiveNavBar
                        val navBarColor = NavigationBarDefaults.containerColor
                        val navBarContainerHeightPx = with(density) { containerHeight.toPx() }
                        val navBarBackdropModifier =
                            if (navBarBackdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                remember(
                                    navBarBackdrop,
                                    navBarColor,
                                    sheetBlurRadiusPx,
                                    horizontalPadding,
                                    bottomBarPadding,
                                    containerWidth,
                                    navBarContainerHeightPx
                                ) {
                                    Modifier.navBarBackdrop(
                                        backdrop = navBarBackdrop,
                                        tint = navBarColor.copy(alpha = NavBarBackdropTintAlpha),
                                        outerBlurRadiusPx = sheetBlurRadiusPx
                                    ) {
                                        // The size changes with the bar, so this is drawn again with it.
                                        val sidePx = horizontalPadding.toPx()
                                        Offset(
                                            x = if (layoutDirection == LayoutDirection.Ltr) {
                                                sidePx
                                            } else {
                                                containerWidth.toPx() - sidePx - size.width
                                            },
                                            y = navBarContainerHeightPx - size.height -
                                                bottomBarPadding.calculateBottomPadding().toPx()
                                        )
                                    }
                                }
                            } else {
                                Modifier
                            }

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
                                    .padding(bottomBarPadding)
                                    .onSizeChanged { componentHeightPx = it.height }
                                    .graphicsLayer {
                                        val expansionHide = if (showPlayerContentArea) {
                                            playerViewModel.playerContentExpansionFraction.value.coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                        val routeHide = (1f - navBarVisibilityProgressState.value).coerceIn(0f, 1f)
                                        val hideFraction = maxOf(expansionHide, routeHide)
                                        translationY = (
                                            componentHeightPx + shadowOverflowPx +
                                                bottomBarPadding.calculateBottomPadding().toPx()
                                            ) * hideFraction
                                        alpha = 1f
                                    }
                                    .then(
                                        if (isExpressiveNavBar) {
                                            Modifier.expressiveNavBarBounds(navBarDock)
                                        } else {
                                            Modifier
                                                .height(navBarHeight)
                                                .padding(horizontal = horizontalPadding)
                                        }
                                    )
                                    .graphicsLayer {
                                        shape = navBarShadowShape
                                        shadowElevation = navBarElevationPx
                                    }
                                    .graphicsLayer {
                                        shape = navBarShapeCache.clip(
                                            PlayerCardCorners.Bottom,
                                            this,
                                            navBarTopRadius().toPx(),
                                            navBarBottomRadius().toPx(),
                                            hasSmoothNavBarCorners
                                        )
                                        clip = true
                                    }
                                    .graphicsLayer {
                                        shape = navBarShapeCache.clip(
                                            PlayerCardCorners.Top,
                                            this,
                                            navBarTopRadius().toPx(),
                                            navBarBottomRadius().toPx(),
                                            hasSmoothNavBarCorners
                                        )
                                        clip = true
                                    }
                                    .then(navBarBackdropModifier),
                                color = if (navBarBackdrop != null) Color.Transparent else navBarColor,
                                contentColor = contentColorFor(navBarColor)
                            ) {
                                PlayerInternalNavigationBar(
                                    navController = navController,
                                    navItems = MainNavItems,
                                    currentRoute = currentRoute,
                                    navBarStyle = navBarStyle,
                                    compactMode = navBarCompactMode,
                                    bottomBarPadding = bottomBarPadding,
                                    dock = navBarDock,
                                    openWidth = containerWidth - ExpressiveNavBarSideGap * 2,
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

    @Composable
    private fun LoadingOverlay(syncProgress: SyncProgress) {
        // The worker has no count to report while it writes the scanned songs.
        val isSaving = syncProgress.phase == SyncProgress.SyncPhase.SAVING_TO_DATABASE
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
                .background(MaterialTheme.colorScheme.background)
                .clickable(enabled = false, onClick = {}),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                if (!syncProgress.hasProgress && !isSaving) {
                    CircularWavyProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                }
                Text(
                    text = stringResource(R.string.sync_preparing_library),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                
                if (syncProgress.hasProgress || isSaving) {
                    Spacer(modifier = Modifier.height(16.dp))
                    if (isSaving) {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth(),
                            waveSpeed = 0.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isSaving) {
                            stringResource(R.string.presentation_batch_f_sync_phase_saving_db)
                        } else {
                            stringResource(
                                R.string.sync_scanned_count,
                                syncProgress.currentCount,
                                syncProgress.totalCount
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }


    /** Dims the page as far as the player is open. */
    @Composable
    private fun PlayerScrim(playerViewModel: PlayerViewModel, playerSheetState: State<PlayerSheetState>) {
        val isVisible by remember(playerViewModel) {
            derivedStateOf { playerViewModel.playerContentExpansionFraction.value > 0f }
        }
        if (!isVisible) return

        val color = MaterialTheme.colorScheme.surfaceContainerLowest
        val maxAlpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.35f else 0.6f
        // Off as soon as the player starts to close, so the page takes taps again. The fraction
        // guards against an open player that has nothing to show.
        val takesTaps by remember(playerViewModel, playerSheetState) {
            derivedStateOf {
                playerSheetState.value == PlayerSheetState.EXPANDED &&
                    playerViewModel.playerContentExpansionFraction.value > 0.01f
            }
        }
        val tapModifier = if (takesTaps) {
            Modifier.pointerInput(playerViewModel) {
                detectTapGestures { playerViewModel.collapsePlayerSheet() }
            }
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(color, alpha = maxAlpha * playerViewModel.playerContentExpansionFraction.value)
                }
                .then(tapModifier)
        )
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
        navBarBottomGap: Dp,
        navBarDockProgress: () -> Float,
        collapsedPaddingStart: () -> Dp,
        collapsedPaddingEnd: () -> Dp,
        hideMiniPlayer: Boolean,
        containerHeight: Dp,
        containerWidth: Dp,
        navController: NavHostController
    ) {
        val density = LocalDensity.current
        val navBarVisibility: () -> Float = remember(useNavigationRail, navBarVisibilityProgressState) {
            { if (useNavigationRail) 0f else navBarVisibilityProgressState.value }
        }
        val sheetCollapsedTargetY: () -> Float = remember(
            density,
            navBarVisibility,
            navBarOccupiedHeight,
            navBarBottomGap,
            navBarDockProgress,
            systemNavBarInset,
            screenHeightPx,
            collapsedContentHeightPx,
            spacerPx
        ) {
            {
                val bottomMargin = maxOf(navBarOccupiedHeight * navBarVisibility(), systemNavBarInset)
                // Beside the collapsed bar the card stands on the same line as the bar.
                val dockProgress = navBarDockProgress()
                calculatePlayerSheetCollapsedTargetY(
                    containerHeightPx = screenHeightPx,
                    collapsedContentHeightPx = collapsedContentHeightPx,
                    bottomMarginPx = with(density) { lerp(bottomMargin, navBarBottomGap, dockProgress).toPx() },
                    bottomSpacerPx = spacerPx * (1f - dockProgress)
                )
            }
        }
        UnifiedPlayerSheetV2(
            playerViewModel = playerViewModel,
            sheetCollapsedTargetY = sheetCollapsedTargetY,
            collapsedPaddingStart = collapsedPaddingStart,
            collapsedPaddingEnd = collapsedPaddingEnd,
            navBarVisibility = navBarVisibility,
            navBarDockProgress = navBarDockProgress,
            hideMiniPlayer = hideMiniPlayer,
            containerHeight = containerHeight,
            containerWidth = containerWidth,
            navController = navController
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
        playerViewModel.onMainActivityStop()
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
 * Returns the two clips of the bar for a quantized (top, bottom) radius pair, one radius each (see
 * [PlayerCardClipShape]). Because the instance identity is stable while the radii don't move past a
 * sub-pixel threshold, the graphics layer reuses its cached Outline between
 * frames and only re-clips when the radius actually changes.
 */
private class NavBarShapeCache {
    private var lastTopPx: Float = Float.NaN
    private var lastBottomPx: Float = Float.NaN
    private var lastSmooth: Boolean = true
    private var topClip: androidx.compose.ui.graphics.Shape = RectangleShape
    private var bottomClip: androidx.compose.ui.graphics.Shape = RectangleShape

    fun clip(
        corners: PlayerCardCorners,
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
            return clipOf(corners)
        }
        lastTopPx = topPx
        lastBottomPx = bottomPx
        lastSmooth = smooth
        val card = with(density) {
            DynamicSmoothCornerShape(
                useSmoothCorners = smooth,
                topRadius = topPx.toDp(),
                bottomRadius = bottomPx.toDp()
            )
        }
        topClip = PlayerCardClipShape(card, PlayerCardCorners.Top)
        bottomClip = PlayerCardClipShape(card, PlayerCardCorners.Bottom)
        return clipOf(corners)
    }

    private fun clipOf(corners: PlayerCardCorners) =
        if (corners == PlayerCardCorners.Top) topClip else bottomClip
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
