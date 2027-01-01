package com.pixel.player.presentation.navigation

import com.pixel.player.presentation.visualizer.VisualizerScreen
import com.pixel.player.presentation.visualizer.VisualizerSettingsScreen
import com.pixel.player.presentation.screens.PlayerLayoutSettingsScreen
import com.pixel.player.presentation.screens.HomeSectionsSettingsScreen
import com.pixel.player.presentation.screens.TitleFontsSettingsScreen
import com.pixel.player.presentation.screens.ThemePresetSettingsScreen
import DelimiterConfigScreen
import com.pixel.player.presentation.screens.WordDelimiterConfigScreen
import android.annotation.SuppressLint
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.pixel.player.data.preferences.LaunchTab
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.presentation.screens.AlbumDetailScreen
import com.pixel.player.presentation.screens.AudioBookmarkFolderScreen
import com.pixel.player.presentation.screens.AudioBookmarksScreen
import com.pixel.player.presentation.screens.CloudDownloadsScreen
import com.pixel.player.presentation.screens.UpdatesScreen
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.screens.AccountsScreen
import com.pixel.player.presentation.screens.ArtistDetailScreen
import com.pixel.player.presentation.screens.ArtistSettingsScreen
import com.pixel.player.presentation.screens.DailyMixScreen
import com.pixel.player.presentation.screens.EditTransitionScreen
import com.pixel.player.presentation.screens.EasterEggScreen
import com.pixel.player.presentation.screens.ExperimentalSettingsScreen
import com.pixel.player.presentation.screens.LyricsSettingsScreen
import com.pixel.player.presentation.screens.GenreDetailScreen
import com.pixel.player.presentation.screens.HomeScreen
import com.pixel.player.presentation.screens.LibraryScreen
import com.pixel.player.presentation.screens.MashupScreen
import com.pixel.player.presentation.screens.BlurSettingsScreen
import com.pixel.player.presentation.screens.NavBarStyleSettingsScreen
import com.pixel.player.presentation.screens.NowPlayingSettingsScreen
import com.pixel.player.presentation.screens.PaletteStyleSettingsScreen
import com.pixel.player.presentation.screens.CollageSettingsScreen
import com.pixel.player.presentation.screens.PlaylistDetailScreen
import com.pixel.player.presentation.screens.RecentlyPlayedScreen
import com.pixel.player.presentation.radio.RadioScreen

import com.pixel.player.presentation.screens.AboutScreen
import com.pixel.player.presentation.screens.LicensesScreen
import com.pixel.player.presentation.screens.SearchScreen
import com.pixel.player.presentation.screens.StatsScreen
import com.pixel.player.presentation.screens.DuplicateSongsScreen
import com.pixel.player.presentation.screens.SettingsScreen
import com.pixel.player.presentation.screens.SettingsCategoryScreen
import com.pixel.player.presentation.equalizer.EqualizerScreen
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.RecapViewModel
import com.pixel.player.presentation.viewmodel.StatsViewModel
import com.pixel.player.presentation.recap.RecapHubScreen
import com.pixel.player.presentation.recap.RecapScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.presentation.screens.ExcludedDirectoriesScreen
import com.pixel.player.presentation.screens.HiddenSongsScreen
import com.pixel.player.presentation.components.ScreenWrapper
import com.pixel.player.presentation.components.SettingsContentMaxWidth
import com.pixel.player.presentation.components.SongListMaxWidth
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.settings.search.ProvideSettingsHighlight
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import com.pixel.player.presentation.youtube.LocalOpenYouTubeSignIn
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

@OptIn(UnstableApi::class)
@SuppressLint("UnrememberedGetBackStackEntry")
@Composable
fun AppNavigation(
    playerViewModel: PlayerViewModel,
    navController: NavHostController,
    paddingValues: PaddingValues,
    mainTabModifier: Modifier,
    userPreferencesRepository: UserPreferencesRepository,
    alwaysStartOnHome: Boolean,
    onStartScreenComposed: () -> Unit,
    onSearchBarActiveChange: (Boolean) -> Unit,
    onOpenSidebar: () -> Unit
) {
    // Saved, so a restored back stack keeps the start it was built with and shows at once.
    var startDestination by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (startDestination == null) {
            val launchTab = userPreferencesRepository.launchTabFlow.first()
            startDestination = if (alwaysStartOnHome) Screen.Home.route else launchTab.toRoute()
        }
    }

    val screenMotion = remember(navController) { ScreenMotion(gestureShare = BACK_GESTURE_SHARE) }
    // Pop transitions follow the side a back swipe started from, and the finger's vertical drift.
    val backDispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    if (backDispatcher != null) {
        LaunchedEffect(screenMotion, backDispatcher) { screenMotion.swipeEdge.track(backDispatcher) }
    }
    val animationsEnabled = rememberSystemAnimationsEnabled()
    SideEffect { screenMotion.reducedMotion = !animationsEnabled }

    val initialRoute = startDestination ?: return
    SideEffect(onStartScreenComposed)
    val backBridge = rememberNavHostBackBridge(BACK_GESTURE_SHARE)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val openYouTubeSignIn = remember<() -> Unit>(navController) {
        { navController.navigateSafely(Screen.YouTubeSignIn.route) }
    }
    CompositionLocalProvider(
        LocalScreenMotion provides screenMotion,
        LocalOpenYouTubeSignIn provides openYouTubeSignIn,
        *backBridge
    ) {
        NavHost(
            navController = navController,
            startDestination = initialRoute,
            enterTransition = { screenEnter(screenMotion, isPop = false, isRtl) },
            exitTransition = { screenExit(screenMotion, isPop = false, isRtl) },
            popEnterTransition = { screenEnter(screenMotion, isPop = true, isRtl) },
            popExitTransition = { screenExit(screenMotion, isPop = true, isRtl) },
            // Used instead of the pop transitions while a back gesture runs, for every destination.
            predictivePopEnterTransition = { _ -> screenEnter(screenMotion, isPop = true, isRtl) },
            predictivePopExitTransition = { _ -> screenExit(screenMotion, isPop = true, isRtl) }
        ) {
            composable(Screen.Home.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    Box(modifier = mainTabModifier) {
                        HomeScreen(
                            navController = navController,
                            paddingValuesParent = paddingValues,
                            playerViewModel = playerViewModel,
                            onOpenSidebar = onOpenSidebar
                        )
                    }
                }
            }
            composable(Screen.Search.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    Box(modifier = mainTabModifier) {
                        SearchScreen(
                            paddingValues = paddingValues,
                            playerViewModel = playerViewModel,
                            navController = navController,
                            onSearchBarActiveChange = onSearchBarActiveChange
                        )
                    }
                }
            }
            composable(Screen.Library.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    Box(modifier = mainTabModifier) {
                        ShimmerHost {
                            LibraryScreen(navController = navController, playerViewModel = playerViewModel)
                        }
                    }
                }
            }
            composable(Screen.Settings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    SettingsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel,
                        onNavigationIconClick = {
                            navController.popBackStackFrom(entry)
                        }
                    )
                }
            }
            composable(
                route = Screen.Accounts.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        AccountsScreen(
                            onBackClick = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey,
                            onOpenNavidromeDashboard = {
                                navController.navigateSafely(Screen.NavidromeDashboard.route)
                            },
                            onOpenJellyfinDashboard = {
                                navController.navigateSafely(Screen.JellyfinDashboard.route)
                            }
                        )
                    }
                }
            }
            composable(
                route = Screen.SettingsCategory.route,
                arguments = listOf(
                    navArgument("categoryId") { type = NavType.StringType },
                    navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null }
                ),
            ) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    val categoryId = entry.arguments?.getString("categoryId")
                    val highlightKey = entry.arguments?.getString("highlightKey")
                    if (categoryId != null) {
                        ProvideSettingsHighlight(highlightKey) {
                            SettingsCategoryScreen(
                                categoryId = categoryId,
                                highlightKey = highlightKey,
                                navController = navController,
                                playerViewModel = playerViewModel,
                                onBackClick = { navController.popBackStackFrom(entry) }
                            )
                        }
                    }
                }
            }
            composable(
                route = Screen.PaletteStyle.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    PaletteStyleSettingsScreen(
                        playerViewModel = playerViewModel,
                        onBackClick = { navController.popBackStackFrom(entry) }
                    )
                }
            }
            composable(
                route = Screen.CollageSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        CollageSettingsScreen(
                            highlightKey = highlightKey,
                            onBackClick = { navController.popBackStackFrom(entry) }
                        )
                    }
                }
            }
            composable(
                route = Screen.Experimental.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    val highlightKey = entry.arguments?.getString("highlightKey")
                    ProvideSettingsHighlight(highlightKey) {
                        ExperimentalSettingsScreen(
                            navController = navController,
                            playerViewModel = playerViewModel,
                            highlightKey = highlightKey,
                            onNavigationIconClick = { navController.popBackStackFrom(entry) }
                        )
                    }
                }
            }
            composable(
                route = Screen.LyricsSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        LyricsSettingsScreen(
                            navController = navController,
                            playerViewModel = playerViewModel,
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(Screen.DailyMixScreen.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    DailyMixScreen(
                        playerViewModel = playerViewModel,
                        navController = navController
                    )
                }
            }
            composable(Screen.RecentlyPlayed.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    RecentlyPlayedScreen(
                        playerViewModel = playerViewModel,
                        navController = navController
                    )
                }
            }
            composable(Screen.Radio.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    RadioScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.Stats.route,
                arguments = listOf(
                    navArgument(StatsViewModel.RANGE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    StatsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.Recap.route,
                arguments = listOf(navArgument(RecapViewModel.PERIOD_ARG) { type = NavType.StringType })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, fadeUnderNavigationButtons = false) {
                    RecapScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(route = Screen.RecapHub.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    RecapHubScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.Duplicates.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    DuplicateSongsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.PlaylistDetail.route,
                arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
            ) { entry ->
                val playlistId = entry.arguments?.getString("playlistId")
                val playlistViewModel: PlaylistViewModel = hiltViewModel()
                if (playlistId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                        PlaylistDetailScreen(
                            playlistId = playlistId,
                            playerViewModel = playerViewModel,
                            playlistViewModel = playlistViewModel,
                            onBackClick = { navController.popBackStackFrom(entry) },
                            onDeletePlayListClick = { navController.popBackStackFrom(entry) },
                            navController = navController
                        )
                    }
                }
            }

            composable(Screen.DJSpace.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    MashupScreen()
                }
            }
            composable(
                route = Screen.GenreDetail.route,
                arguments = listOf(navArgument("genreId") { type = NavType.StringType })
            ) { entry ->
                val genreId = entry.arguments?.getString("genreId")
                if (genreId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                        GenreDetailScreen(
                            navController = navController,
                            genreId = genreId,
                            playerViewModel = playerViewModel
                        )
                    }
                } else {
                    Text(stringResource(R.string.nav_error_genre_id_missing), modifier = Modifier)
                }
            }
            composable(
                route = Screen.AlbumDetail.route,
                arguments = listOf(navArgument("albumId") { type = NavType.StringType })
            ) { entry ->
                val albumId = entry.arguments?.getString("albumId")
                if (albumId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                        AlbumDetailScreen(
                            albumId = albumId,
                            navController = navController,
                            playerViewModel = playerViewModel
                        )
                    }
                }
            }
            composable(
                route = Screen.ArtistDetail.route,
                arguments = listOf(navArgument("artistId") { type = NavType.StringType })
            ) { entry ->
                val artistId = entry.arguments?.getString("artistId")
                if (artistId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                        ArtistDetailScreen(
                            artistId = artistId,
                            navController = navController,
                            playerViewModel = playerViewModel
                        )
                    }
                }
            }
            composable(
                route = Screen.NavBarStyleSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        NavBarStyleSettingsScreen(
                            onBackClick = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.NowPlayingSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        NowPlayingSettingsScreen(
                            navController = navController,
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.BlurSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        BlurSettingsScreen(
                            onBackClick = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(route = Screen.ThemePresetSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ThemePresetSettingsScreen(onBackClick = { navController.popBackStackFrom(entry) })
                }
            }
            composable(route = Screen.TitleFontsSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    TitleFontsSettingsScreen(onBackClick = { navController.popBackStackFrom(entry) })
                }
            }
            composable(route = Screen.HomeSectionsSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    HomeSectionsSettingsScreen(onBackClick = { navController.popBackStackFrom(entry) })
                }
            }
            composable(route = Screen.PlayerLayoutSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    PlayerLayoutSettingsScreen(onBackClick = { navController.popBackStackFrom(entry) })
                }
            }
            composable(route = Screen.VisualizerSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    VisualizerSettingsScreen(
                        onBackClick = { navController.popBackStackFrom(entry) },
                        onOpenVisualizer = { navController.navigateSafely(Screen.Visualizer.route) }
                    )
                }
            }
            composable(route = Screen.Visualizer.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    VisualizerScreen(
                        onBackClick = { navController.popBackStackFrom(entry) },
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(route = Screen.PlaylistImport.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.pixel.player.presentation.importer.PlaylistImportScreen(
                        navController = navController,
                        playerViewModel = playerViewModel,
                    )
                }
            }
            composable(route = Screen.ShuffleModeSettings.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.pixel.player.presentation.screens.ShuffleModeSettingsScreen(
                        onBackClick = { navController.popBackStackFrom(entry) }
                    )
                }
            }
            composable(
                route = Screen.EditTransition.route,
                arguments = listOf(navArgument("playlistId") {
                    type = NavType.StringType
                    nullable = true
                }),
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
                    EditTransitionScreen(navController = navController, isMiniPlayerVisible = hasCurrentSong)
                }
            }
            composable(Screen.About.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    AboutScreen(
                        navController = navController,
                        viewModel = playerViewModel,
                        onNavigationIconClick = { navController.popBackStackFrom(entry) }
                    )
                }
            }
            composable(Screen.Licenses.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    LicensesScreen(
                        onNavigationIconClick = { navController.popBackStackFrom(entry) }
                    )
                }
            }
            composable(Screen.EasterEgg.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, fadeUnderNavigationButtons = false) {
                    EasterEggScreen(
                        viewModel = playerViewModel,
                        onNavigationIconClick = { navController.popBackStackFrom(entry) },
                    )
                }
            }
            composable(
                route = Screen.ArtistSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        ArtistSettingsScreen(
                            navController = navController,
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(Screen.DelimiterConfig.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    DelimiterConfigScreen(navController = navController)
                }
            }
            composable(Screen.WordDelimiterConfig.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    WordDelimiterConfigScreen(navController = navController)
                }
            }
            composable(Screen.HiddenSongs.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    HiddenSongsScreen(navController = navController)
                }
            }
            composable(Screen.ExcludedDirectories.route) { entry ->
                val initialMiniplayerVisible = remember(playerViewModel) {
                    playerViewModel.stablePlayerState.value.currentSong != null
                }
                val isMiniplayerVisible by remember(playerViewModel) {
                    playerViewModel.stablePlayerState
                        .map { state -> state.currentSong != null }
                        .distinctUntilChanged()
                }.collectAsStateWithLifecycle(initialValue = initialMiniplayerVisible)
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ExcludedDirectoriesScreen(
                        playerViewModel = playerViewModel,
                        onNavigateBack = { navController.popBackStackFrom(entry) },
                        isMiniplayerVisible = isMiniplayerVisible
                    )
                }
            }
            composable(
                route = Screen.Equalizer.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    EqualizerScreen(
                        onBack = { navController.popBackStackFrom(entry) },
                        onOpenAdvancedAudio = { navController.navigateSafely(Screen.AdvancedAudio.createRoute()) }
                    )
                }
            }
            composable(
                route = Screen.AdvancedAudio.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.pixel.player.presentation.equalizer.advanced.AdvancedAudioScreen(
                            onBack = { navController.popBackStackFrom(entry) },
                            onOpenHeadphoneCorrection = {
                                navController.navigateSafely(Screen.HeadphoneCorrection.createRoute())
                            },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.HeadphoneCorrection.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.pixel.player.presentation.equalizer.advanced.HeadphoneCorrectionScreen(
                            onBack = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.DeviceCapabilities.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.pixel.player.presentation.screens.DeviceCapabilitiesScreen(
                            navController = navController,
                            highlightKey = highlightKey,
                            playerViewModel = playerViewModel
                        )
                    }
                }
            }
            composable(Screen.NavidromeDashboard.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.pixel.player.presentation.navidrome.dashboard.NavidromeDashboardScreen(
                        onBack = { navController.popBackStackFrom(entry) },
                        onOpenStreamingSettings = {
                            navController.navigateSafely(Screen.NavidromeStreamingSettings.createRoute())
                        },
                        onOpenPlaylist = { navController.navigateSafely(Screen.PlaylistDetail.createRoute(it)) }
                    )
                }
            }
            composable(
                route = Screen.NavidromeStreamingSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.pixel.player.presentation.navidrome.streaming.NavidromeStreamingSettingsScreen(
                            onBack = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.YouTubeMusicSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.pixel.player.presentation.youtube.YouTubeMusicSettingsScreen(
                            onBack = { navController.popBackStackFrom(entry) },
                            onSignIn = openYouTubeSignIn,
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(Screen.YouTubeSignIn.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.pixel.player.presentation.youtube.YouTubeSignInScreen(
                        playerViewModel = playerViewModel,
                        onBack = { navController.popBackStackFrom(entry) }
                    )
                }
            }
            composable(
                route = Screen.YouTubeCollection.route,
                arguments = listOf(navArgument("browseId") { type = NavType.StringType })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.pixel.player.presentation.youtube.YouTubeCollectionScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.YouTubeArtist.route,
                arguments = listOf(navArgument("browseId") { type = NavType.StringType })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.pixel.player.presentation.youtube.YouTubeArtistScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.YouTubeBrowse.route,
                arguments = listOf(
                    navArgument("browseId") { type = NavType.StringType },
                    navArgument("params") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" }
                )
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    com.pixel.player.presentation.youtube.YouTubeBrowseScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(Screen.YouTubeAccountLibrary.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SongListMaxWidth) {
                    com.pixel.player.presentation.youtube.YouTubeAccountLibraryScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(Screen.JellyfinDashboard.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.pixel.player.presentation.jellyfin.dashboard.JellyfinDashboardScreen(
                        onBack = { navController.popBackStackFrom(entry) },
                        onOpenPlaylist = { navController.navigateSafely(Screen.PlaylistDetail.createRoute(it)) }
                    )
                }
            }
            composable(
                Screen.CloudDownloads.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { entry ->
                val highlightKey = entry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        CloudDownloadsScreen(
                            onBack = { navController.popBackStackFrom(entry) },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(Screen.Updates.route) { entry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    UpdatesScreen(
                        onBack = { navController.popBackStackFrom(entry) },
                        onOpenBackup = {
                            navController.navigateSafely(
                                Screen.SettingsCategory.createRoute(
                                    SettingsCategory.BACKUP_RESTORE.id,
                                    highlightKey = "item_backup_export"
                                )
                            )
                        }
                    )
                }
            }
            composable(Screen.AudioBookmarks.route) {
                AudioBookmarksScreen(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    onOpenSidebar = onOpenSidebar,
                    animatedVisibilityScope = this
                )
            }
            composable(
                Screen.AudioBookmarkFolder.route,
                arguments = listOf(navArgument("songId") { type = NavType.StringType })
            ) { entry ->
                AudioBookmarkFolderScreen(
                    songId = entry.arguments?.getString("songId").orEmpty(),
                    navController = navController,
                    playerViewModel = playerViewModel,
                    animatedVisibilityScope = this
                )
            }
        }
    }
    NavigationTransitionBackGuard(navController)
}

private fun String.toRoute(): String = when (this) {
    LaunchTab.SEARCH -> Screen.Search.route
    LaunchTab.LIBRARY -> Screen.Library.route
    else -> Screen.Home.route
}

private const val BOTTOM_NAV_TRANSITION_DURATION = 380

private val BottomNavEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val MAIN_ROOT_TRANSITION_SPEC =
    tween<IntOffset>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION, easing = BottomNavEasing)

private val MAIN_ROOT_FADE_SPEC =
    tween<Float>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION / 2, easing = BottomNavEasing)

/** The main tabs slide half a screen sideways past each other; every other screen uses [motion]. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenEnter(
    motion: ScreenMotion,
    isPop: Boolean,
    isRtl: Boolean
): EnterTransition {
    val side = mainRootEntrySide(initialState.destination.route, targetState.destination.route, isRtl)
        ?: return motion.enter(initialState.id, targetState.id, isPop)
    return slideInHorizontally(animationSpec = MAIN_ROOT_TRANSITION_SPEC) { width -> side * width / 2 } +
        fadeIn(animationSpec = MAIN_ROOT_FADE_SPEC)
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenExit(
    motion: ScreenMotion,
    isPop: Boolean,
    isRtl: Boolean
): ExitTransition {
    val side = mainRootEntrySide(initialState.destination.route, targetState.destination.route, isRtl)
        ?: return motion.exit(initialState.id, targetState.id, isPop)
    return slideOutHorizontally(animationSpec = MAIN_ROOT_TRANSITION_SPEC) { width -> -side * width / 2 } +
        fadeOut(animationSpec = MAIN_ROOT_FADE_SPEC)
}
