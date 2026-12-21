@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.lostf1sh.pixelplayeross.presentation.recap

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.window.core.layout.WindowSizeClass
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.RecapChapter
import com.lostf1sh.pixelplayeross.data.preferences.RecapColorSource
import com.lostf1sh.pixelplayeross.data.preferences.RecapSettings
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.presentation.components.CollapsibleCommonTopBar
import com.lostf1sh.pixelplayeross.presentation.components.ConnectedToggleButtonRow
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely
import com.lostf1sh.pixelplayeross.presentation.screens.SettingsSection
import com.lostf1sh.pixelplayeross.presentation.screens.SwitchSettingItem
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.RecapHubEvent
import com.lostf1sh.pixelplayeross.presentation.viewmodel.RecapHubViewModel
import com.lostf1sh.pixelplayeross.ui.theme.ShapeCache
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

private val RecapHubGutter = 16.dp

/** A story chapter the user can switch off, with its settings texts. */
@Immutable
private data class ChapterToggle(
    val chapter: RecapChapter,
    @param:StringRes val titleRes: Int,
    @param:StringRes val bodyRes: Int
)

/** Every chapter but intro and summary, which always play; in story order. */
private val ChapterToggles: ImmutableList<ChapterToggle> = persistentListOf(
    ChapterToggle(RecapChapter.MINUTES, R.string.recap_chapter_minutes, R.string.recap_chapter_minutes_body),
    ChapterToggle(RecapChapter.MONTHS, R.string.recap_chapter_months, R.string.recap_chapter_months_body),
    ChapterToggle(RecapChapter.CLOCK, R.string.recap_chapter_clock, R.string.recap_chapter_clock_body),
    ChapterToggle(RecapChapter.DEDICATION, R.string.recap_chapter_dedication, R.string.recap_chapter_dedication_body),
    ChapterToggle(RecapChapter.GENRES, R.string.recap_chapter_genres, R.string.recap_chapter_genres_body),
    ChapterToggle(RecapChapter.DECADE, R.string.recap_chapter_decade, R.string.recap_chapter_decade_body),
    ChapterToggle(RecapChapter.TOP_ALBUMS, R.string.recap_chapter_top_albums, R.string.recap_chapter_top_albums_body),
    ChapterToggle(RecapChapter.TOP_ARTISTS, R.string.recap_chapter_top_artists, R.string.recap_chapter_top_artists_body),
    ChapterToggle(RecapChapter.TOP_SONGS, R.string.recap_chapter_top_songs, R.string.recap_chapter_top_songs_body)
)

/**
 * Every recap of the chosen cadence (yearly or monthly) with its mix, plus how the story plays:
 * cadence, auto-advance, colours and which slides show.
 */
@Composable
fun RecapHubScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: RecapHubViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RecapHubEvent.PlayMix -> playerViewModel.playSongs(
                    event.songs,
                    event.songs.first(),
                    queueName = recapMixName(resources, event.period)
                )
                is RecapHubEvent.MixSaved -> playerViewModel.sendToast(event.result.message(resources))
                RecapHubEvent.MixUnavailable ->
                    playerViewModel.sendToast(resources.getString(R.string.recap_mix_unavailable))
            }
        }
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minHeightPx = with(density) { (64.dp + statusBarHeight).toPx() }
    val maxHeightPx = with(density) { 180.dp.toPx() }
    val topBarHeight = remember { Animatable(maxHeightPx) }
    val collapseFraction = 1f - ((topBarHeight.value - minHeightPx) / (maxHeightPx - minHeightPx)).coerceIn(0f, 1f)
    val nestedScrollConnection = remember(minHeightPx, maxHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                val scrollingDown = delta < 0
                if (!scrollingDown && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    return Offset.Zero
                }
                val previous = topBarHeight.value
                val next = (previous + delta).coerceIn(minHeightPx, maxHeightPx)
                val consumed = next - previous
                if (consumed.roundToInt() != 0) scope.launch { topBarHeight.snapTo(next) }
                return if (scrollingDown && next == minHeightPx) Offset.Zero else Offset(0f, consumed)
            }
        }
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) return@LaunchedEffect
        val expand = topBarHeight.value > (minHeightPx + maxHeightPx) / 2 &&
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        val target = if (expand) maxHeightPx else minHeightPx
        if (topBarHeight.value != target) topBarHeight.animateTo(target, spring(stiffness = Spring.StiffnessMedium))
    }

    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val columns = when {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> 3
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> 2
        else -> 1
    }
    val openRecap: (RecapPeriod) -> Unit = { navController.navigateSafely(Screen.Recap.createRoute(it)) }
    val featured = state.entries.firstOrNull()
    val more = remember(state.entries, columns) { state.entries.drop(1).chunked(columns) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection)
    ) {
        val topBarHeightDp = with(density) { topBarHeight.value.toDp() }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topBarHeightDp + 8.dp,
                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "cadence", contentType = "cadence") {
                CadencePicker(cadence = state.settings.cadence, onSelect = viewModel::setCadence)
            }
            when {
                state.isLoading -> item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) { LoadingIndicator() }
                }
                featured == null -> item(key = "empty", contentType = "empty") { EmptyRecaps() }
                else -> {
                    item(key = "featured", contentType = "featured") {
                        FeaturedRecapCard(
                            entry = featured,
                            onOpen = { openRecap(featured.period) },
                            onPlayMix = { viewModel.playMix(featured.period) },
                            onSaveMix = { viewModel.saveMix(featured.period, recapMixName(resources, featured.period)) }
                        )
                    }
                    if (more.isNotEmpty()) {
                        item(key = "moreHeader", contentType = "header") {
                            SectionTitle(stringResource(R.string.recap_hub_more_recaps))
                        }
                        items(more, key = { row -> row.first().period.id }, contentType = { "row" }) { row ->
                            Row(
                                modifier = Modifier.padding(horizontal = RecapHubGutter),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { entry ->
                                    RecapRow(
                                        entry = entry,
                                        onOpen = { openRecap(entry.period) },
                                        onPlayMix = { viewModel.playMix(entry.period) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            item(key = "privacy", contentType = "note") { PrivacyNote() }
            item(key = "story", contentType = "settings") {
                StorySettings(
                    settings = state.settings,
                    onAutoAdvance = viewModel::setAutoAdvance,
                    onColorSource = viewModel::setColorSource
                )
            }
            item(key = "slides", contentType = "settings") {
                SlideSettings(hidden = state.settings.hiddenChapters, onToggle = viewModel::setChapterVisible)
            }
        }
        CollapsibleCommonTopBar(
            title = stringResource(R.string.recap_hub_title),
            collapseFraction = collapseFraction,
            headerHeight = topBarHeightDp,
            onBackClick = { navController.popBackStack() },
            expandedTitleStartPadding = 20.dp
        )
    }
}

@Composable
private fun CadencePicker(cadence: RecapCadence, onSelect: (RecapCadence) -> Unit) {
    val labels = persistentListOf(
        stringResource(R.string.recap_hub_cadence_yearly),
        stringResource(R.string.recap_hub_cadence_monthly)
    )
    Column(modifier = Modifier.padding(horizontal = RecapHubGutter)) {
        ConnectedToggleButtonRow(
            labels = labels,
            selectedIndex = RecapCadence.entries.indexOf(cadence),
            onSelect = { onSelect(RecapCadence.entries[it]) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.recap_hub_cadence_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun FeaturedRecapCard(
    entry: RecapEntry,
    onOpen: () -> Unit,
    onPlayMix: () -> Unit,
    onSaveMix: () -> Unit
) {
    val container = MaterialTheme.colorScheme.primaryContainer
    val content = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        modifier = Modifier
            .padding(horizontal = RecapHubGutter)
            .fillMaxWidth()
            .clip(AbsoluteSmoothCornerShape(28.dp, 60))
            .background(container)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(ShapeCache.expressiveHero)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.recap_intro_kicker),
            style = MaterialTheme.typography.labelLarge,
            fontFamily = rememberRecapFlexFont(weight = 660, width = 110f),
            color = content.copy(alpha = 0.82f)
        )
        Text(
            text = recapEntryTitle(LocalResources.current, entry),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = rememberRecapFlexFont(weight = 840, width = 116f),
            color = content
        )
        Text(
            text = stringResource(
                if (entry.isSoFar) {
                    entry.period.pick(R.string.recap_card_subtitle_so_far, R.string.recap_card_subtitle_so_far_month)
                } else {
                    entry.period.pick(R.string.recap_card_subtitle, R.string.recap_card_subtitle_month)
                }
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = content.copy(alpha = 0.86f)
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onOpen) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.recap_hub_open))
            }
            FilledTonalButton(
                onClick = onPlayMix,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.recap_play_mix))
            }
            TextButton(onClick = onSaveMix, colors = ButtonDefaults.textButtonColors(contentColor = content)) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.recap_save_mix))
            }
        }
    }
}

@Composable
private fun RecapRow(
    entry: RecapEntry,
    onOpen: () -> Unit,
    onPlayMix: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resources = LocalResources.current
    val title = recapEntryTitle(resources, entry)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(
                onClick = onPlayMix,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        R.string.recap_cd_play_mix,
                        recapPeriodLabel(entry.period, resources.configuration.locales[0])
                    )
                )
            }
        }
    }
}

@Composable
private fun EmptyRecaps() {
    Column(
        modifier = Modifier
            .padding(horizontal = RecapHubGutter)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(ShapeCache.expressiveHero)
                .background(MaterialTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        }
        Text(
            text = stringResource(R.string.recap_hub_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.recap_hub_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PrivacyNote() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RecapHubGutter + 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.recap_hub_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = RecapHubGutter + 8.dp, top = 8.dp)
    )
}

@Composable
private fun StorySettings(
    settings: RecapSettings,
    onAutoAdvance: (Boolean) -> Unit,
    onColorSource: (RecapColorSource) -> Unit
) {
    SettingsSection(
        title = stringResource(R.string.recap_hub_section_story),
        icon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) }
    ) {
        Column(
            modifier = Modifier.clip(RoundedCornerShape(24.dp)),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SwitchSettingItem(
                title = stringResource(R.string.recap_settings_auto_advance),
                subtitle = stringResource(R.string.recap_settings_auto_advance_body),
                checked = settings.autoAdvance,
                onCheckedChange = onAutoAdvance,
                leadingIcon = { Icon(Icons.Outlined.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) }
            )
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.recap_settings_colors),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.recap_settings_colors_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ConnectedToggleButtonRow(
                        labels = persistentListOf(
                            stringResource(R.string.recap_color_app_theme),
                            stringResource(R.string.recap_color_artwork)
                        ),
                        selectedIndex = RecapColorSource.entries.indexOf(settings.colorSource),
                        onSelect = { onColorSource(RecapColorSource.entries[it]) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SlideSettings(hidden: Set<RecapChapter>, onToggle: (RecapChapter, Boolean) -> Unit) {
    SettingsSection(
        title = stringResource(R.string.recap_hub_section_slides),
        icon = { Icon(Icons.Outlined.ViewCarousel, contentDescription = null) }
    ) {
        Column(
            modifier = Modifier.clip(RoundedCornerShape(24.dp)),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ChapterToggles.forEach { toggle ->
                SwitchSettingItem(
                    title = stringResource(toggle.titleRes),
                    subtitle = stringResource(toggle.bodyRes),
                    checked = toggle.chapter !in hidden,
                    onCheckedChange = { visible -> onToggle(toggle.chapter, visible) }
                )
            }
        }
        Text(
            text = stringResource(R.string.recap_settings_slides_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
