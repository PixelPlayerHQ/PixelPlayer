package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.data.preferences.HomeSections
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.ReorderEntry
import com.pixel.player.presentation.components.ReorderResetDialog
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.rememberKeyReorderState
import com.pixel.player.presentation.components.reorderableRows
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.presentation.viewmodel.HomeSectionsSettingsViewModel
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.toImmutableList

/** The collapsed top bar without the status bar; rows dragged up to it scroll the list. */
private val CollapsedTopBarHeight = 64.dp

/** Chooses which sections Home shows and drags them into order. */
@Composable
fun HomeSectionsSettingsScreen(
    onBackClick: () -> Unit,
    viewModel: HomeSectionsSettingsViewModel = hiltViewModel()
) {
    val sections by viewModel.sections.collectAsStateWithLifecycle()
    var showResetDialog by rememberSaveable { mutableStateOf(false) }

    val order = sections?.order
    val keys = remember(order) { order.orEmpty().map { it.storageKey }.toImmutableList() }
    val entriesByKey = HomeSection.entries.associate { section ->
        section.storageKey to ReorderEntry(
            key = section.storageKey,
            label = stringResource(section.labelRes()),
            icon = rememberVectorPainter(section.icon())
        )
    }

    val listState = rememberLazyListState()
    val bottomClearance = miniPlayerClearance()
    val reorderState = rememberKeyReorderState(
        listState = listState,
        // The current order: a drag can pass two rows before the list is composed again.
        keys = { viewModel.sections.value?.order.orEmpty().map { it.storageKey } },
        onReorder = viewModel::reorder,
        scrollThresholdPadding = PaddingValues(
            top = CollapsedTopBarHeight + WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            bottom = bottomClearance
        )
    )

    CollapsibleTopBarScreen(
        title = stringResource(R.string.home_sections_title),
        onBackClick = onBackClick,
        lazyListState = listState,
        actions = {
            IconButton(
                onClick = { showResetDialog = true },
                enabled = sections != null && sections != HomeSections.DEFAULT,
                modifier = Modifier.padding(end = 8.dp)
            ) {
                Icon(Icons.Rounded.RestartAlt, stringResource(R.string.cd_reset))
            }
        }
    ) { topBar ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
        ) {
            item(key = "home_sections_intro", contentType = "intro") {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_sections_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.home_sections_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            reorderableRows(
                keys = keys,
                entriesByKey = entriesByKey,
                reorderState = reorderState,
                onDropped = viewModel::save
            ) { key ->
                val section = HomeSection.fromStorageKey(key) ?: return@reorderableRows
                SectionSwitch(
                    label = stringResource(section.labelRes()),
                    checked = sections?.shows(section) == true,
                    onCheckedChange = { viewModel.setVisible(section, it) }
                )
            }
        }
    }

    if (showResetDialog) {
        ReorderResetDialog(
            title = stringResource(R.string.home_sections_reset_title),
            body = stringResource(R.string.home_sections_reset_body),
            onReset = viewModel::reset,
            onDismiss = { showResetDialog = false }
        )
    }
}

@Composable
private fun SectionSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    Switch(
        checked = checked,
        onCheckedChange = { isChecked ->
            performAppCompatHapticFeedback(
                view,
                appHapticsConfig,
                if (isChecked) HapticFeedbackConstantsCompat.TOGGLE_ON else HapticFeedbackConstantsCompat.TOGGLE_OFF
            )
            onCheckedChange(isChecked)
        },
        modifier = Modifier.semantics { contentDescription = label }
    )
}

@StringRes
private fun HomeSection.labelRes(): Int = when (this) {
    HomeSection.YOUR_MIX -> R.string.home_your_mix_queue_name
    HomeSection.STATIONS -> R.string.youtube_stations_title
    HomeSection.RECAP -> R.string.home_sections_recap
    HomeSection.CONTINUE_LISTENING -> R.string.library_m3e_continue_listening
    HomeSection.PINNED -> R.string.home_pinned
    HomeSection.DAILY_MIX -> R.string.presentation_batch_b_daily_mix_title
    HomeSection.JUMP_BACK_IN -> R.string.library_m3e_jump_back_in
    HomeSection.SMART_MIX -> R.string.mix_title
    HomeSection.RECENTLY_PLAYED -> R.string.presentation_batch_g_recently_played_title
    HomeSection.RECENTLY_ADDED -> R.string.home_recently_added_title
    HomeSection.LISTENING_STATS -> R.string.presentation_batch_g_stats_overview_title
}

private fun HomeSection.icon(): ImageVector = when (this) {
    HomeSection.YOUR_MIX -> Icons.Rounded.Shuffle
    HomeSection.STATIONS -> Icons.Rounded.Radio
    HomeSection.RECAP -> Icons.Rounded.Celebration
    HomeSection.CONTINUE_LISTENING -> Icons.Rounded.PlayArrow
    HomeSection.PINNED -> Icons.Rounded.PushPin
    HomeSection.DAILY_MIX -> Icons.Rounded.Today
    HomeSection.JUMP_BACK_IN -> Icons.Rounded.Album
    HomeSection.SMART_MIX -> Icons.Rounded.AutoAwesome
    HomeSection.RECENTLY_PLAYED -> Icons.Rounded.History
    HomeSection.RECENTLY_ADDED -> Icons.Rounded.LibraryAdd
    HomeSection.LISTENING_STATS -> Icons.Rounded.BarChart
}
