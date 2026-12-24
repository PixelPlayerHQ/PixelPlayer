package com.pixel.player.presentation.equalizer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.equalizer.EqualizerDsp
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.presentation.components.DeletePresetDialog
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.RenamePresetDialog
import com.pixel.player.presentation.components.SavePresetDialog
import com.pixel.player.presentation.components.label
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SliderSettingsItem
import com.pixel.player.presentation.screens.SwitchSettingItem
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.roundToInt

private enum class OpenSheet { PRESETS, BANDS }

/**
 * The equalizer: one curve with its presets, and bass boost. Everything rarer sits one level
 * down, in the presets sheet, the full-size band list and the advanced audio screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerScreen(
    onBack: () -> Unit,
    onOpenAdvancedAudio: () -> Unit,
    viewModel: EqualizerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Changes with every step of a drag: passed on as State and only read where it is drawn.
    val levels = viewModel.levels.collectAsStateWithLifecycle()
    var openSheet by rememberSaveable { mutableStateOf<OpenSheet?>(null) }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(viewModel) {
        viewModel.beginEditing()
        onPauseOrDispose {
            // Only this screen shows that the original plays, so it must not outlast it.
            viewModel.setComparing(false)
            viewModel.endEditing()
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_category_equalizer_title),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = { ExpressiveBackButton(onClick = onBack, modifier = Modifier.padding(horizontal = 12.dp)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
                contentPadding = LocalScreenSideMargins.current + TopAppBarDefaults.ContentPadding,
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(LocalScreenSideMargins.current)
                .padding(
                    top = 8.dp,
                    bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
                ),
        ) {
            ExpressiveSettingsGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                SwitchSettingItem(
                    title = stringResource(R.string.settings_category_equalizer_title),
                    subtitle = null,
                    checked = state.sound.isOn,
                    onCheckedChange = viewModel::setEnabled,
                )
                Spacer(Modifier.height(SegmentedRowGap))
                CurveCard(
                    state = state,
                    levels = levels,
                    onOpenPresets = { openSheet = OpenSheet.PRESETS },
                    onSaveAs = { isNaming = true },
                    onUpdate = viewModel::updateEditedPreset,
                    onOpenBands = { openSheet = OpenSheet.BANDS },
                    onUsePersonalSettings = viewModel::usePersonalSettings,
                    viewModel = viewModel,
                )
            }
            Spacer(Modifier.height(12.dp))
            PresetChips(
                state = state,
                onSelect = viewModel::selectPreset,
                onSelectCustom = viewModel::selectCustom,
                onSelectPlaylistPreset = viewModel::resumePlaylistPreset,
            )
            Spacer(Modifier.height(12.dp))
            ExpressiveSettingsGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                BassBoostRow(viewModel)
                Spacer(Modifier.height(SegmentedRowGap))
                AdvancedAudioRow(active = state.sound.advanced, onClick = onOpenAdvancedAudio)
            }
        }
    }

    when (openSheet) {
        OpenSheet.PRESETS -> PresetsSheet(
            state = state,
            onSelect = viewModel::selectPreset,
            onPinnedOrderChange = viewModel::setPinnedPresets,
            onPinnedChange = viewModel::setPresetPinned,
            onRename = { renamingId = it.name },
            onDelete = { deletingId = it.name },
            onDismiss = { openSheet = null },
        )
        OpenSheet.BANDS -> BandListSheet(
            levels = levels,
            onBandChange = viewModel::setBand,
            onBandChangeFinished = viewModel::endGesture,
            onDismiss = { openSheet = null },
        )
        null -> Unit
    }

    if (isNaming) {
        SavePresetDialog(
            isNameTaken = { EqualizerPreset.isLabelTaken(state.savedPresets, it) },
            onDismiss = { isNaming = false },
            onSave = viewModel::saveAs,
        )
    }
    renamingId?.let { id -> state.savedPresets.find { it.name == id } }?.let { preset ->
        RenamePresetDialog(
            currentName = preset.displayName,
            isNameTaken = { EqualizerPreset.isLabelTaken(state.savedPresets, it, exceptId = preset.name) },
            onDismiss = { renamingId = null },
            onRename = { viewModel.renamePreset(preset.name, it) },
        )
    }
    deletingId?.let { id -> state.savedPresets.find { it.name == id } }?.let { preset ->
        DeletePresetDialog(
            name = preset.displayName,
            onDismiss = { deletingId = null },
            onDelete = { viewModel.deletePreset(preset.name) },
        )
    }
}

@Composable
private fun PresetChips(
    state: EqualizerUiState,
    onSelect: (EqualizerPreset) -> Unit,
    onSelectCustom: () -> Unit,
    onSelectPlaylistPreset: () -> Unit,
) {
    val playlistPreset = state.playlistPreset
    val fromPlaylist = state.isPlaylistPresetPlaying
    val showsCustom = state.hasCustomCurve || state.isCustomActive
    val listState = rememberLazyListState()
    val leading = if (playlistPreset != null) 1 else 0
    val selectedIndex = when {
        fromPlaylist -> 0
        state.isCustomActive -> leading
        else -> state.chipPresets.indexOfFirst { it.name == state.activePresetId }
            .takeIf { it >= 0 }
            ?.let { it + leading + if (showsCustom) 1 else 0 }
    }
    // The index too: the active preset's chip can appear, or move, after the preset was picked.
    LaunchedEffect(state.activePresetId, fromPlaylist, selectedIndex) {
        if (selectedIndex == null) return@LaunchedEffect
        withFrameNanos {} // Chips that were just added are laid out by then.
        // Only when it is cut off, so tapping a visible chip does not move the row.
        val layout = listState.layoutInfo
        val isVisible = layout.visibleItemsInfo.any {
            it.index == selectedIndex && it.offset >= 0 &&
                it.offset + it.size <= layout.viewportEndOffset - layout.afterContentPadding
        }
        if (!isVisible) listState.animateScrollToItem(selectedIndex)
    }
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (playlistPreset != null) {
            item(key = "playlist", contentType = "chip") {
                PresetChip(
                    label = stringResource(R.string.eq_playlist_preset_active, playlistPreset.preset.label()),
                    selected = fromPlaylist,
                    onClick = onSelectPlaylistPreset,
                )
            }
        }
        if (showsCustom) {
            item(key = EqualizerPreset.CUSTOM_ID, contentType = "chip") {
                PresetChip(
                    label = stringResource(R.string.eq_preset_custom),
                    selected = !fromPlaylist && state.isCustomActive,
                    onClick = onSelectCustom,
                )
            }
        }
        items(state.chipPresets, key = { it.name }, contentType = { "chip" }) { preset ->
            PresetChip(
                label = preset.label(),
                selected = !fromPlaylist && preset.name == state.activePresetId,
                onClick = { onSelect(preset) },
            )
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else null) },
        shape = if (selected) CircleShape else FilterChipDefaults.shape,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}

@Composable
private fun BassBoostRow(viewModel: EqualizerViewModel) {
    val strength by viewModel.bassStrength.collectAsStateWithLifecycle()
    val off = stringResource(R.string.label_off)
    val db = stringResource(
        R.string.audio_value_db,
        signedDb((strength / 1000.0 * EqualizerDsp.MAX_BASS_BOOST_DB).roundToInt().coerceAtLeast(1)),
    )
    SliderSettingsItem(
        label = stringResource(R.string.presentation_batch_d_eq_bass_boost),
        value = strength.toFloat(),
        valueRange = 0f..1000f,
        steps = 0,
        onValueChange = { viewModel.setBassStrength(it.roundToInt()) },
        onValueChangeFinished = viewModel::commitBassStrength,
        valueText = { if (it == 0f) off else db },
    )
}

@Composable
private fun AdvancedAudioRow(active: ImmutableList<AdvancedEffect>, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val subtitle = if (active.isEmpty()) {
        stringResource(R.string.advanced_audio_entry_subtitle)
    } else {
        // Not joinToString: its lambda is not composable.
        val names = active.map { stringResource(it.labelRes) }
        stringResource(R.string.eq_advanced_active, names.joinToString())
    }
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = stringResource(R.string.advanced_audio_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
