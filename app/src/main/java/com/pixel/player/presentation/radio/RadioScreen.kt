package com.pixel.player.presentation.radio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.radio.RadioGenres
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.radio.RadioTag
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.navigation.rememberBackAction
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What a station row or tile can do, shared by every section. */
@Immutable
private class StationActions(
    val play: (RadioStation) -> Unit,
    val showDetails: (RadioStation) -> Unit,
    val toggleFavorite: (RadioStation) -> Unit,
)

/**
 * Internet radio: search, favorite and recently played stations, genre chips, and stations
 * popular in a country, trending and most listened, all from the Radio Browser directory.
 */
@Composable
fun RadioScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: RadioViewModel = hiltViewModel(),
) {
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val recents by viewModel.recents.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val selectedTag by viewModel.selectedTag.collectAsStateWithLifecycle()
    val tagStations by viewModel.tagStations.collectAsStateWithLifecycle()
    val countryCode by viewModel.countryCode.collectAsStateWithLifecycle()
    val countryStations by viewModel.countryStations.collectAsStateWithLifecycle()
    val trendingStations by viewModel.trendingStations.collectAsStateWithLifecycle()
    val topStations by viewModel.topStations.collectAsStateWithLifecycle()
    val currentStationUuid by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { RadioStationMedia.stationUuid(it.currentSong?.id) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    var detailStation by remember { mutableStateOf<RadioStation?>(null) }
    var showCountryPicker by rememberSaveable { mutableStateOf(false) }
    var expandedSections by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val toggleSection: (String) -> Unit = { key ->
        expandedSections = if (key in expandedSections) expandedSections - key else expandedSections + key
    }

    val actions = remember(playerViewModel, viewModel) {
        StationActions(
            play = { station ->
                playerViewModel.resumeQueue(
                    songs = listOf(RadioStationMedia.toSong(station)),
                    startIndex = 0,
                    positionMs = 0L,
                    queueName = station.name,
                )
                viewModel.onStationStarted(station)
            },
            showDetails = { detailStation = it },
            toggleFavorite = viewModel::toggleFavorite,
        )
    }

    val locale = LocalConfiguration.current.locales[0]
    val lazyListState = rememberLazyListState()
    // A genre tapped in a station's sheet: its section is near the top, above most of the stations.
    var tagToReveal by remember { mutableStateOf<String?>(null) }
    val tagSectionIndex = tagSectionIndex(favorites, recents, tags)
    LaunchedEffect(tagToReveal, selectedTag, query) {
        if (tagToReveal != null && tagToReveal == selectedTag && query.isBlank()) {
            try {
                lazyListState.animateScrollToItem(tagSectionIndex)
            } finally {
                tagToReveal = null
            }
        }
    }
    val bottomPadding = MiniPlayerHeight +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp

    CollapsibleTopBarScreen(
        title = stringResource(R.string.radio_title),
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState,
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(topBar = topBar, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "subtitle", contentType = "subtitle") {
                Text(
                    text = stringResource(R.string.radio_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, fadeOutSpec = null)
                        .padding(horizontal = 28.dp),
                )
            }
            item(key = "search", contentType = "search") {
                RadioSearchField(
                    query = query,
                    onQueryChange = viewModel::onQueryChange,
                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                )
            }

            if (query.isNotBlank()) {
                searchSection(searchResults, currentStationUuid, favoriteIds, actions, viewModel::retry)
            } else {
                stationTilesSection("favorites", R.string.radio_section_favorites, favorites, currentStationUuid, actions)
                stationTilesSection("recents", R.string.radio_section_recent, recents, currentStationUuid, actions)
                tagSection(tags, selectedTag, viewModel::selectTag)
                selectedTag?.let { tag ->
                    stationListSection(
                        key = "tag",
                        title = { Text(radioTagLabel(tag)) },
                        load = tagStations,
                        expanded = "tag" in expandedSections,
                        onToggleExpanded = toggleSection,
                        currentStationUuid = currentStationUuid,
                        favoriteIds = favoriteIds,
                        actions = actions,
                        onRetry = viewModel::retry,
                    )
                }
                countryCode?.let { code ->
                    stationListSection(
                        key = "country",
                        title = {
                            Text(stringResource(R.string.radio_section_country, countryDisplayName(code, locale)))
                        },
                        headerAction = {
                            AssistChip(
                                onClick = { showCountryPicker = true },
                                label = { Text(code) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                                    )
                                },
                            )
                        },
                        load = countryStations,
                        expanded = "country" in expandedSections,
                        onToggleExpanded = toggleSection,
                        currentStationUuid = currentStationUuid,
                        favoriteIds = favoriteIds,
                        actions = actions,
                        onRetry = viewModel::retry,
                    )
                }
                stationListSection(
                    key = "trending",
                    title = { Text(stringResource(R.string.radio_section_trending)) },
                    load = trendingStations,
                    expanded = "trending" in expandedSections,
                    onToggleExpanded = toggleSection,
                    currentStationUuid = currentStationUuid,
                    favoriteIds = favoriteIds,
                    actions = actions,
                    onRetry = viewModel::retry,
                )
                stationListSection(
                    key = "top",
                    title = { Text(stringResource(R.string.radio_section_top)) },
                    load = topStations,
                    expanded = "top" in expandedSections,
                    onToggleExpanded = toggleSection,
                    currentStationUuid = currentStationUuid,
                    favoriteIds = favoriteIds,
                    actions = actions,
                    onRetry = viewModel::retry,
                )
            }

            item(key = "attribution", contentType = "attribution") {
                Text(
                    text = stringResource(R.string.radio_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .animateItem(fadeInSpec = null, fadeOutSpec = null)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }

    detailStation?.let { station ->
        RadioStationSheet(
            station = station,
            isFavorite = station.uuid in favoriteIds,
            onPlay = {
                actions.play(it)
                detailStation = null
            },
            onToggleFavorite = actions.toggleFavorite,
            onTagClick = { tag ->
                detailStation = null
                viewModel.onQueryChange("")
                if (tag != selectedTag) viewModel.selectTag(tag)
                tagToReveal = tag
            },
            onDismiss = { detailStation = null },
        )
    }

    if (showCountryPicker) {
        val countries by viewModel.countries.collectAsStateWithLifecycle()
        RadioCountrySheet(
            countries = countries,
            selectedCode = countryCode,
            onLoad = viewModel::loadCountries,
            onSelect = { country ->
                viewModel.selectCountry(country.code)
                showCountryPicker = false
            },
            onDismiss = { showCountryPicker = false },
        )
    }
}

@Composable
private fun RadioSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.radio_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.radio_clear_search))
                }
            }
        } else {
            null
        },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun SectionHeader(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            ProvideTextStyle(
                MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
            ) { title() }
        }
        action?.invoke()
    }
}

@Composable
private fun SectionMessage(text: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            TextButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.radio_retry)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SectionLoading(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        LoadingIndicator()
    }
}

private fun LazyListScope.stationTilesSection(
    key: String,
    titleRes: Int,
    stations: ImmutableList<RadioStation>,
    currentStationUuid: String?,
    actions: StationActions,
) {
    if (stations.isEmpty()) return
    item(key = "$key:header", contentType = "header") {
        SectionHeader(
            title = { Text(stringResource(titleRes)) },
            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
        )
    }
    item(key = "$key:row", contentType = "tiles") {
        LazyRow(
            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(stations, key = { it.uuid }, contentType = { "radio_station" }) { station ->
                RadioStationTile(
                    station = station,
                    isCurrent = station.uuid == currentStationUuid,
                    onPlay = actions.play,
                    onShowDetails = actions.showDetails,
                )
            }
        }
    }
}

private fun LazyListScope.tagSection(
    tags: RadioLoad<ImmutableList<RadioTag>>,
    selectedTag: String?,
    onSelect: (String?) -> Unit,
) {
    val ready = tags as? RadioLoad.Ready ?: return
    if (ready.value.isEmpty()) return
    item(key = "tags:header", contentType = "header") {
        SectionHeader(
            title = { Text(stringResource(R.string.radio_section_genres)) },
            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
        )
    }
    item(key = "tags:row", contentType = "chips") {
        LazyRow(
            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ready.value, key = { it.name }, contentType = { "radio_tag_chip" }) { tag ->
                FilterChip(
                    selected = tag.name == selectedTag,
                    onClick = { onSelect(tag.name) },
                    label = { Text(radioTagLabel(tag.name)) },
                )
            }
        }
    }
}

private fun LazyListScope.stationListSection(
    key: String,
    title: @Composable () -> Unit,
    load: RadioLoad<ImmutableList<RadioStation>>,
    expanded: Boolean,
    onToggleExpanded: (String) -> Unit,
    currentStationUuid: String?,
    favoriteIds: ImmutableSet<String>,
    actions: StationActions,
    onRetry: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
) {
    item(key = "$key:header", contentType = "header") {
        SectionHeader(
            title = title,
            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
            action = headerAction,
        )
    }
    when (load) {
        RadioLoad.Idle -> Unit
        RadioLoad.Loading -> item(key = "$key:loading", contentType = "loading") {
            SectionLoading(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
        }
        RadioLoad.Failed -> item(key = "$key:error", contentType = "message") {
            SectionMessage(
                stringResource(R.string.radio_error_loading),
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                onRetry,
            )
        }
        is RadioLoad.Ready -> {
            if (load.value.isEmpty()) {
                item(key = "$key:empty", contentType = "message") {
                    SectionMessage(
                        stringResource(R.string.radio_no_stations),
                        Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                    )
                }
                return
            }
            val visible = if (expanded) load.value else load.value.take(COLLAPSED_SECTION_SIZE)
            items(visible, key = { "$key:${it.uuid}" }, contentType = { "station" }) { station ->
                RadioStationRow(
                    station = station,
                    isCurrent = station.uuid == currentStationUuid,
                    isFavorite = station.uuid in favoriteIds,
                    onPlay = actions.play,
                    onShowDetails = actions.showDetails,
                    onToggleFavorite = actions.toggleFavorite,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .animateItem(),
                )
            }
            if (load.value.size > COLLAPSED_SECTION_SIZE) {
                item(key = "$key:more", contentType = "more") {
                    TextButton(
                        onClick = { onToggleExpanded(key) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .animateItem(fadeInSpec = null, fadeOutSpec = null)
                            .padding(horizontal = 16.dp),
                    ) {
                        Text(stringResource(if (expanded) R.string.radio_show_less else R.string.radio_show_more))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.searchSection(
    results: RadioLoad<ImmutableList<RadioStation>>,
    currentStationUuid: String?,
    favoriteIds: ImmutableSet<String>,
    actions: StationActions,
    onRetry: () -> Unit,
) {
    when (results) {
        RadioLoad.Idle -> item(key = "search:hint", contentType = "message") {
            SectionMessage(
                stringResource(R.string.radio_search_min_length),
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
            )
        }
        RadioLoad.Loading -> item(key = "search:loading", contentType = "loading") {
            SectionLoading(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
        }
        RadioLoad.Failed -> item(key = "search:error", contentType = "message") {
            SectionMessage(
                stringResource(R.string.radio_error_loading),
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                onRetry,
            )
        }
        is RadioLoad.Ready -> {
            if (results.value.isEmpty()) {
                item(key = "search:empty", contentType = "message") {
                    SectionMessage(
                        stringResource(R.string.radio_no_results),
                        Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                    )
                }
            } else {
                items(results.value, key = { "search:${it.uuid}" }, contentType = { "station" }) { station ->
                    RadioStationRow(
                        station = station,
                        isCurrent = station.uuid == currentStationUuid,
                        isFavorite = station.uuid in favoriteIds,
                        onPlay = actions.play,
                        onShowDetails = actions.showDetails,
                        onToggleFavorite = actions.toggleFavorite,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(fadeInSpec = null, fadeOutSpec = null),
                    )
                }
            }
        }
    }
}

/**
 * Position of the selected genre's section in the list: after the subtitle, the search field and
 * the sections above it that have something to show, each a header and a row.
 */
private fun tagSectionIndex(
    favorites: List<RadioStation>,
    recents: List<RadioStation>,
    tags: RadioLoad<ImmutableList<RadioTag>>,
): Int {
    val hasGenres = tags is RadioLoad.Ready && tags.value.isNotEmpty()
    return 2 + 2 * listOf(favorites.isNotEmpty(), recents.isNotEmpty(), hasGenres).count { it }
}

private const val COLLAPSED_SECTION_SIZE = 8

/** A tag as the user reads it: the genre's translated label, else the tag in words. */
@Composable
internal fun radioTagLabel(tag: String): String =
    RadioGenres.labelRes(tag)?.let { stringResource(it) } ?: RadioGenres.displayName(tag)
