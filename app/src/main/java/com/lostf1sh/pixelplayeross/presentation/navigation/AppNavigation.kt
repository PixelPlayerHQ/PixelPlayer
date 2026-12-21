package com.lostf1sh.pixelplayeross.presentation.navigation

import DelimiterConfigScreen
import com.lostf1sh.pixelplayeross.presentation.screens.WordDelimiterConfigScreen
import android.annotation.SuppressLint
import androidx.annotation.OptIn
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lostf1sh.pixelplayeross.R
import androidx.compose.ui.unit.IntOffset
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.lostf1sh.pixelplayeross.data.preferences.LaunchTab
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.presentation.screens.AlbumDetailScreen
import com.lostf1sh.pixelplayeross.presentation.screens.AudioBookmarkFolderScreen
import com.lostf1sh.pixelplayeross.presentation.screens.AudioBookmarksScreen
import com.lostf1sh.pixelplayeross.presentation.screens.CloudDownloadsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.UpdatesScreen
import com.lostf1sh.pixelplayeross.presentation.model.SettingsCategory
import com.lostf1sh.pixelplayeross.presentation.screens.AccountsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.ArtistDetailScreen
import com.lostf1sh.pixelplayeross.presentation.screens.ArtistSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.DailyMixScreen
import com.lostf1sh.pixelplayeross.presentation.screens.EditTransitionScreen
import com.lostf1sh.pixelplayeross.presentation.screens.EasterEggScreen
import com.lostf1sh.pixelplayeross.presentation.screens.ExperimentalSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.LyricsSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.GenreDetailScreen
import com.lostf1sh.pixelplayeross.presentation.screens.HomeScreen
import com.lostf1sh.pixelplayeross.presentation.screens.LibraryScreen
import com.lostf1sh.pixelplayeross.presentation.screens.MashupScreen
import com.lostf1sh.pixelplayeross.presentation.screens.BlurSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.NavBarStyleSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.NowPlayingSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.PaletteStyleSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.CollageSettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.PlaylistDetailScreen
import com.lostf1sh.pixelplayeross.presentation.screens.RecentlyPlayedScreen
import com.lostf1sh.pixelplayeross.presentation.radio.RadioScreen

import com.lostf1sh.pixelplayeross.presentation.screens.AboutScreen
import com.lostf1sh.pixelplayeross.presentation.screens.LicensesScreen
import com.lostf1sh.pixelplayeross.presentation.screens.SearchScreen
import com.lostf1sh.pixelplayeross.presentation.screens.StatsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.DuplicateSongsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.SettingsScreen
import com.lostf1sh.pixelplayeross.presentation.screens.SettingsCategoryScreen
import com.lostf1sh.pixelplayeross.presentation.screens.EqualizerScreen
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.RecapViewModel
import com.lostf1sh.pixelplayeross.presentation.recap.RecapHubScreen
import com.lostf1sh.pixelplayeross.presentation.recap.RecapScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.presentation.screens.ExcludedDirectoriesScreen
import com.lostf1sh.pixelplayeross.presentation.components.ScreenWrapper
import com.lostf1sh.pixelplayeross.presentation.components.SettingsContentMaxWidth
import com.lostf1sh.pixelplayeross.presentation.settings.search.ProvideSettingsHighlight
import com.lostf1sh.pixelplayeross.presentation.utils.rememberSystemAnimationsEnabled
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

@OptIn(UnstableApi::class)
@SuppressLint("UnrememberedGetBackStackEntry")
@Composable
fun AppNavigation(
    playerViewModel: PlayerViewModel,
    navController: NavHostController,
    paddingValues: PaddingValues,
    userPreferencesRepository: UserPreferencesRepository,
    onSearchBarActiveChange: (Boolean) -> Unit,
    onOpenSidebar: () -> Unit
) {
    var startDestination by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        startDestination = userPreferencesRepository.launchTabFlow
            .first()
            .toRoute()
    }

    val screenMotion = remember(navController) { ScreenMotion() }
    // Pop transitions follow the side a back swipe started from, and the finger's vertical drift.
    val backDispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    if (backDispatcher != null) {
        LaunchedEffect(screenMotion, backDispatcher) { screenMotion.swipeEdge.track(backDispatcher) }
    }
    val animationsEnabled = rememberSystemAnimationsEnabled()
    SideEffect { screenMotion.reducedMotion = !animationsEnabled }

    val initialRoute = startDestination ?: return
    CompositionLocalProvider(LocalScreenMotion provides screenMotion) {
        NavHost(
            navController = navController,
            startDestination = initialRoute,
            enterTransition = { screenMotion.enter(initialState.id, targetState.id, isPop = false) },
            exitTransition = { screenMotion.exit(initialState.id, targetState.id, isPop = false) },
            popEnterTransition = { screenMotion.enter(initialState.id, targetState.id, isPop = true) },
            popExitTransition = { screenMotion.exit(initialState.id, targetState.id, isPop = true) }
        ) {
            composable(
                Screen.Home.route,
                enterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = false) }
                    )
                },
                exitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = false) }
                    )
                },
                popEnterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = true) }
                    )
                },
                popExitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = true) }
                    )
                },
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    HomeScreen(
                        navController = navController, 
                        paddingValuesParent = paddingValues, 
                        playerViewModel = playerViewModel,
                        onOpenSidebar = onOpenSidebar
                    )
                }
            }
            composable(
                Screen.Search.route,
                enterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = false) }
                    )
                },
                exitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = false) }
                    )
                },
                popEnterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = true) }
                    )
                },
                popExitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = true) }
                    )
                },
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    SearchScreen(
                        paddingValues = paddingValues,
                        playerViewModel = playerViewModel,
                        navController = navController,
                        onSearchBarActiveChange = onSearchBarActiveChange
                    )
                }
            }
            composable(
                Screen.Library.route,
                enterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = false) }
                    )
                },
                exitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = false) }
                    )
                },
                popEnterTransition = {
                    mainRootEnterTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.enter(initialState.id, targetState.id, isPop = true) }
                    )
                },
                popExitTransition = {
                    mainRootExitTransition(
                        fromRoute = initialState.destination.route,
                        toRoute = targetState.destination.route,
                        fallback = { screenMotion.exit(initialState.id, targetState.id, isPop = true) }
                    )
                },
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    LibraryScreen(navController = navController, playerViewModel = playerViewModel)
                }
            }
            composable(Screen.Settings.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    SettingsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel,
                        onNavigationIconClick = {
                            navController.popBackStack()
                        }
                    )
                }
            }
            composable(
                route = Screen.Accounts.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    AccountsScreen(
                        onBackClick = { navController.popBackStack() },
                        onOpenNavidromeDashboard = {
                            navController.navigateSafely(Screen.NavidromeDashboard.route)
                        },
                        onOpenJellyfinDashboard = {
                            navController.navigateSafely(Screen.JellyfinDashboard.route)
                        }
                    )
                }
            }
            composable(
                route = Screen.SettingsCategory.route,
                arguments = listOf(
                    navArgument("categoryId") { type = NavType.StringType },
                    navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null }
                ),
            ) { backStackEntry ->
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    val categoryId = backStackEntry.arguments?.getString("categoryId")
                    val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                    if (categoryId != null) {
                        ProvideSettingsHighlight(highlightKey) {
                            SettingsCategoryScreen(
                                categoryId = categoryId,
                                highlightKey = highlightKey,
                                navController = navController,
                                playerViewModel = playerViewModel,
                                onBackClick = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
            composable(
                route = Screen.PaletteStyle.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    PaletteStyleSettingsScreen(
                        playerViewModel = playerViewModel,
                        onBackClick = { navController.popBackStack() }
                    )
                }
            }
            composable(
                route = Screen.CollageSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    ProvideSettingsHighlight(highlightKey) {
                        CollageSettingsScreen(
                            highlightKey = highlightKey,
                            onBackClick = { navController.popBackStack() }
                        )
                    }
                }
            }
            composable(
                route = Screen.Experimental.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ExperimentalSettingsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel,
                        onNavigationIconClick = { navController.popBackStack() }
                    )
                }
            }
            composable(
                route = Screen.LyricsSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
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
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    DailyMixScreen(
                        playerViewModel = playerViewModel,
                        navController = navController
                    )
                }
            }
            composable(Screen.RecentlyPlayed.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    RecentlyPlayedScreen(
                        playerViewModel = playerViewModel,
                        navController = navController
                    )
                }
            }
            composable(Screen.Radio.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    RadioScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(Screen.Stats.route) {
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
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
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
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    DuplicateSongsScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.PlaylistDetail.route,
                arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
            ) { backStackEntry ->
                val playlistId = backStackEntry.arguments?.getString("playlistId")
                val playlistViewModel: PlaylistViewModel = hiltViewModel()
                if (playlistId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                        PlaylistDetailScreen(
                            playlistId = playlistId,
                            playerViewModel = playerViewModel,
                            playlistViewModel = playlistViewModel,
                            onBackClick = { navController.popBackStack() },
                            onDeletePlayListClick = { navController.popBackStack() },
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
            ) { backStackEntry ->
                val genreId = backStackEntry.arguments?.getString("genreId")
                if (genreId != null) {
                    ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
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
            ) { backStackEntry ->
                val albumId = backStackEntry.arguments?.getString("albumId")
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
            ) { backStackEntry ->
                val artistId = backStackEntry.arguments?.getString("artistId")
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
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        NavBarStyleSettingsScreen(
                            onBackClick = { navController.popBackStack() },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.NowPlayingSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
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
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        BlurSettingsScreen(
                            onBackClick = { navController.popBackStack() },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(route = Screen.PlaylistImport.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.lostf1sh.pixelplayeross.presentation.importer.PlaylistImportScreen(navController = navController)
                }
            }
            composable(route = Screen.ShuffleModeSettings.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    com.lostf1sh.pixelplayeross.presentation.screens.ShuffleModeSettingsScreen(
                        onBackClick = { navController.popBackStack() }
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
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    EditTransitionScreen(navController = navController)
                }
            }
            composable(Screen.About.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    AboutScreen(
                        navController = navController,
                        viewModel = playerViewModel,
                        onNavigationIconClick = { navController.popBackStack() }
                    )
                }
            }
            composable(Screen.Licenses.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    LicensesScreen(
                        onNavigationIconClick = { navController.popBackStack() }
                    )
                }
            }
            composable(Screen.EasterEgg.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    EasterEggScreen(
                        viewModel = playerViewModel,
                        onNavigationIconClick = { navController.popBackStack() },
                    )
                }
            }
            composable(
                route = Screen.ArtistSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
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
            composable(Screen.ExcludedDirectories.route) {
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
                        onNavigateBack = {
                            navController.popBackStack(Screen.ExcludedDirectories.route, inclusive = true)
                        },
                        isMiniplayerVisible = isMiniplayerVisible
                    )
                }
            }
            composable(
                route = Screen.Equalizer.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    EqualizerScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(
                route = Screen.AdvancedAudio.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.lostf1sh.pixelplayeross.presentation.equalizer.advanced.AdvancedAudioScreen(
                            onBack = { navController.popBackStack() },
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
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this, contentMaxWidth = SettingsContentMaxWidth) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.lostf1sh.pixelplayeross.presentation.equalizer.advanced.HeadphoneCorrectionScreen(
                            onBack = { navController.popBackStack() },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(
                route = Screen.DeviceCapabilities.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.lostf1sh.pixelplayeross.presentation.screens.DeviceCapabilitiesScreen(
                        navController = navController,
                        playerViewModel = playerViewModel
                    )
                }
            }
            composable(Screen.NavidromeDashboard.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.lostf1sh.pixelplayeross.presentation.navidrome.dashboard.NavidromeDashboardScreen(
                        onBack = { navController.popBackStack() },
                        onOpenStreamingSettings = {
                            navController.navigateSafely(Screen.NavidromeStreamingSettings.createRoute())
                        }
                    )
                }
            }
            composable(
                route = Screen.NavidromeStreamingSettings.route,
                arguments = listOf(navArgument("highlightKey") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val highlightKey = backStackEntry.arguments?.getString("highlightKey")
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    ProvideSettingsHighlight(highlightKey) {
                        com.lostf1sh.pixelplayeross.presentation.navidrome.streaming.NavidromeStreamingSettingsScreen(
                            onBack = { navController.popBackStack() },
                            highlightKey = highlightKey
                        )
                    }
                }
            }
            composable(Screen.JellyfinDashboard.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    com.lostf1sh.pixelplayeross.presentation.jellyfin.dashboard.JellyfinDashboardScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
            composable(Screen.CloudDownloads.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    CloudDownloadsScreen(onBack = { navController.popBackStack() })
                }
            }
            composable(Screen.Updates.route) {
                ScreenWrapper(navController = navController, playerViewModel = playerViewModel, animatedVisibilityScope = this) {
                    UpdatesScreen(
                        onBack = { navController.popBackStack() },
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
            ) { backStackEntry ->
                AudioBookmarkFolderScreen(
                    songId = backStackEntry.arguments?.getString("songId").orEmpty(),
                    navController = navController,
                    playerViewModel = playerViewModel,
                    animatedVisibilityScope = this
                )
            }
        }
        NavigationTransitionBackGuard(navController)
    }
}

private fun String.toRoute(): String = when (this) {
    LaunchTab.SEARCH -> Screen.Search.route
    LaunchTab.LIBRARY -> Screen.Library.route
    else -> Screen.Home.route
}

private enum class MainRootDirection {
    FORWARD,
    BACKWARD
}

private const val BOTTOM_NAV_TRANSITION_DURATION = 380

private val BottomNavEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val MAIN_ROOT_TRANSITION_SPEC =
    tween<IntOffset>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION, easing = BottomNavEasing)

private val MAIN_ROOT_FADE_SPEC =
    tween<Float>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION / 2, easing = BottomNavEasing)

private fun mainRootDirection(
    fromRoute: String?,
    toRoute: String?
): MainRootDirection? {
    val fromIndex = mainRootRouteIndex(fromRoute) ?: return null
    val toIndex = mainRootRouteIndex(toRoute) ?: return null
    if (fromIndex == toIndex) return null
    return if (toIndex > fromIndex) MainRootDirection.FORWARD else MainRootDirection.BACKWARD
}

private fun mainRootEnterTransition(
    fromRoute: String?,
    toRoute: String?,
    fallback: () -> EnterTransition
): EnterTransition = when (mainRootDirection(fromRoute, toRoute)) {
    MainRootDirection.FORWARD -> {
        slideInHorizontally(
            animationSpec = MAIN_ROOT_TRANSITION_SPEC,
            initialOffsetX = { (it * 0.5f).toInt() }
        ) + fadeIn(animationSpec = MAIN_ROOT_FADE_SPEC)
    }
    MainRootDirection.BACKWARD -> {
        slideInHorizontally(
            animationSpec = MAIN_ROOT_TRANSITION_SPEC,
            initialOffsetX = { -(it * 0.5f).toInt() }
        ) + fadeIn(animationSpec = MAIN_ROOT_FADE_SPEC)
    }
    null -> fallback()
}

private fun mainRootExitTransition(
    fromRoute: String?,
    toRoute: String?,
    fallback: () -> ExitTransition
): ExitTransition = when (mainRootDirection(fromRoute, toRoute)) {
    MainRootDirection.FORWARD -> {
        slideOutHorizontally(
            animationSpec = MAIN_ROOT_TRANSITION_SPEC,
            targetOffsetX = { -(it * 0.5f).toInt() }
        ) + fadeOut(animationSpec = MAIN_ROOT_FADE_SPEC)
    }
    MainRootDirection.BACKWARD -> {
        slideOutHorizontally(
            animationSpec = MAIN_ROOT_TRANSITION_SPEC,
            targetOffsetX = { (it * 0.5f).toInt() }
        ) + fadeOut(animationSpec = MAIN_ROOT_FADE_SPEC)
    }
    null -> fallback()
}
