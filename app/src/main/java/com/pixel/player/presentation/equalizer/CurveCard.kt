package com.pixel.player.presentation.equalizer

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.pixel.player.R
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.presentation.components.label
import com.pixel.player.ui.theme.SegmentedRowCorner
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val HOLD_HINT_MS = 2_000L
private const val SHORT_PRESS_MS = 300L

/** How long a press may still turn out to be the start of a scroll. */
private const val HOLD_DELAY_MS = 100L

private val HoldKeys = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)

/** Name of what plays, the curve, and the tools that act on it. */
@Composable
internal fun CurveCard(
    state: EqualizerUiState,
    levels: State<List<Int>>,
    onOpenPresets: () -> Unit,
    onSaveAs: () -> Unit,
    onUpdate: () -> Unit,
    onOpenBands: () -> Unit,
    onUsePersonalSettings: () -> Unit,
    viewModel: EqualizerViewModel,
    modifier: Modifier = Modifier,
) {
    val plot = remember { BandPlotState() }
    var hint by remember { mutableIntStateOf(0) }
    LaunchedEffect(hint) {
        if (hint == 0) return@LaunchedEffect
        delay(HOLD_HINT_MS)
        hint = 0
    }
    val isOn = state.sound.isOn && !state.sound.isComparing
    val isEditable = isOn && !state.isPlaylistPresetPlaying
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(SegmentedRowCorner),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(bottom = 16.dp)) {
            CardHeader(
                state = state,
                plot = plot,
                levels = levels,
                isHintShown = hint > 0,
                onOpenPresets = onOpenPresets,
                onSaveAs = onSaveAs,
                onUpdate = onUpdate,
            )
            BandPlot(
                levels = levels,
                state = plot,
                isOn = isOn,
                isEditable = isEditable,
                onBandChange = viewModel::setBand,
                onBandChangeFinished = viewModel::endGesture,
                onBandReset = viewModel::resetBand,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(248.dp)
                    .padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
            if (state.isPlaylistPresetPlaying) {
                FilledTonalButton(
                    onClick = onUsePersonalSettings,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.eq_playlist_preset_use_personal))
                }
            } else {
                CurveTools(
                    state = state,
                    isEditable = isEditable,
                    onUndo = viewModel::undo,
                    onOpenBands = onOpenBands,
                    // The header says what the button does, which a band's value would cover.
                    onCompare = { isComparing ->
                        if (isComparing) plot.hideReadout()
                        viewModel.setComparing(isComparing)
                    },
                    onShortPress = {
                        plot.hideReadout()
                        hint++
                    },
                )
            }
        }
    }
}

@Composable
private fun CardHeader(
    state: EqualizerUiState,
    plot: BandPlotState,
    levels: State<List<Int>>,
    isHintShown: Boolean,
    onOpenPresets: () -> Unit,
    onSaveAs: () -> Unit,
    onUpdate: () -> Unit,
) {
    val typography = MaterialTheme.typography
    // A band's value takes two lines and a preset's name often one. Room for both all the time
    // keeps the curve from moving under the finger that touches it.
    val twoLines = with(LocalDensity.current) {
        typography.titleLargeEmphasized.lineHeight.toDp() + typography.bodyMedium.lineHeight.toDp()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = max(72.dp, twoLines + 16.dp))
            .padding(start = 8.dp, end = 16.dp, top = 8.dp),
    ) {
        Crossfade(
            targetState = plot.activeBand != null && state.sound.isOn,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "eqReadout",
            modifier = Modifier.weight(1f),
        ) { showsBand ->
            if (showsBand) {
                BandReadout(plot, levels)
            } else {
                PresetName(state, isHintShown, onOpenPresets)
            }
        }
        if (state.isCustomActive && !state.isPlaylistPresetPlaying) {
            Spacer(Modifier.width(8.dp))
            SaveButton(canUpdate = state.editingPreset != null, onSaveAs = onSaveAs, onUpdate = onUpdate)
        }
    }
}

@Composable
private fun BandReadout(plot: BandPlotState, levels: State<List<Int>>) {
    val band = plot.shownBand
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        LevelText(band, levels)
        Text(
            text = bandLabel(EqualizerPreset.BAND_FREQUENCIES_HZ[band]),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** On its own, so that a step of a drag recomposes one text. */
@Composable
private fun LevelText(band: Int, levels: State<List<Int>>) {
    Text(
        text = stringResource(R.string.audio_value_db, signedDb(levels.value[band])),
        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
    )
}

@Composable
private fun PresetName(state: EqualizerUiState, isHintShown: Boolean, onOpenPresets: () -> Unit) {
    val sound = state.sound
    val title = when {
        sound.isComparing -> stringResource(R.string.eq_editor_comparing)
        state.isPlaylistPresetPlaying -> state.playlistPreset?.preset?.label().orEmpty()
        else -> (state.editingPreset ?: state.activePreset).label()
    }
    val status = when {
        sound.isComparing -> stringResource(R.string.eq_editor_compare_state_original)
        isHintShown -> stringResource(R.string.eq_editor_compare)
        state.isPlaylistPresetPlaying -> stringResource(R.string.eq_state_playlist)
        !sound.isOn -> stringResource(R.string.label_off)
        state.editingPreset != null -> stringResource(R.string.eq_state_edited)
        state.isCustomActive -> stringResource(R.string.eq_state_not_saved)
        sound.isUnchanged -> stringResource(R.string.eq_state_flat)
        else -> null
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                onClickLabel = stringResource(R.string.presentation_batch_d_eq_presets_cd),
                role = Role.Button,
                onClick = onOpenPresets,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Saves an unsaved curve; one started from a saved preset updates that preset first. */
@Composable
private fun SaveButton(canUpdate: Boolean, onSaveAs: () -> Unit, onUpdate: () -> Unit) {
    if (!canUpdate) {
        FilledTonalButton(onClick = onSaveAs, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.action_save), maxLines = 1)
        }
        return
    }
    var isMenuOpen by remember { mutableStateOf(false) }
    val saveNew = stringResource(R.string.equalizer_action_save_new)
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.TonalLeadingButton(onClick = onUpdate) {
                Text(stringResource(R.string.action_save), maxLines = 1)
            }
        },
        trailingButton = {
            Box {
                SplitButtonDefaults.TonalTrailingButton(
                    checked = isMenuOpen,
                    onCheckedChange = { isMenuOpen = it },
                    modifier = Modifier.semantics { contentDescription = saveNew },
                ) {
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(saveNew) },
                        onClick = {
                            isMenuOpen = false
                            onSaveAs()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun CurveTools(
    state: EqualizerUiState,
    isEditable: Boolean,
    onUndo: () -> Unit,
    onOpenBands: () -> Unit,
    onCompare: (Boolean) -> Unit,
    onShortPress: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 16.dp),
    ) {
        FilledTonalIconButton(
            onClick = onUndo,
            enabled = isEditable && state.canUndo,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.eq_editor_undo))
        }
        FilledTonalIconButton(
            onClick = onOpenBands,
            enabled = isEditable,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = stringResource(R.string.eq_all_bands))
        }
        CompareButton(
            isComparing = state.sound.isComparing,
            isEnabled = state.sound.anyEffectOn,
            onCompare = onCompare,
            onShortPress = onShortPress,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Plays the original while held, by a finger or a key. A short tap explains that, and for screen
 * readers the button switches.
 */
@Composable
private fun CompareButton(
    isComparing: Boolean,
    isEnabled: Boolean,
    onCompare: (Boolean) -> Unit,
    onShortPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hold = stringResource(R.string.eq_editor_compare)
    val description = stringResource(
        if (isComparing) R.string.eq_editor_compare_state_original else R.string.eq_editor_compare_state_adjusted
    )
    val compare by rememberUpdatedState(onCompare)
    val explain by rememberUpdatedState(onShortPress)
    var isKeyHeld by remember { mutableStateOf(false) }
    fun holdKey(isHeld: Boolean) {
        if (isKeyHeld == isHeld) return
        isKeyHeld = isHeld
        compare(isHeld)
    }
    // Without the button nothing on the screen could end the comparison.
    DisposableEffect(Unit) { onDispose { compare(false) } }
    val interactionSource = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        color = when {
            isComparing -> colors.primary
            isEnabled -> colors.secondaryContainer
            else -> colors.onSurface.copy(alpha = 0.1f)
        },
        contentColor = when {
            isComparing -> colors.onPrimary
            isEnabled -> colors.onSecondaryContainer
            else -> colors.onSurface.copy(alpha = 0.38f)
        },
        shape = CircleShape,
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(isEnabled) {
                if (!isEnabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        val pressedAt = System.nanoTime()
                        val released = withTimeoutOrNull(HOLD_DELAY_MS) { tryAwaitRelease() } ?: run {
                            compare(true)
                            try {
                                tryAwaitRelease()
                            } finally {
                                compare(false)
                            }
                        }
                        if (released && (System.nanoTime() - pressedAt) / 1_000_000 < SHORT_PRESS_MS) explain()
                    },
                )
            }
            .onFocusChanged { if (!it.isFocused) holdKey(false) }
            .onKeyEvent { event ->
                if (event.key !in HoldKeys) return@onKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> holdKey(true)
                    KeyEventType.KeyUp -> holdKey(false)
                }
                true
            }
            .focusable(enabled = isEnabled, interactionSource = interactionSource)
            .clip(CircleShape)
            .indication(interactionSource, LocalIndication.current)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = description
                if (isEnabled) {
                    onClick(label = hold) {
                        compare(!isComparing)
                        true
                    }
                }
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.eq_compare),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
