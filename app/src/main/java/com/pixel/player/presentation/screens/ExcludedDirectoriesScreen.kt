package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.FileExplorerContent
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.viewmodel.ExcludedDirectoriesViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel

/**
 * Excluded directories as a destination rather than a dialog, so it matches the rest of the
 * settings pages.
 *
 * The same [FileExplorerContent] still backs the directory step of the setup wizard, where
 * it stays a dialog because it is one page of that flow rather than somewhere you navigate.
 *
 * Pending include/exclude toggles are staged in the view model and committed once when the
 * screen is left: Done and the back arrow commit before popping, while a system Back or
 * predictive-back swipe at the root pops the destination and the view model commits in
 * `onCleared`. The view model's pending flag keeps every path to a single commit.
 */
@Composable
fun ExcludedDirectoriesScreen(
    playerViewModel: PlayerViewModel,
    onNavigateBack: () -> Unit,
    isMiniplayerVisible: Boolean,
    viewModel: ExcludedDirectoriesViewModel = hiltViewModel()
) {
    val explorer = viewModel.explorer
    val currentPath by explorer.currentPath.collectAsStateWithLifecycle()
    val directory by explorer.directory.collectAsStateWithLifecycle()
    val availableStorages by explorer.availableStorages.collectAsStateWithLifecycle()
    val selectedStorageIndex by explorer.selectedStorageIndex.collectAsStateWithLifecycle()
    val isExplorerReady by explorer.isExplorerReady.collectAsStateWithLifecycle()
    val allAudioFolders by explorer.allAudioFolders.collectAsStateWithLifecycle()
    val isLoadingAllAudioFolders by explorer.isLoadingAllAudioFolders.collectAsStateWithLifecycle()
    val explorerRoot = explorer.rootDirectory()
    val isAtRoot = explorer.isAtRoot()

    LaunchedEffect(explorer) {
        explorer.openExplorerRoot()
    }

    val currentOnNavigateBack by rememberUpdatedState(onNavigateBack)
    val leave: () -> Unit = {
        viewModel.applyPendingRuleChanges()
        currentOnNavigateBack()
    }

    // Inside a subfolder, Back walks up the tree first, the same behaviour the dialog had.
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = !isAtRoot,
        onBack = explorer::navigateUp
    )

    FileExplorerContent(
        currentPath = currentPath,
        directory = directory,
        availableStorages = availableStorages,
        selectedStorageIndex = selectedStorageIndex,
        isReady = isExplorerReady,
        isAtRoot = isAtRoot,
        rootDirectory = explorerRoot,
        onNavigateTo = { explorer.loadDirectory(it) },
        onNavigateUp = explorer::navigateUp,
        onNavigateHome = { explorer.loadDirectory(explorerRoot) },
        onToggleAllowed = viewModel::toggleDirectoryAllowed,
        onRefresh = { explorer.refreshCurrentDirectory() },
        onStorageSelected = explorer::selectStorage,
        onDone = leave,
        onDismiss = leave,
        title = stringResource(R.string.setcat_excluded_directories_title),
        navigationIcon = {
            ExpressiveBackButton(
                onClick = leave,
                modifier = Modifier.padding(start = 8.dp)
            )
        },
        // Leave room for the mini player only while it is actually showing.
        extraBottomPadding = if (isMiniplayerVisible) MiniPlayerHeight else 0.dp,
        allFolders = allAudioFolders,
        isLoadingAllFolders = isLoadingAllAudioFolders,
        onRequestAllFolders = { forceRefresh -> explorer.loadAllAudioFolders(forceRefresh) },
        backHandler = { enabled, onBack ->
            PlayerSheetAwareBackHandler(
                coordinator = playerViewModel.playerSheetBackCoordinator,
                enabled = enabled,
                onBack = onBack
            )
        },
        modifier = Modifier.fillMaxSize()
    )
}
