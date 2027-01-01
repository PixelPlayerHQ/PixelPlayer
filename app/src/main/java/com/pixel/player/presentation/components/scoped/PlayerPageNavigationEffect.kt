package com.pixel.player.presentation.components.scoped

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import com.pixel.player.presentation.navigation.open
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.collectLatest

/** Opens the album and artist pages asked for in the player. */
@Composable
internal fun PlayerPageNavigationEffect(
    navController: NavHostController,
    playerViewModel: PlayerViewModel
) {
    LaunchedEffect(navController) {
        playerViewModel.pageRequests.collectLatest { page ->
            playerViewModel.collapsePlayerSheet()
            navController.open(page)
        }
    }
}
