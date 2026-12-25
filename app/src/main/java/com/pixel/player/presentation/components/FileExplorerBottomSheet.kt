@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.presentation.screens.TabAnimation
import com.pixel.player.presentation.viewmodel.DirectoryEntry
import com.pixel.player.presentation.viewmodel.DirectoryListing
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.StorageInfo
import java.io.File
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Composable
fun FileExplorerDialog(
    visible: Boolean,
    currentPath: File,
    directory: DirectoryListing,
    availableStorages: ImmutableList<StorageInfo>,
    selectedStorageIndex: Int,
    isReady: Boolean,
    isAtRoot: Boolean,
    rootDirectory: File,
    onNavigateTo: (File) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateHome: () -> Unit,
    onToggleAllowed: (File) -> Unit,
    onRefresh: () -> Unit,
    onStorageSelected: (Int) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible

    if (transitionState.currentState || transitionState.targetState) {
        Dialog(
            onDismissRequest = {
                if (!isAtRoot) {
                    onNavigateUp()
                } else {
                    onDismiss()
                }
            },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            DialogSystemBarsStyle(background = MaterialTheme.colorScheme.surfaceContainerLow)
            AnimatedVisibility(
                visibleState = transitionState,
                enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(animationSpec = tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(animationSpec = tween(200)),
                label = "file_explorer_dialog"
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    FileExplorerContent(
                        currentPath = currentPath,
                        directory = directory,
                        availableStorages = availableStorages,
                        selectedStorageIndex = selectedStorageIndex,
                        isReady = isReady,
                        isAtRoot = isAtRoot,
                        rootDirectory = rootDirectory,
                        onNavigateTo = onNavigateTo,
                        onNavigateUp = onNavigateUp,
                        onNavigateHome = onNavigateHome,
                        onToggleAllowed = onToggleAllowed,
                        onRefresh = onRefresh,
                        onStorageSelected = onStorageSelected,
                        onDone = onDone,
                        onDismiss = onDismiss,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

/**
 * @param currentPath the folder that was opened last; its entries may still be on the way.
 * @param directory the folder whose entries are listed.
 * @param isReady whether any folder was read yet.
 */
@Composable
fun FileExplorerContent(
    currentPath: File,
    directory: DirectoryListing,
    availableStorages: ImmutableList<StorageInfo>,
    selectedStorageIndex: Int,
    isReady: Boolean,
    isAtRoot: Boolean,
    rootDirectory: File,
    onNavigateTo: (File) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateHome: () -> Unit,
    onToggleAllowed: (File) -> Unit,
    onRefresh: () -> Unit,
    onStorageSelected: (Int) -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.setup_excluded_folders_title),
    leadingContent: @Composable (() -> Unit)? = null,
    /** Replaces the default close button — a hosting screen passes a back arrow here. */
    navigationIcon: @Composable (() -> Unit)? = null,
    /**
     * Extra room under the content. As a full-screen dialog nothing overlaps the bottom;
     * as a navigation destination the mini player floats over it.
     */
    extraBottomPadding: Dp = 0.dp,
    /**
     * Flat list of every audio folder for the "All subfolders" mode. Null hides the mode
     * switcher entirely (the setup wizard keeps the plain tree).
     */
    allFolders: ImmutableList<DirectoryEntry>? = null,
    isLoadingAllFolders: Boolean = false,
    /** Asks the host to (re)build [allFolders]; `true` forces a fresh MediaStore scan. */
    onRequestAllFolders: (forceRefresh: Boolean) -> Unit = {},
    /** Handles Back in the "All subfolders" mode. A screen under the player lets the player go first. */
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { enabled, onBack ->
        BackHandler(enabled = enabled, onBack = onBack)
    },
    modifier: Modifier = Modifier
) {
    val folderListStates = rememberSaveable(saver = FolderListStates.Saver) { FolderListStates() }
    val allFoldersListState = rememberLazyListState()
    val supportsAllFolders = allFolders != null
    var showAllFolders by rememberSaveable { mutableStateOf(false) }
    val isShowingAllFolders = supportsAllFolders && showAllFolders
    val activeListState = if (isShowingAllFolders) allFoldersListState else folderListStates.of(directory.path)
    // Follows the mini player showing/hiding, like the other floating actions in the app.
    val animatedExtraBottomPadding by animateDpAsState(
        targetValue = extraBottomPadding,
        animationSpec = tween(durationMillis = 250),
        label = "file_explorer_fab_bottom_padding"
    )

    LaunchedEffect(isShowingAllFolders) {
        if (isShowingAllFolders) onRequestAllFolders(false)
    }
    // The flat list is a view, not a place in the tree: Back returns to the tree first.
    backHandler(isShowingAllFolders) { showAllFolders = false }
    val safeSelectedStorageIndex = remember(availableStorages, selectedStorageIndex) {
        if (availableStorages.isEmpty()) {
            0
        } else {
            selectedStorageIndex.coerceIn(0, availableStorages.lastIndex)
        }
    }
    val loadingMessage = stringResource(
        if (isReady) R.string.file_explorer_loading else R.string.file_explorer_preparing
    )
    val loadingHint = if (isReady) null else stringResource(R.string.file_explorer_preparing_hint)

    // In a short window, such as a phone on its side, everything above the list leaves it no
    // room. There the list is as tall as the window and pushes the rest out of view.
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    val isShortWindow = windowHeight < 420.dp + 120.dp * LocalDensity.current.fontScale
    val headerScroll = rememberScrollState()
    val headerScrollsAwayFirst = remember(headerScroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f) Offset(0f, -headerScroll.dispatchRawDelta(-available.y)) else Offset.Zero
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    SheetTitle(
                        text = title,
                        textAlign = TextAlign.Center,
                        contentPadding = PaddingValues(0.dp)
                    )
                },
                navigationIcon = {
                    if (navigationIcon != null) {
                        navigationIcon()
                    } else {
                        FilledIconButton(
                            modifier = Modifier.padding(start = 6.dp),
                            onClick = onDismiss,
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.presentation_batch_g_file_explorer_cd_close)
                            )
                        }
                    }
                },
                actions = {
                    FilledIconButton(
                        modifier = Modifier.padding(end = 6.dp),
                        onClick = {
                            if (isShowingAllFolders) onRequestAllFolders(true) else onRefresh()
                        },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.presentation_batch_g_file_explorer_cd_refresh)
                        )
                    }
                },
                contentPadding = LocalScreenSideMargins.current + TopAppBarDefaults.ContentPadding
            )
        },
        contentWindowInsets = WindowInsets.systemBars,
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                modifier = Modifier
                    .padding(LocalScreenSideMargins.current)
                    .padding(end = 12.dp, bottom = animatedExtraBottomPadding),
                onClick = onDone,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Done,
                    contentDescription = stringResource(R.string.presentation_batch_g_file_explorer_cd_done),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(text = stringResource(R.string.presentation_batch_g_file_explorer_done))
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .then(
                    if (isShortWindow) {
                        Modifier.nestedScroll(headerScrollsAwayFirst).verticalScroll(headerScroll)
                    } else {
                        Modifier
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(7.2.dp)
        ) {
            if (availableStorages.size > 1) {
                PrimaryTabRow(
                    modifier = Modifier
                        .padding(LocalScreenSideMargins.current)
                        .fillMaxWidth(),
                    selectedTabIndex = safeSelectedStorageIndex,
                    containerColor = Color.Transparent,
                    indicator = {
                        TabRowDefaults.PrimaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(
                                selectedTabIndex = safeSelectedStorageIndex,
                                matchContentSize = true
                            ),
                            height = 3.dp,
                            color = Color.Transparent
                        )
                    },
                    divider = {}
                ) {
                    availableStorages.forEachIndexed { index, storage ->
                        val storageLabel = stringResource(storage.labelRes, storage.labelNumber)
                        TabAnimation(
                            index = index,
                            title = storageLabel,
                            selectedIndex = safeSelectedStorageIndex,
                            onClick = { onStorageSelected(index) }
                        ) {
                            Text(
                                text = storageLabel,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                fontFamily = RoundedSans
                            )
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.presentation_batch_g_file_explorer_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(LocalScreenSideMargins.current)
                    .padding(top = 10.dp)
                    .padding(horizontal = ExplorerSidePadding)
            )

            if (supportsAllFolders) {
                FileExplorerModeSwitcher(
                    showAllFolders = isShowingAllFolders,
                    onShowAllFoldersChange = { showAllFolders = it },
                    modifier = Modifier
                        .padding(LocalScreenSideMargins.current)
                        .padding(horizontal = ExplorerSidePadding)
                        .padding(top = 4.dp)
                )
            }

            if (!isShowingAllFolders) {
                FileExplorerHeader(
                    modifier = Modifier
                        .padding(LocalScreenSideMargins.current)
                        .padding(horizontal = ExplorerSidePadding),
                    currentPath = currentPath,
                    rootDirectory = rootDirectory,
                    isAtRoot = isAtRoot,
                    onNavigateUp = onNavigateUp,
                    onNavigateHome = onNavigateHome,
                    onNavigateTo = onNavigateTo,
                    navigationEnabled = true
                )
            }

            val listHeight = if (isShortWindow) {
                val bars = innerPadding.calculateTopPadding() + innerPadding.calculateBottomPadding()
                Modifier.height((windowHeight - bars).coerceAtLeast(0.dp))
            } else {
                Modifier.weight(1f)
            }
            Box(modifier = listHeight) {
                if (isShowingAllFolders) {
                    AllFoldersList(
                        folders = allFolders ?: persistentListOf(),
                        isLoading = isLoadingAllFolders,
                        listState = allFoldersListState,
                        extraBottomPadding = extraBottomPadding,
                        onToggleAllowed = onToggleAllowed
                    )
                } else AnimatedContent(
                    targetState = directory,
                    // Ticking a folder changes the list in place.
                    contentKey = { it.path to it.entries?.isEmpty() },
                    label = "directory_content",
                    transitionSpec = {
                        fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(200))
                    }
                ) { (path, entries) ->
                    when {
                        entries == null -> ExplorerLoadingState(
                            message = loadingMessage,
                            supportingText = loadingHint
                        )

                        entries.isEmpty() -> ExplorerEmptyState(text = stringResource(R.string.presentation_batch_g_file_explorer_empty_folders))

                        else -> {
                            val listState = folderListStates.of(path)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .explorerListTopCorners(),
                                contentPadding = screenContentPadding(
                                    start = ExplorerSidePadding,
                                    bottom = 24.dp + extraBottomPadding,
                                    end = ExplorerSidePadding
                                ) + rememberScrollbarInset(listState, rowCount = entries.size, shown = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                state = listState
                            ) {
                                items(entries, key = { it.file.absolutePath }, contentType = { "directory_entry" }) { directoryEntry ->
                                    val displayCount = directoryEntry.totalAudioCount

                                    FileExplorerItem(
                                        file = directoryEntry.file,
                                        audioCount = displayCount,
                                        displayName = directoryEntry.displayName,
                                        isBlocked = directoryEntry.isBlocked,
                                        onNavigate = { onNavigateTo(directoryEntry.file) },
                                        onToggleAllowed = { onToggleAllowed(directoryEntry.file) },
                                        navigationEnabled = true
                                    )
                                }
                                item { Spacer(modifier = Modifier.height(76.dp)) }
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(30.dp)
                        .background(
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            )
                        )
                )
                
                ExpressiveScrollBar(
                    listState = activeListState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(LocalScreenSideMargins.current)
                        .padding(horizontal = ExplorerSidePadding)
                        .padding(
                            top = 6.dp, 
                            bottom = 88.dp
                        )
                )
            }
        }
    }
}

/**
 * A scroll state for each folder: going back up finds the parent where it was left, and two folders
 * that are both drawn during the transition never move each other.
 */
private class FolderListStates {
    private val states = mutableMapOf<String, LazyListState>()

    fun of(folder: File): LazyListState = states.getOrPut(folder.path) { LazyListState() }

    companion object {
        val Saver = listSaver<FolderListStates, Any>(
            save = { saved ->
                saved.states.flatMap { (path, state) ->
                    listOf(path, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }
            },
            restore = { values ->
                FolderListStates().apply {
                    values.chunked(3).forEach { (path, index, offset) ->
                        states[path as String] = LazyListState(index as Int, offset as Int)
                    }
                }
            }
        )
    }
}

@Composable
private fun FileExplorerModeSwitcher(
    showAllFolders: Boolean,
    onShowAllFoldersChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        stringResource(R.string.presentation_batch_g_file_explorer_mode_folders),
        stringResource(R.string.presentation_batch_g_file_explorer_mode_all_subfolders)
    )
    val selectedIndex = if (showAllFolders) 1 else 0
    // Connected Material 3 Expressive button group, so the two modes read as one control.
    ButtonGroup(
        overflowIndicator = { menuState -> ButtonGroupDefaults.OverflowIndicator(menuState) },
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        tabs.forEachIndexed { index, label ->
            customItem(
                buttonGroupContent = {
                    val selected = selectedIndex == index
                    val interactionSource = remember(index) { MutableInteractionSource() }
                    ToggleButton(
                        checked = selected,
                        onCheckedChange = { onShowAllFoldersChange(index == 1) },
                        modifier = Modifier
                            .weight(if (selected) 1.15f else 1f)
                            .animateWidth(interactionSource)
                            .height(52.dp)
                            .semantics { role = Role.Tab },
                        shapes = if (index == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        },
                        colors = ToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            checkedContainerColor = MaterialTheme.colorScheme.primary,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        elevation = null,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        interactionSource = interactionSource
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = RoundedSans,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                menuContent = { menuState ->
                    SelectableDropdownMenuItem(
                        selected = selectedIndex == index,
                        onClick = {
                            onShowAllFoldersChange(index == 1)
                            menuState.dismiss()
                        },
                        text = { Text(label) },
                        shapes = MenuDefaults.itemShape(index = index, count = tabs.size),
                        selectedLeadingIcon = {
                            Icon(imageVector = Icons.Rounded.Check, contentDescription = null)
                        }
                    )
                }
            )
        }
    }
}

private val ExplorerSidePadding = 18.dp

/**
 * Rounds the top corners of the list's rows as they scroll out. Only the drawing is clipped:
 * clipping the list itself would keep its empty sides from taking touches.
 */
@Composable
private fun Modifier.explorerListTopCorners(): Modifier {
    val sides = LocalScreenSideMargins.current
    return drawWithCache {
        val radius = 20.dp.toPx()
        val rows = Path().apply {
            addRoundRect(
                RoundRect(
                    left = (sides.calculateLeftPadding(layoutDirection) + ExplorerSidePadding).toPx(),
                    top = 0f,
                    right = size.width - (sides.calculateRightPadding(layoutDirection) + ExplorerSidePadding).toPx(),
                    // The bottom corners stay square: they are below the list.
                    bottom = size.height + radius,
                    cornerRadius = CornerRadius(radius)
                )
            )
        }
        onDrawWithContent {
            clipRect {
                clipPath(rows) { this@onDrawWithContent.drawContent() }
            }
        }
    }
}

@Composable
private fun AllFoldersList(
    folders: ImmutableList<DirectoryEntry>,
    isLoading: Boolean,
    listState: LazyListState,
    extraBottomPadding: Dp,
    onToggleAllowed: (File) -> Unit
) {
    when {
        folders.isEmpty() && isLoading -> ExplorerLoadingState(
            message = stringResource(R.string.presentation_batch_g_file_explorer_loading_all_subfolders)
        )

        folders.isEmpty() -> ExplorerEmptyState(
            text = stringResource(R.string.presentation_batch_g_file_explorer_empty_folders)
        )

        else -> LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .explorerListTopCorners(),
            contentPadding = screenContentPadding(
                start = ExplorerSidePadding,
                bottom = 24.dp + extraBottomPadding,
                end = ExplorerSidePadding
            ) + rememberScrollbarInset(listState, rowCount = folders.size, shown = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            state = listState
        ) {
            items(folders, key = { it.canonicalPath }, contentType = { "folder_entry" }) { directoryEntry ->
                FileExplorerItem(
                    file = directoryEntry.file,
                    audioCount = directoryEntry.directAudioCount,
                    displayName = directoryEntry.displayName,
                    isBlocked = directoryEntry.isBlocked,
                    onNavigate = {},
                    onToggleAllowed = { onToggleAllowed(directoryEntry.file) },
                    navigationEnabled = false
                )
            }
            item { Spacer(modifier = Modifier.height(76.dp)) }
        }
    }
}

@Composable
private fun ExplorerEmptyState(
    text: String,
    iconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExplorerSidePadding, vertical = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOff,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ExplorerLoadingState(
    message: String,
    supportingText: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExplorerSidePadding, vertical = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ContainedLoadingIndicator()
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (supportingText != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun FileExplorerItem(
    file: File,
    audioCount: Int,
    displayName: String?,
    isBlocked: Boolean,
    onNavigate: () -> Unit,
    onToggleAllowed: () -> Unit,
    navigationEnabled: Boolean
) {
    val shape = RoundedCornerShape(18.dp)

    val isAllowed = !isBlocked

    val containerColor = if (isBlocked) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }

    val contentColor = if (isBlocked) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val badgeColor = if (isBlocked) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.secondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            // Without tree navigation (the flat "All subfolders" list) the whole card toggles.
            .clickable { if (navigationEnabled) onNavigate() else onToggleAllowed() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(shape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = contentColor
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName ?: file.name.ifEmpty { file.path },
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = file.absolutePath,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis
            )
            Text(
                text = stringResource(if (isBlocked) R.string.folder_state_excluded else R.string.folder_state_included),
                style = MaterialTheme.typography.labelMedium,
                color = if (isBlocked) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(
                modifier = Modifier
                    .height(6.dp)
                    .fillMaxWidth()
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = when {
                        audioCount < 0 -> stringResource(R.string.presentation_batch_g_artist_rescan_scanning)
                        audioCount > 99 -> stringResource(R.string.file_explorer_song_count_over_99)
                        else -> pluralStringResource(R.plurals.song_count, audioCount, audioCount)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (navigationEnabled) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = contentColor
            )
        } else {
            Spacer(modifier = Modifier.width(8.dp))
        }

        RadioButton(
            selected = isBlocked,
            onClick = onToggleAllowed,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.onErrorContainer,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileExplorerHeader(
    modifier: Modifier,
    currentPath: File,
    rootDirectory: File,
    isAtRoot: Boolean,
    onNavigateUp: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateTo: (File) -> Unit,
    navigationEnabled: Boolean
) {
    val listState = rememberLazyListState()

    val breadcrumbs by remember(currentPath, rootDirectory) {
        mutableStateOf(buildList {
            var cursor: File? = currentPath
            val rootPath = rootDirectory.path
            while (cursor != null) {
                add(cursor)
                if (cursor.path == rootPath) break
                cursor = cursor.parentFile
            }
            reverse()
        })
    }

    val rootLabel = when (rootDirectory.name) {
        "0", "" -> stringResource(R.string.storage_internal)
        else -> rootDirectory.name
    }

    val showStartFade by remember { derivedStateOf { listState.canScrollBackward } }
    val showEndFade by remember { derivedStateOf { listState.canScrollForward } }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isAtRoot && navigationEnabled) {
                IconButton(
                    onClick = onNavigateUp,
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.presentation_batch_g_file_explorer_cd_navigate_up),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (!isAtRoot) {
                LaunchedEffect(breadcrumbs.size) {
                    if (breadcrumbs.isNotEmpty()) {
                        listState.animateScrollToItem(breadcrumbs.lastIndex)
                    }
                }

                LazyRow(
                    state = listState,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalEdgeFades(24.dp, fadeStart = { showStartFade }, fadeEnd = { showEndFade })
                ) {
                    item { Spacer(modifier = Modifier.width(4.dp)) }

                    items(breadcrumbs.size, key = { breadcrumbs[it].path }, contentType = { "breadcrumb" }) { index ->
                        val file = breadcrumbs[index]
                        val isRoot = file.path == rootDirectory.path
                        val isLast = index == breadcrumbs.lastIndex
                        val label = if (isRoot) rootLabel else file.name.ifEmpty { file.path }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !isLast && navigationEnabled) {
                                        if (isRoot) onNavigateHome() else onNavigateTo(file)
                                    }
                                    .background(
                                        color = if (isLast) {
                                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        shape = CircleShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                if (isRoot) {
                                    Icon(
                                        imageVector = Icons.Rounded.Home,
                                        contentDescription = stringResource(R.string.presentation_batch_g_file_explorer_cd_go_root),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(end = 4.dp)
                                            .size(16.dp)
                                    )
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isLast) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!isLast) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                                )
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.width(12.dp)) }
                }
            }
        }
    }
}
