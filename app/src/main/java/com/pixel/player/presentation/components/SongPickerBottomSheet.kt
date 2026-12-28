package com.pixel.player.presentation.components

import androidx.annotation.OptIn
import androidx.compose.foundation.LocalIndication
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import com.pixel.player.data.model.StorageFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.screens.TabAnimation
import com.pixel.player.presentation.selection.SongPickerSelection
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.SegmentedRowGap
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongPickerBottomSheet(
    initiallySelectedSongIds: Set<String>,
    onDismiss: () -> Unit,
    /** Gets the songs ticked, in that order, and the ones of [initiallySelectedSongIds] unticked. */
    onConfirm: (added: List<String>, removed: Set<String>) -> Unit,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel()
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    // As they were when the sheet opened: a song that comes or goes meanwhile wasn't changed here.
    val initialSongIds = remember { initiallySelectedSongIds }
    val selection = remember { SongPickerSelection(initialSongIds) }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxSize()
    ) {
        SongPickerContent(
            selection = selection,
            onConfirm = {
                val pickedIds = selection.ids
                val added = pickedIds.filterNot { it in initialSongIds }
                val removed = initialSongIds - pickedIds
                sheetCloser.close { onConfirm(added, removed) }
            },
            playerViewModel = playerViewModel
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun SongPickerContent(
    selection: SongPickerSelection,
    onConfirm: () -> Unit,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel()
) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SheetTitle(
                text = stringResource(R.string.song_picker_title),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 8.dp)
            )
        },
        bottomBar = {
            SongPickerBottomBar(
                confirmLabel = stringResource(R.string.song_picker_action_add),
                confirmDescription = stringResource(R.string.cd_confirm_add_songs),
                onConfirm = onConfirm,
                playerViewModel = playerViewModel
            )
        }
    ) { innerPadding ->
        SongPickerSelectionPane(
            selection = selection,
            modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()),
            contentPadding = PaddingValues(top = 8.dp, bottom = innerPadding.calculateBottomPadding()),
            playerViewModel = playerViewModel
        )
    }
}

/**
 * The bar below a [SongPickerSelectionPane]: the button that confirms the choice and, in a library
 * with songs of a server, the choice between the songs on the device and online.
 *
 * @param confirmDescription Says what the button does where it has no room for [confirmLabel].
 */
@OptIn(UnstableApi::class)
@Composable
fun SongPickerBottomBar(
    confirmLabel: String,
    confirmDescription: String,
    onConfirm: () -> Unit,
    playerViewModel: PlayerViewModel,
    enabled: Boolean = true
) {
    val storageFilter by playerViewModel.playlistPickerStorageFilter.collectAsStateWithLifecycle()
    val hasCloudSongs by playerViewModel.hasCloudSongsFlow.collectAsStateWithLifecycle()

    // The choice outlives the picker, and the last server may be gone since it was made.
    LaunchedEffect(hasCloudSongs, storageFilter) {
        if (hasCloudSongs == false && storageFilter != StorageFilter.OFFLINE) {
            playerViewModel.setPlaylistPickerStorageFilter(StorageFilter.OFFLINE)
        }
    }

    when (hasCloudSongs) {
        // Not read yet.
        null -> Unit
        true -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tabs = listOf(
                StorageFilter.OFFLINE to R.string.library_storage_filter_offline,
                StorageFilter.ONLINE to R.string.library_storage_filter_online
            )
            val selectedTabIndex = tabs.indexOfFirst { it.first == storageFilter }.coerceAtLeast(0)

            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                modifier = Modifier
                    .weight(1f)
                    .shadow(3.dp, CircleShape)
                    // One step above the rows it floats over.
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(5.dp),
                containerColor = Color.Transparent,
                divider = {},
                indicator = {}
            ) {
                tabs.forEachIndexed { index, (filter, labelRes) ->
                    TabAnimation(
                        index = index,
                        title = stringResource(labelRes),
                        selectedIndex = selectedTabIndex,
                        onClick = { playerViewModel.setPlaylistPickerStorageFilter(filter) },
                        transformOrigin = if (index == 0) TransformOrigin(0f, 0.5f) else TransformOrigin(1f, 0.5f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (filter == StorageFilter.OFFLINE) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_phonef),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Cloud,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(labelRes),
                                fontFamily = RoundedSans,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                    }
                }
            }

            FilledIconButton(
                onClick = onConfirm,
                enabled = enabled,
                modifier = Modifier.size(56.dp),
                shapes = IconButtonDefaults.shapes(
                    shape = IconButtonDefaults.mediumRoundShape,
                    pressedShape = IconButtonDefaults.mediumPressedShape
                )
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = confirmDescription,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        false -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            LargeExtendedFloatingActionButton(
                onClick = { if (enabled) onConfirm() },
                modifier = Modifier.align(Alignment.CenterEnd),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = confirmLabel,
                    style = MaterialTheme.typography.titleMediumEmphasized
                )
            }
        }
    }
}
@OptIn(UnstableApi::class)
@Composable
fun SongPickerSelectionPane(
    selection: SongPickerSelection,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 100.dp, top = 20.dp),
    playerViewModel: PlayerViewModel = sharedPlayerViewModel()
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val storageFilter by playerViewModel.playlistPickerStorageFilter.collectAsStateWithLifecycle()
    
    val pagedSongs = playerViewModel.playlistPickerSongs.collectAsLazyPagingItems()
    val pagedFavoriteSongs = playerViewModel.playlistPickerFavoriteSongs.collectAsLazyPagingItems()

    // Null until the first search has an answer. A later one keeps the previous results meanwhile.
    val searchResults by remember(searchQuery, playerViewModel, storageFilter, favoritesOnly) {
        if (searchQuery.isBlank()) {
            flowOf(null)
        } else {
            playerViewModel.searchSongs(searchQuery, storageFilter, favoritesOnly)
                .map<List<Song>, ImmutableList<Song>?> { it.toImmutableList() }
        }
    }.collectAsStateWithLifecycle(initialValue = null)

    val albumShape = appCornerShape(60.dp)

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        SongPickerSearchField(
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = favoritesOnly,
                onClick = { favoritesOnly = !favoritesOnly },
                label = { Text(stringResource(R.string.song_picker_filter_favorites)) },
                shapes = FilterChipDefaults.shapes(),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = favoritesOnly,
                    borderColor = Color.Transparent,
                    selectedBorderColor = Color.Transparent,
                    borderWidth = 0.dp,
                    selectedBorderWidth = 0.dp
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                leadingIcon = {
                    Icon(
                        painter = painterResource(
                            if (favoritesOnly) R.drawable.round_favorite_24
                            else R.drawable.round_favorite_border_24
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize)
                    )
                }
            )
        }

        val results = searchResults
        when {
            searchQuery.isNotBlank() && results != null -> {
                SongPickerList(
                    filteredSongs = results,
                    isLoading = false,
                    selection = selection,
                    albumShape = albumShape,
                    searchQuery = searchQuery,
                    modifier = Modifier.weight(1f),
                    contentPadding = contentPadding
                )
            }
            favoritesOnly -> {
                SongPickerPagingList(
                    pagedSongs = pagedFavoriteSongs,
                    selection = selection,
                    albumShape = albumShape,
                    tabId = LibraryTabId.LIKED,
                    storageFilter = storageFilter,
                    modifier = Modifier.weight(1f),
                    contentPadding = contentPadding
                )
            }
            else -> {
                SongPickerPagingList(
                    pagedSongs = pagedSongs,
                    selection = selection,
                    albumShape = albumShape,
                    tabId = LibraryTabId.SONGS,
                    storageFilter = storageFilter,
                    modifier = Modifier.weight(1f),
                    contentPadding = contentPadding
                )
            }
        }
    }
}

@Composable
private fun SongPickerSearchField(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = searchQuery,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            unfocusedTrailingIconColor = Color.Transparent,
            focusedSupportingTextColor = Color.Transparent,
        ),
        onValueChange = onSearchQueryChange,
        placeholder = { Text(stringResource(R.string.song_picker_search_label)) },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = CircleShape,
        singleLine = true,
        leadingIcon = {
            Icon(Icons.Rounded.Search, contentDescription = null)
        },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchQueryChange("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.cd_clear_search))
                }
            }
        }
    )
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SongPickerPagingList(
    pagedSongs: LazyPagingItems<Song>,
    selection: SongPickerSelection,
    albumShape: androidx.compose.ui.graphics.Shape,
    tabId: LibraryTabId,
    storageFilter: StorageFilter,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 100.dp, top = 20.dp)
) {
    when {
        pagedSongs.loadState.refresh is LoadState.Loading && pagedSongs.itemCount == 0 -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                ContainedLoadingIndicator()
            }
        }

        pagedSongs.loadState.refresh is LoadState.Error && pagedSongs.itemCount == 0 -> {
            val error = (pagedSongs.loadState.refresh as LoadState.Error).error
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = error.localizedMessage ?: stringResource(R.string.song_picker_error_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = { pagedSongs.retry() }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.library_retry), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        pagedSongs.itemCount == 0 && pagedSongs.loadState.refresh is LoadState.NotLoading && pagedSongs.loadState.append.endOfPaginationReached -> {
            SongPickerEmptyState(
                tabId = tabId,
                storageFilter = storageFilter,
                modifier = modifier.padding(bottom = contentPadding.calculateBottomPadding())
            )
        }

        else -> {
            val listState = rememberLazyListState()
            Box(
                modifier = modifier
                    .padding(horizontal = 14.dp)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        bottom = contentPadding.calculateBottomPadding(),
                        top = contentPadding.calculateTopPadding(),
                        start = contentPadding.calculateLeftPadding(LayoutDirection.Ltr)
                    ) + rememberScrollbarInset(listState, rowCount = pagedSongs.itemCount, shown = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
                ) {
                    items(
                        count = pagedSongs.itemCount,
                        key = { index -> pagedSongs.peek(index)?.id ?: "song_picker_paged_$index" },
                        contentType = pagedSongs.itemContentType { "song_picker_song" }
                    ) { index ->
                        val song = pagedSongs[index]
                        val rowShape = getSegmentedItemShape(index, pagedSongs.itemCount)
                        if (song != null) {
                            SongPickerRow(
                                song = song,
                                shape = rowShape,
                                selection = selection,
                                albumShape = albumShape
                            )
                        } else {
                            SongPickerPlaceholderRow(shape = rowShape)
                        }
                    }

                    if (pagedSongs.loadState.append is LoadState.Loading) {
                        item(key = "song_picker_append_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator()
                            }
                        }
                    }

                    if (pagedSongs.loadState.append is LoadState.Error) {
                        item(key = "song_picker_append_error") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Button(onClick = { pagedSongs.retry() }, shapes = ButtonDefaults.shapes()) {
                                    Text(stringResource(R.string.song_picker_load_more), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                ExpressiveScrollBar(
                    listState = listState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(
                            bottom = contentPadding.calculateBottomPadding(),
                            top = contentPadding.calculateTopPadding() + 10.dp
                        )
                )
            }
        }
    }
}

@Composable
private fun SongPickerRow(
    song: Song,
    shape: Shape,
    selection: SongPickerSelection,
    albumShape: Shape
) {
    // Derived, so ticking a song recomposes only its own row.
    val selected by remember(selection, song.id) { derivedStateOf { song.id in selection } }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            // Adds the outer corners of the group to the ones the row draws itself.
            .clip(shape)
            .pressMorphClip(interactionSource)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                selection.set(song.id, !selected)
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = { selection.set(song.id, it) }
        )
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape
                )
        ) {
            SmartImage(
                model = song.albumArtUriString,
                contentDescription = song.title,
                shape = albumShape,
                targetSize = Size(168, 168),
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                titleLabel(song.title),
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                artistLabel(song.displayArtist),
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SongPickerPlaceholderRow(shape: Shape) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = shape
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape
                )
        )
        Spacer(Modifier.width(18.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape
                )
        )
        Spacer(Modifier.width(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .width(132.dp)
                    .height(14.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(12.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape
                    )
            )
        }
    }
}

@Composable
fun SongPickerEmptyState(
    tabId: LibraryTabId,
    storageFilter: StorageFilter,
    modifier: Modifier = Modifier
) {
    val spec = when (tabId) {
        LibraryTabId.LIKED -> when (storageFilter) {
            StorageFilter.ALL -> Triple(R.drawable.round_favorite_24, R.string.lib_empty_liked_all_title, R.string.lib_empty_liked_all_subtitle)
            StorageFilter.OFFLINE -> Triple(R.drawable.round_favorite_24, R.string.lib_empty_liked_offline_title, R.string.lib_empty_liked_offline_subtitle)
            StorageFilter.ONLINE -> Triple(R.drawable.round_favorite_24, R.string.lib_empty_liked_online_title, R.string.lib_empty_liked_online_subtitle)
            StorageFilter.DOWNLOADED -> Triple(R.drawable.round_favorite_24, R.string.lib_empty_liked_downloaded_title, R.string.lib_empty_downloaded_subtitle)
        }
        else -> when (storageFilter) {
            StorageFilter.ALL -> Triple(R.drawable.rounded_music_off_24, R.string.lib_empty_songs_all_title, R.string.lib_empty_songs_all_subtitle)
            StorageFilter.OFFLINE -> Triple(R.drawable.rounded_music_off_24, R.string.lib_empty_songs_offline_title, R.string.lib_empty_songs_offline_subtitle)
            StorageFilter.ONLINE -> Triple(R.drawable.rounded_music_off_24, R.string.lib_empty_songs_online_title, R.string.lib_empty_songs_online_subtitle)
            StorageFilter.DOWNLOADED -> Triple(R.drawable.rounded_music_off_24, R.string.lib_empty_songs_downloaded_title, R.string.lib_empty_downloaded_subtitle)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                tonalElevation = 2.dp
            ) {
                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = spec.first),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(spec.second),
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(spec.third),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SongPickerList(
    filteredSongs: ImmutableList<Song>,
    isLoading: Boolean,
    selection: SongPickerSelection,
    albumShape: androidx.compose.ui.graphics.Shape,
    searchQuery: String = "",
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 100.dp, top = 20.dp)
) {
    if (isLoading) {
        Box(
            modifier
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            ContainedLoadingIndicator()
        }
    } else if (filteredSongs.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp)
                .padding(bottom = contentPadding.calculateBottomPadding()),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    tonalElevation = 2.dp
                ) {
                    Box(
                        modifier = Modifier.size(56.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.rounded_search_24),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank())
                            stringResource(R.string.search_no_results_for_query, searchQuery)
                        else
                            stringResource(R.string.search_no_results_found),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        Box(
            modifier = modifier
                .padding(horizontal = 14.dp)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    bottom = contentPadding.calculateBottomPadding(),
                    top = contentPadding.calculateTopPadding(),
                    start = contentPadding.calculateLeftPadding(LayoutDirection.Ltr)
                ) + rememberScrollbarInset(listState, rowCount = filteredSongs.size, shown = 12.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
            ) {
                itemsIndexed(
                    filteredSongs,
                    key = { _, song -> song.id },
                    contentType = { _, _ -> "song_picker_row" }
                ) { index, song ->
                    SongPickerRow(
                        song = song,
                        shape = getSegmentedItemShape(index, filteredSongs.size),
                        selection = selection,
                        albumShape = albumShape
                    )
                }
            }

            ExpressiveScrollBar(
                listState = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        bottom = contentPadding.calculateBottomPadding(),
                        top = contentPadding.calculateTopPadding() + 10.dp
                    )
            )
        }
    }
}
