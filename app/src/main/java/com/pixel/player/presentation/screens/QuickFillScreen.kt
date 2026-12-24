@file:OptIn(ExperimentalLayoutApi::class)

package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.appCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.withEditableTags
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.DialogSystemBarsStyle
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.SongPickerList
import com.pixel.player.presentation.selection.SongPickerSelection
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.utils.GenreIconProvider
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.utils.foldText
import com.pixel.player.utils.foldedNameOrder
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The built-in and the user's genres, each name once whatever its case, in alphabetical order. */
internal fun quickFillGenres(customGenres: Set<String>): List<String> =
    (GenreIconProvider.DEFAULT_GENRES + customGenres).distinctBy { it.trim().lowercase() }.sortedWith(foldedNameOrder())

/** The genre in this list that [name] means, or the trimmed [name] if there is none. */
internal fun List<String>.genreNamed(name: String): String {
    val trimmed = name.trim()
    return firstOrNull { it.trim().equals(trimmed, ignoreCase = true) } ?: trimmed
}

/** What the user has entered in Quick Fill. The selection can be too big for a `Bundle`. */
private class QuickFillState {
    var step by mutableIntStateOf(0)
    val selection = SongPickerSelection()
    var selectedGenre by mutableStateOf<String?>(null)
    var searchQuery by mutableStateOf("")

    /** The genre being added, while its dialog is open. */
    var newGenre by mutableStateOf<NewGenre?>(null)
}

private data class NewGenre(val name: String = "", val iconRes: Int = GenreIconProvider.SELECTABLE_ICONS.first())

@Composable
fun QuickFillDialog(
    visible: Boolean,
    songs: ImmutableList<Song>,
    customGenres: Set<String>,
    customGenreIcons: Map<String, Int>,
    onDismiss: () -> Unit,
    onApply: (List<Song>, String) -> Unit,
    onAddCustomGenre: (String, Int) -> Unit
) {
    if (visible) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            DialogSystemBarsStyle(background = MaterialTheme.colorScheme.surface)
            val appStorage = LocalContext.current.dataDir
            val editableSongs = remember(songs) { songs.withEditableTags(appStorage).toImmutableList() }
            QuickFillContent(
                songs = editableSongs,
                skippedCount = songs.size - editableSongs.size,
                customGenres = customGenres,
                customGenreIcons = customGenreIcons,
                onDismiss = onDismiss,
                onApply = onApply,
                onAddCustomGenre = onAddCustomGenre
            )
        }
    }
}

@Composable
private fun QuickFillContent(
    songs: ImmutableList<Song>,
    skippedCount: Int,
    customGenres: Set<String>,
    customGenreIcons: Map<String, Int>,
    onDismiss: () -> Unit,
    onApply: (List<Song>, String) -> Unit,
    onAddCustomGenre: (String, Int) -> Unit
) {
    val state = rememberAcrossRecreation("quick_fill") { QuickFillState() }
    var step by state::step
    val selection = state.selection
    var selectedGenre by state::selectedGenre
    var searchQuery by state::searchQuery
    val filteredSongs by produceState(songs, songs, searchQuery) {
        val query = searchQuery
        if (query.isNotBlank()) delay(SearchDebounceMillis)
        value = withContext(Dispatchers.Default) { songs.matching(query) }
    }
    // Includes songs the search hides: Quick Fill changes them too.
    val selectedCount = selection.ids.size
    // The list can hold a whole library, so changes to many songs run off the main thread, one
    // after another in the order they were asked for.
    val selectionScope = rememberCoroutineScope()
    val selectionDispatcher = remember { Dispatchers.Default.limitedParallelism(1) }
    // A song that leaves the list, such as one a sync removed, leaves the selection too.
    LaunchedEffect(songs) {
        withContext(selectionDispatcher) {
            if (selection.ids.isNotEmpty()) {
                selection.retainAll(songs.mapTo(HashSet(songs.size)) { it.id })
            }
        }
    }

    BackHandler {
        if (step > 0) step-- else onDismiss()
    }

    // Each step keeps its place in its own list, and the bar shows whether that is the top.
    val songsBarState = rememberTopAppBarState()
    val genresBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(if (step == 0) songsBarState else genresBarState)
    val stepStates = rememberSaveableStateHolder()
    // The bar at the bottom floats over both lists.
    val roomForBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 100.dp

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            TopAppBar(
                title = {
                    Column {
                        AnimatedContent(targetState = step, label = "Title") { s ->
                            Text(
                                if (s == 0) stringResource(R.string.presentation_batch_b_quick_fill_select_songs)
                                else stringResource(R.string.presentation_batch_b_quick_fill_choose_genre),
                                style = MaterialTheme.typography.titleLargeEmphasized
                            )
                        }
                        if (selectedCount > 0) {
                            Text(
                                pluralStringResource(
                                    R.plurals.presentation_batch_e_n_songs_selected,
                                    selectedCount,
                                    selectedCount
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    ExpressiveBackButton(
                        onClick = { if (step > 0) step-- else onDismiss() },
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                scrollBehavior = scrollBehavior
            )

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val towards = if (targetState > initialState) SlideDirection.Start else SlideDirection.End
                    slideIntoContainer(towards) + fadeIn() togetherWith slideOutOfContainer(towards) + fadeOut()
                },
                modifier = Modifier.weight(1f)
            ) { s ->
                stepStates.SaveableStateProvider(s) {
                    if (s == 0) {
                        Column(modifier = Modifier.fillMaxSize().imePadding()) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                placeholder = { Text(stringResource(R.string.presentation_batch_b_search_songs_label)) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    { IconButton(onClick = { searchQuery = "" }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.cd_clear_search)) } }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent
                                )
                            )

                        if (skippedCount > 0) {
                            Text(
                                text = pluralStringResource(R.plurals.songs_left_out_of_edit, skippedCount, skippedCount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
                            )
                        }

                        SongPickerList(
                            filteredSongs = filteredSongs,
                                isLoading = false,
                                selection = selection,
                                modifier = Modifier.weight(1f),
                                albumShape = CircleShape,
                                contentPadding = PaddingValues(bottom = roomForBar)
                            )
                        }
                    } else {
                        GenreValidatorContent(
                            selectedGenre = selectedGenre,
                            customGenres = customGenres,
                            customGenreIcons = customGenreIcons,
                            onGenreSelected = { selectedGenre = it },
                            newGenre = state.newGenre,
                            onNewGenreChange = { state.newGenre = it },
                            onAddCustomGenre = onAddCustomGenre,
                            contentPadding = PaddingValues(bottom = roomForBar)
                        )
                    }
                }
            }
        }
        
        val isNextEnabled = if (step == 0) selectedCount > 0 else selectedGenre != null
        
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .height(64.dp),
            shape = appCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 6.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step == 0) {
                    // Next is measured first; the longest labels end in an ellipsis.
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                // Matched again here: the list may still show the previous search.
                                val query = searchQuery
                                selectionScope.launch(selectionDispatcher) {
                                    selection.addAll(songs.matching(query).map { it.id })
                                }
                            },
                            shape = RoundedCornerShape(topStart = 50.dp, bottomStart = 50.dp, topEnd = 4.dp, bottomEnd = 4.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxHeight()
                        ) {
                            Text(stringResource(R.string.presentation_batch_b_select_all), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        
                        Spacer(modifier = Modifier.width(2.dp))
                        
                        FilledTonalButton(
                            onClick = { selectionScope.launch(selectionDispatcher) { selection.clear() } },
                            shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 50.dp, bottomEnd = 50.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxHeight()
                        ) {
                            Text(stringResource(R.string.presentation_batch_b_clear), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = run {
                            val genre = selectedGenre
                            if (genre != null) {
                                stringResource(R.string.presentation_batch_b_genre_label_format, genre)
                            } else {
                                stringResource(R.string.presentation_batch_b_select_a_genre)
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                }

                Button(
                    onClick = {
                        if (step == 0) {
                            step = 1
                        } else {
                            val selected = selection.ids
                            val songsToUpdate = songs.filter { it.id in selected }
                            if (songsToUpdate.isNotEmpty() && selectedGenre != null) {
                                onApply(songsToUpdate, selectedGenre!!)
                            }
                        }
                    },
                    enabled = isNextEnabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .height(44.dp)
                ) {
                    Text(
                        text = if (step == 0) stringResource(R.string.cd_next_step)
                        else stringResource(R.string.presentation_batch_b_quick_fill),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        if (step == 0) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private const val SearchDebounceMillis = 150L

/** The songs whose title or artist contains [query]; all of them for a blank one. */
private fun ImmutableList<Song>.matching(query: String): ImmutableList<Song> =
    if (query.isBlank()) {
        this
    } else {
        val text = foldText(query).trim()
        filter { text in foldText(it.title) || text in foldText(it.artist) }.toImmutableList()
    }

@Composable
private fun GenreValidatorContent(
    selectedGenre: String?,
    customGenres: Set<String>,
    customGenreIcons: Map<String, Int>,
    onGenreSelected: (String) -> Unit,
    newGenre: NewGenre?,
    onNewGenreChange: (NewGenre?) -> Unit,
    onAddCustomGenre: (String, Int) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val addCustomCd = stringResource(R.string.presentation_batch_b_add_custom_genre)
    val newGenreLabel = stringResource(R.string.presentation_batch_b_new_genre)
    val addCustomGenreTitle = stringResource(R.string.presentation_batch_b_add_custom_genre_title)
    val genreNameLabel = stringResource(R.string.presentation_batch_b_genre_name_label)
    val selectIconLabel = stringResource(R.string.presentation_batch_b_select_icon)
    val addLabel = stringResource(R.string.presentation_batch_b_add)

    val allGenres = remember(customGenres) { quickFillGenres(customGenres) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        contentPadding = PaddingValues(
            start = 16.dp, 
            end = 16.dp, 
            top = 16.dp, 
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                onClick = { onNewGenreChange(NewGenre()) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                ),
                shape = appCornerShape(16.dp),
                modifier = Modifier.height(80.dp)
            ) {
                 Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                     Column(horizontalAlignment = Alignment.CenterHorizontally) {
                         Icon(Icons.Rounded.Add, addCustomCd, tint = MaterialTheme.colorScheme.primary)
                         Text(newGenreLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                     }
                 }
            }
        }
        
        items(allGenres, key = { it }, contentType = { "genre_card" }) { genre ->
            val isSelected = selectedGenre == genre
            val containerColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
            val contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            
            Card(
                onClick = { onGenreSelected(genre) },
                colors = CardDefaults.cardColors(
                    containerColor = containerColor,
                    contentColor = contentColor
                ),
                shape = appCornerShape(16.dp),
                modifier = Modifier.height(80.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                    ) {
                        SmartImage(
                            model = GenreIconProvider.getGenreImageResource(genre, customGenreIcons),
                            contentDescription = null,
                            targetSize = com.pixel.player.presentation.components.SmartImageCompactListTargetSize,
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            colorFilter = ColorFilter.tint(if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = genre, 
                        style = MaterialTheme.typography.bodyMedium, 
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    
    if (newGenre != null) {
        AppAlertDialog(
            onDismissRequest = { onNewGenreChange(null) },
            title = { Text(addCustomGenreTitle) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newGenre.name,
                        onValueChange = { onNewGenreChange(newGenre.copy(name = it)) },
                        label = { Text(genreNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        selectIconLabel,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(200.dp)
                    ) {
                        items(GenreIconProvider.SELECTABLE_ICONS, key = { it }, contentType = { "genre_icon" }) { iconRes ->
                            val isSelected = newGenre.iconRes == iconRes
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable { onNewGenreChange(newGenre.copy(iconRes = iconRes)) }
                                    .padding(10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(id = iconRes),
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newGenre.name.isNotBlank()) {
                            // A genre that is listed already only gets the new icon.
                            val genre = allGenres.genreNamed(newGenre.name)
                            onAddCustomGenre(genre, newGenre.iconRes)
                            onGenreSelected(genre)
                            onNewGenreChange(null)
                        }
                    }
                ) { Text(addLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            dismissButton = {
                TextButton(onClick = { onNewGenreChange(null) }) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        )
    }
}
