package com.pixel.player.presentation.equalizer.advanced

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.equalizer.CrossfeedLevel
import com.pixel.player.data.equalizer.HeadphoneCorrection
import com.pixel.player.data.equalizer.NightModePreset
import com.pixel.player.data.equalizer.ParametricEq
import com.pixel.player.data.equalizer.ParametricFilter
import com.pixel.player.data.equalizer.ParametricFilterType
import com.pixel.player.data.equalizer.parametricResponseDb
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.ConnectedToggleButtonRow
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.sliderSemantics
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SettingsSection
import com.pixel.player.presentation.screens.SwitchSettingItem
import com.pixel.player.presentation.settings.search.ScrollToSettingsHighlight
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import com.pixel.player.presentation.screens.SliderSettingsItem
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Settings search keys of the rows on the advanced audio and headphone correction screens. */
object AdvancedAudioSettingKeys {
    const val PARAMETRIC_EQ = "item_advanced_audio_parametric_eq"
    const val HEADPHONE_CORRECTION = "item_advanced_audio_headphone_correction"
    const val VIRTUALIZER = "item_advanced_audio_virtualizer"
    const val LOUDNESS = "item_advanced_audio_loudness"
    const val CROSSFEED = "item_advanced_audio_crossfeed"
    const val NIGHT_MODE = "item_advanced_audio_night_mode"
}

@Composable
fun AdvancedAudioScreen(
    onBack: () -> Unit,
    onOpenHeadphoneCorrection: () -> Unit,
    highlightKey: String? = null,
    viewModel: AdvancedAudioViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var isResetting by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(viewModel) {
        viewModel.beginEditing()
        onPauseOrDispose {
            viewModel.commitParametric()
            viewModel.endEditing()
        }
    }

    val lazyListState = rememberLazyListState()
    ScrollToSettingsHighlight(lazyListState) { key ->
        // Headphone correction, parametric EQ, its filters and their actions come before it.
        val soundEffects = state.parametricEq.filters.size + 3
        when (key) {
            AdvancedAudioSettingKeys.HEADPHONE_CORRECTION -> 0
            AdvancedAudioSettingKeys.PARAMETRIC_EQ -> 1
            AdvancedAudioSettingKeys.VIRTUALIZER, AdvancedAudioSettingKeys.LOUDNESS -> soundEffects
            AdvancedAudioSettingKeys.CROSSFEED -> soundEffects + 1
            AdvancedAudioSettingKeys.NIGHT_MODE -> soundEffects + 2
            else -> null
        }
    }

    CollapsibleTopBarScreen(
        title = stringResource(R.string.advanced_audio_title),
        onBackClick = onBack,
        lazyListState = lazyListState,
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
            ),
        ) {
            // Item order matters: the search highlight above finds its item by index.
            item(key = "headphone_correction") {
                SettingsSection(title = stringResource(R.string.headphone_correction_title), icon = {}) {
                    ExpressiveSettingsGroup {
                        HeadphoneCorrectionRow(
                            correction = state.headphoneCorrection,
                            onClick = onOpenHeadphoneCorrection,
                            onEnabledChange = viewModel::setHeadphoneCorrectionEnabled,
                            modifier = Modifier.settingHighlight(
                                itemKey = AdvancedAudioSettingKeys.HEADPHONE_CORRECTION,
                                highlightKey = highlightKey,
                            ),
                        )
                    }
                }
            }
            item(key = "parametric_eq") {
                ParametricEqSection(
                    eq = state.parametricEq,
                    highlightKey = highlightKey,
                    onEnabledChange = viewModel::setParametricEnabled,
                    onPreampChange = viewModel::setPreamp,
                    onPreampChangeFinished = viewModel::commitParametric,
                )
            }
            itemsIndexed(state.parametricEq.filters, key = { index, _ -> "filter_$index" }, contentType = { _, _ -> "peq_filter" }) { index, filter ->
                FilterRow(
                    index = index,
                    count = state.parametricEq.filters.size,
                    filter = filter,
                    enabled = state.parametricEq.enabled,
                    onClick = { editingIndex = index },
                    onDelete = { viewModel.removeFilter(index) },
                )
            }
            item(key = "parametric_actions") {
                ParametricActions(
                    canAdd = state.parametricEq.filters.size < ParametricEq.MAX_FILTERS,
                    canReset = state.parametricEq.filters.isNotEmpty() || state.parametricEq.preampDb != 0.0,
                    onAdd = { viewModel.addFilter()?.let { editingIndex = it } },
                    onReset = { isResetting = true },
                )
            }
            item(key = "sound_effects") {
                SoundEffectsSection(
                    virtualizerStrength = state.virtualizerStrength,
                    loudnessGainMb = state.loudnessGainMb,
                    keepsSurround = state.keepsSurround,
                    highlightKey = highlightKey,
                    onVirtualizerChange = viewModel::setVirtualizer,
                    onVirtualizerChangeFinished = viewModel::commitVirtualizer,
                    onLoudnessChange = viewModel::setLoudness,
                    onLoudnessChangeFinished = viewModel::commitLoudness,
                )
            }
            item(key = "crossfeed") {
                ChoiceEffectSection(
                    title = stringResource(R.string.crossfeed_title),
                    subtitle = stringResource(R.string.crossfeed_subtitle),
                    icon = { Icon(Icons.Rounded.Hearing, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    checked = state.crossfeedEnabled,
                    onCheckedChange = viewModel::setCrossfeedEnabled,
                    labels = persistentListOf(
                        stringResource(R.string.crossfeed_level_light),
                        stringResource(R.string.crossfeed_level_medium),
                        stringResource(R.string.crossfeed_level_strong),
                    ),
                    selectedIndex = state.crossfeedLevel.ordinal,
                    onSelect = { viewModel.setCrossfeedLevel(CrossfeedLevel.entries[it]) },
                    itemKey = AdvancedAudioSettingKeys.CROSSFEED,
                    highlightKey = highlightKey,
                    isStereoOnly = state.keepsSurround,
                )
            }
            item(key = "night_mode") {
                ChoiceEffectSection(
                    title = stringResource(R.string.night_mode_title),
                    subtitle = stringResource(R.string.night_mode_subtitle),
                    icon = { Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    checked = state.nightModeEnabled,
                    onCheckedChange = viewModel::setNightModeEnabled,
                    labels = persistentListOf(
                        stringResource(R.string.night_mode_light),
                        stringResource(R.string.night_mode_medium),
                        stringResource(R.string.night_mode_strong),
                    ),
                    selectedIndex = state.nightModePreset.ordinal,
                    onSelect = { viewModel.setNightModePreset(NightModePreset.entries[it]) },
                    itemKey = AdvancedAudioSettingKeys.NIGHT_MODE,
                    highlightKey = highlightKey,
                )
            }
        }
    }

    val index = editingIndex
    val filter = index?.let { state.parametricEq.filters.getOrNull(it) }
    if (index != null && filter != null) {
        FilterEditorSheet(
            index = index,
            filter = filter,
            onChange = { viewModel.updateFilter(index, it) },
            onChangeFinished = viewModel::commitParametric,
            onDelete = { viewModel.removeFilter(index) },
            onDismiss = { editingIndex = null },
        )
    }

    if (isResetting) {
        ResetParametricDialog(
            onReset = {
                isResetting = false
                viewModel.resetParametric()
            },
            onDismiss = { isResetting = false },
        )
    }
}

@Composable
private fun ResetParametricDialog(onReset: () -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.parametric_eq_reset_confirm_title)) },
        text = { Text(stringResource(R.string.parametric_eq_reset_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onReset) {
                Text(stringResource(R.string.parametric_eq_reset), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun HeadphoneCorrectionRow(
    correction: HeadphoneCorrection,
    onClick: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = correction.profile
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RectangleShape,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(Icons.Rounded.Headphones, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = profile?.name ?: stringResource(R.string.headphone_correction_none),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (profile != null) {
                        stringResource(R.string.headphone_correction_profile_source, profile.source, profile.rig)
                    } else {
                        stringResource(R.string.headphone_correction_subtitle)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            if (profile != null) {
                val description = stringResource(R.string.headphone_correction_toggle_cd)
                Switch(
                    checked = correction.enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = description },
                )
            } else {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ParametricEqSection(
    eq: ParametricEq,
    highlightKey: String?,
    onEnabledChange: (Boolean) -> Unit,
    onPreampChange: (Double) -> Unit,
    onPreampChangeFinished: () -> Unit,
) {
    SettingsSection(title = stringResource(R.string.parametric_eq_title), icon = {}) {
        ExpressiveSettingsGroup {
            SwitchSettingItem(
                title = stringResource(R.string.parametric_eq_title),
                subtitle = stringResource(R.string.parametric_eq_subtitle),
                checked = eq.enabled,
                onCheckedChange = onEnabledChange,
                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.settingHighlight(
                    itemKey = AdvancedAudioSettingKeys.PARAMETRIC_EQ,
                    highlightKey = highlightKey,
                ),
            )
            Spacer(Modifier.height(SegmentedRowGap))
            ResponseCurve(filters = eq.filters, preampDb = eq.preampDb, active = eq.enabled)
            Spacer(Modifier.height(SegmentedRowGap))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(SegmentedRowCorner),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ValueSlider(
                    label = stringResource(R.string.parametric_eq_preamp),
                    valueText = formatDb(eq.preampDb),
                    value = eq.preampDb.toFloat(),
                    valueRange = -ParametricEq.MAX_PREAMP_DB.toFloat()..0f,
                    onValueChange = { onPreampChange(roundTo(it.toDouble(), 0.5)) },
                    onValueChangeFinished = onPreampChangeFinished,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (eq.filters.isEmpty()) {
            Text(
                text = stringResource(R.string.parametric_eq_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
            )
        }
    }
}

/** Response of the parametric layer from 20 Hz to 20 kHz; computed on change, drawn in the draw phase. */
@Composable
private fun ResponseCurve(filters: List<ParametricFilter>, preampDb: Double, active: Boolean) {
    val response = remember(filters, preampDb) { parametricResponseDb(filters, preampDb, CurveFrequencies) }
    val rangeDb = remember(response) { max(12.0, response.maxOf { abs(it) } + 3.0).toFloat() }
    val curveColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val description = stringResource(R.string.parametric_eq_curve_cd)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(SegmentedRowCorner),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics { contentDescription = description }
                .drawWithCache {
                    val midY = size.height / 2f
                    val gridStrokePx = 1.dp.toPx()
                    val curveStroke = Stroke(width = 2.5.dp.toPx())
                    val path = Path()
                    val lastIndex = (response.size - 1).coerceAtLeast(1)
                    response.forEachIndexed { i, db ->
                        val x = size.width * i / lastIndex
                        val y = midY - (db.toFloat() / rangeDb) * midY
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    onDrawBehind {
                        drawLine(gridColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = gridStrokePx)
                        drawPath(path, curveColor, style = curveStroke)
                    }
                },
        )
    }
}

private val CurveFrequencies = DoubleArray(128) { 20.0 * 1_000.0.pow(it / 127.0) }

@Composable
private fun FilterRow(
    index: Int,
    count: Int,
    filter: ParametricFilter,
    enabled: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val contentAlpha = if (enabled) 1f else 0.6f
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RectangleShape,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = SegmentedRowGap)
            // The first and last filter close the group; the rows inside it morph while pressed.
            .clip(getSegmentedItemShape(index, count))
            .pressMorphClip(interactionSource),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.parametric_eq_filter_title, index + 1, filterTypeLabel(filter.type)),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                )
                Text(
                    text = stringResource(
                        R.string.parametric_eq_filter_summary,
                        formatFrequency(filter.frequencyHz),
                        formatDb(filter.gainDb),
                        formatQ(filter.q),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }
            IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.parametric_eq_delete_filter))
            }
        }
    }
}

@Composable
private fun ParametricActions(canAdd: Boolean, canReset: Boolean, onAdd: () -> Unit, onReset: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        FilledTonalButton(onClick = onAdd, shapes = ButtonDefaults.shapes(), enabled = canAdd) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.parametric_eq_add_filter))
        }
        TextButton(onClick = onReset, shapes = ButtonDefaults.shapes(), enabled = canReset) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.parametric_eq_reset))
        }
    }
}

/** Effects with a single strength; 0 is off, so they need no switch. */
@Composable
private fun SoundEffectsSection(
    virtualizerStrength: Int,
    loudnessGainMb: Int,
    keepsSurround: Boolean,
    highlightKey: String?,
    onVirtualizerChange: (strength: Int) -> Unit,
    onVirtualizerChangeFinished: () -> Unit,
    onLoudnessChange: (gainMb: Int) -> Unit,
    onLoudnessChangeFinished: () -> Unit,
) {
    val off = stringResource(R.string.label_off)
    val percent = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0])
        .format(virtualizerStrength / 1000.0)
    val gain = formatDb(loudnessGainMb / 100.0)
    SettingsSection(title = stringResource(R.string.eq_sound_effects), icon = {}) {
        ExpressiveSettingsGroup {
            SliderSettingsItem(
                label = stringResource(R.string.presentation_batch_d_eq_virtualizer),
                value = virtualizerStrength.toFloat(),
                valueRange = 0f..1000f,
                steps = 0,
                onValueChange = { onVirtualizerChange(it.roundToInt()) },
                onValueChangeFinished = onVirtualizerChangeFinished,
                valueText = { if (it == 0f) off else percent },
                modifier = Modifier.settingHighlight(AdvancedAudioSettingKeys.VIRTUALIZER, highlightKey),
            )
            Spacer(Modifier.height(SegmentedRowGap))
            SliderSettingsItem(
                label = stringResource(R.string.presentation_batch_d_eq_loudness),
                value = loudnessGainMb.toFloat(),
                valueRange = 0f..1000f,
                steps = 0,
                onValueChange = { onLoudnessChange(it.roundToInt()) },
                onValueChangeFinished = onLoudnessChangeFinished,
                valueText = { if (it == 0f) off else gain },
                modifier = Modifier.settingHighlight(AdvancedAudioSettingKeys.LOUDNESS, highlightKey),
            )
        }
        if (keepsSurround) StereoOnlyNote(stringResource(R.string.presentation_batch_d_eq_virtualizer))
    }
}

/** For the output modes that hand surround tracks to Android without mixing them down. */
@Composable
private fun StereoOnlyNote(effect: String) {
    Text(
        text = stringResource(R.string.effect_stereo_only_note, effect),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
    )
}

@Composable
private fun ChoiceEffectSection(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    labels: ImmutableList<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    itemKey: String,
    highlightKey: String?,
    isStereoOnly: Boolean = false,
) {
    SettingsSection(title = title, icon = {}) {
        ExpressiveSettingsGroup(
            modifier = Modifier.settingHighlight(
                itemKey = itemKey,
                highlightKey = highlightKey,
                shape = RoundedCornerShape(SegmentedGroupCorner),
            ),
        ) {
            SwitchSettingItem(
                title = title,
                subtitle = subtitle,
                checked = checked,
                onCheckedChange = onCheckedChange,
                leadingIcon = icon,
            )
            Spacer(Modifier.height(SegmentedRowGap))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(SegmentedRowCorner),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ConnectedToggleButtonRow(
                    labels = labels,
                    selectedIndex = if (checked) selectedIndex else -1,
                    onSelect = onSelect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                )
            }
        }
        if (isStereoOnly) StereoOnlyNote(title)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterEditorSheet(
    index: Int,
    filter: ParametricFilter,
    onChange: (ParametricFilter) -> Unit,
    onChangeFinished: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    AppModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            SheetTitle(
                text = stringResource(R.string.parametric_eq_filter_title, index + 1, filterTypeLabel(filter.type)),
                contentPadding = PaddingValues(0.dp),
            )
            ConnectedToggleButtonRow(
                labels = persistentListOf(
                    stringResource(R.string.parametric_eq_type_peaking),
                    stringResource(R.string.parametric_eq_type_low_shelf),
                    stringResource(R.string.parametric_eq_type_high_shelf),
                ),
                selectedIndex = filter.type.ordinal,
                onSelect = {
                    onChange(filter.copy(type = ParametricFilterType.entries[it]))
                    onChangeFinished()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            ValueSlider(
                label = stringResource(R.string.parametric_eq_frequency),
                valueText = formatFrequency(filter.frequencyHz),
                value = frequencyToPosition(filter.frequencyHz),
                valueRange = 0f..1f,
                onValueChange = { onChange(filter.copy(frequencyHz = positionToFrequency(it))) },
                onValueChangeFinished = onChangeFinished,
            )
            ValueSlider(
                label = stringResource(R.string.parametric_eq_gain),
                valueText = formatDb(filter.gainDb),
                value = filter.gainDb.toFloat(),
                valueRange = -ParametricFilter.MAX_GAIN_DB.toFloat()..ParametricFilter.MAX_GAIN_DB.toFloat(),
                onValueChange = { onChange(filter.copy(gainDb = roundTo(it.toDouble(), 0.1))) },
                onValueChangeFinished = onChangeFinished,
            )
            ValueSlider(
                label = stringResource(R.string.parametric_eq_q),
                valueText = formatQ(filter.q),
                value = qToPosition(filter.q),
                valueRange = 0f..1f,
                onValueChange = { onChange(filter.copy(q = positionToQ(it))) },
                onValueChangeFinished = onChangeFinished,
            )
            FlowRow(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { sheetCloser.close(onDelete) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.parametric_eq_delete_filter))
                }
                FilledTonalButton(onClick = { sheetCloser.close() }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.parametric_eq_done))
                }
            }
        }
    }
}

@Composable
private fun ValueSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        // The slider speaks both texts.
        Row(modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            Text(text = label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Slider(
            state = rememberSyncedSliderState(value = value, valueRange = valueRange),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.sliderSemantics(label, valueText),
        )
    }
}

@Composable
private fun filterTypeLabel(type: ParametricFilterType): String = stringResource(
    when (type) {
        ParametricFilterType.PEAKING -> R.string.parametric_eq_type_peaking
        ParametricFilterType.LOW_SHELF -> R.string.parametric_eq_type_low_shelf
        ParametricFilterType.HIGH_SHELF -> R.string.parametric_eq_type_high_shelf
    }
)

/**
 * "+4.0 dB" in a left-to-right isolate. The digits can be Arabic ones, which on their own would
 * leave the sign and the unit to the direction of the sentence around them.
 */
@Composable
internal fun formatDb(db: Double): String {
    val value = "%+.1f".format(if (abs(db) < 0.05) 0.0 else db)
    return "\u2066" + stringResource(R.string.audio_value_db, value) + "\u2069"
}

@Composable
private fun formatFrequency(hz: Double): String = if (hz < 1_000) {
    stringResource(R.string.audio_value_hz, hz.roundToInt().toString())
} else {
    val khz = hz / 1_000
    stringResource(R.string.audio_value_khz, if (khz < 10) "%.2f".format(khz) else "%.1f".format(khz))
}

private fun formatQ(q: Double): String = "%.2f".format(q)

private fun roundTo(value: Double, step: Double): Double = (value / step).roundToInt() * step

private val FrequencyLogSpan = ln(ParametricFilter.MAX_FREQUENCY_HZ / ParametricFilter.MIN_FREQUENCY_HZ)
private val QLogSpan = ln(ParametricFilter.MAX_Q / ParametricFilter.MIN_Q)

private fun frequencyToPosition(hz: Double): Float =
    (ln(hz / ParametricFilter.MIN_FREQUENCY_HZ) / FrequencyLogSpan).toFloat().coerceIn(0f, 1f)

/** Log scale, rounded to whole Hz. */
private fun positionToFrequency(position: Float): Double =
    (ParametricFilter.MIN_FREQUENCY_HZ * (ParametricFilter.MAX_FREQUENCY_HZ / ParametricFilter.MIN_FREQUENCY_HZ).pow(position.toDouble()))
        .roundToInt().toDouble()

private fun qToPosition(q: Double): Float = (ln(q / ParametricFilter.MIN_Q) / QLogSpan).toFloat().coerceIn(0f, 1f)

/** Log scale, rounded to two decimals. */
private fun positionToQ(position: Float): Double =
    roundTo(ParametricFilter.MIN_Q * (ParametricFilter.MAX_Q / ParametricFilter.MIN_Q).pow(position.toDouble()), 0.01)
