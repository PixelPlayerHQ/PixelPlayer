package com.pixel.player.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Slider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.preferences.LyricsFont
import com.pixel.player.data.preferences.LyricsLineLook
import com.pixel.player.data.preferences.LyricsTextEffect
import com.pixel.player.data.preferences.LyricsTypography
import com.pixel.player.data.preferences.LyricsWordHighlightStyle
import com.pixel.player.data.preferences.MAX_LYRICS_BLUR_STRENGTH
import com.pixel.player.data.preferences.MAX_LYRICS_FONT_SIZE_SP
import com.pixel.player.data.preferences.MIN_LYRICS_BLUR_STRENGTH
import com.pixel.player.data.preferences.MIN_LYRICS_FONT_SIZE_SP
import com.pixel.player.presentation.components.LyricText
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.isOutlined
import com.pixel.player.presentation.components.lyricLooks
import com.pixel.player.presentation.components.outlinedLyricsLayer
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.sliderSemantics
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.WAITING_LYRIC_ALPHA
import com.pixel.player.presentation.components.withLyricsFontSize
import com.pixel.player.presentation.settings.search.ScrollToSettingsHighlight
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.LyricsTypographyViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.SettingsViewModel
import com.pixel.player.presentation.navigation.rememberBackAction
import kotlin.math.roundToInt

@Composable
fun LyricsSettingsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    typographyViewModel: LyricsTypographyViewModel = hiltViewModel(),
    highlightKey: String? = null
) {
    val typography by typographyViewModel.typography.collectAsStateWithLifecycle()
    var upcomingStrengthDraft by remember(typography.upcoming.outlineStrength) {
        mutableFloatStateOf(typography.upcoming.outlineStrength)
    }
    var currentStrengthDraft by remember(typography.current.outlineStrength) {
        mutableFloatStateOf(typography.current.outlineStrength)
    }
    var extraSizeDraft by remember(typography.currentExtraSizeSp) {
        mutableFloatStateOf(typography.currentExtraSizeSp)
    }
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val embeddedLyricsFallbackPolicy by settingsViewModel.embeddedLyricsFallbackPolicy.collectAsStateWithLifecycle()
    var fontSizeDraft by remember(uiState.lyricsFontSizeSp) { mutableFloatStateOf(uiState.lyricsFontSizeSp) }
    var blurStrengthDraft by remember(uiState.animatedLyricsBlurStrength) {
        mutableFloatStateOf(uiState.animatedLyricsBlurStrength)
    }
    var showClearLyricsDialog by remember { mutableStateOf(false) }

    val lazyListState = rememberLazyListState()

    ScrollToSettingsHighlight(lazyListState) { key ->
        when (key) {
            "item_lyrics_source_priority",
            "item_lyrics_embedded_fallback",
            "item_lyrics_reset_imported" -> 4
            "item_lyrics_upcoming_look" -> 2
            "item_lyrics_current_look",
            "item_lyrics_current_size",
            "item_lyrics_look_reset" -> 3
            else -> 1
        }
    }

    CollapsibleTopBarScreen(
        title = stringResource(R.string.setcat_lyrics_title),
        onBackClick = rememberBackAction(navController),
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            )
        ) {
            item(key = "lyrics_preview") {
                LyricsSettingsSubsection(title = stringResource(R.string.settings_lyrics_preview_section)) {
                    LyricsSettingsPreview(
                        fontSizeSp = fontSizeDraft,
                        typography = LyricsTypography(
                            upcoming = typography.upcoming.copy(outlineStrength = upcomingStrengthDraft),
                            current = typography.current.copy(outlineStrength = currentStrengthDraft),
                            currentExtraSizeSp = extraSizeDraft
                        )
                    )
                }
            }

            item(key = "lyrics_readability") {
                LyricsSettingsSubsection(title = stringResource(R.string.setcat_lyrics_readability_section)) {
                    LyricsSliderItem(
                        title = stringResource(R.string.setcat_lyrics_font_size_title),
                        subtitle = stringResource(R.string.setcat_lyrics_font_size_subtitle),
                        valueText = stringResource(R.string.setcat_lyrics_font_size_value, fontSizeDraft),
                        icon = Icons.Rounded.FormatSize,
                        value = fontSizeDraft,
                        valueRange = MIN_LYRICS_FONT_SIZE_SP..MAX_LYRICS_FONT_SIZE_SP,
                        steps = (MAX_LYRICS_FONT_SIZE_SP - MIN_LYRICS_FONT_SIZE_SP).toInt() - 1,
                        onValueChange = { fontSizeDraft = it },
                        onValueChangeFinished = { settingsViewModel.setLyricsFontSize(fontSizeDraft) },
                        modifier = Modifier.settingHighlight("item_lyrics_font_size", highlightKey)
                    )

                    ThemeSelectorItem(
                        label = stringResource(R.string.lyrics_highlight_style_title),
                        description = stringResource(R.string.lyrics_highlight_style_subtitle),
                        options = mapOf(
                            LyricsWordHighlightStyle.WIPE.storageValue to
                                stringResource(R.string.lyrics_highlight_style_wipe),
                            LyricsWordHighlightStyle.FADE.storageValue to
                                stringResource(R.string.lyrics_highlight_style_fade),
                            LyricsWordHighlightStyle.CLASSIC.storageValue to
                                stringResource(R.string.lyrics_highlight_style_classic)
                        ),
                        optionDescriptions = mapOf(
                            LyricsWordHighlightStyle.WIPE.storageValue to
                                stringResource(R.string.lyrics_highlight_style_wipe_desc),
                            LyricsWordHighlightStyle.FADE.storageValue to
                                stringResource(R.string.lyrics_highlight_style_fade_desc),
                            LyricsWordHighlightStyle.CLASSIC.storageValue to
                                stringResource(R.string.lyrics_highlight_style_classic_desc)
                        ),
                        selectedKey = uiState.lyricsWordHighlightStyle.storageValue,
                        onSelectionChanged = { key ->
                            settingsViewModel.setLyricsWordHighlightStyle(LyricsWordHighlightStyle.fromStorage(key))
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Gradient, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_word_highlight", highlightKey)
                    )

                    SwitchSettingItem(
                        title = stringResource(R.string.lyrics_duet_layout_title),
                        subtitle = stringResource(R.string.lyrics_duet_layout_subtitle),
                        checked = uiState.lyricsDuetLayoutEnabled,
                        onCheckedChange = settingsViewModel::setLyricsDuetLayoutEnabled,
                        leadingIcon = {
                            Icon(Icons.Rounded.Groups, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_duet_layout", highlightKey)
                    )

                    SwitchSettingItem(
                        title = stringResource(R.string.lyrics_background_vocals_title),
                        subtitle = stringResource(R.string.lyrics_background_vocals_subtitle),
                        checked = uiState.showLyricsBackgroundVocals,
                        onCheckedChange = settingsViewModel::setShowLyricsBackgroundVocals,
                        leadingIcon = {
                            Icon(Icons.Rounded.Mic, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_background_vocals", highlightKey)
                    )

                    SwitchSettingItem(
                        title = stringResource(R.string.lyrics_on_player_title),
                        subtitle = stringResource(R.string.lyrics_on_player_subtitle),
                        checked = uiState.showLyricsOnPlayer,
                        onCheckedChange = settingsViewModel::setShowLyricsOnPlayer,
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.rounded_lyrics_24),
                                null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_on_player", highlightKey)
                    )

                    SwitchSettingItem(
                        title = stringResource(R.string.setting_lyrics_keep_screen_on_title),
                        subtitle = stringResource(R.string.setting_lyrics_keep_screen_on_subtitle),
                        checked = uiState.lyricsAlwaysKeepScreenOn,
                        onCheckedChange = settingsViewModel::setLyricsAlwaysKeepScreenOn,
                        leadingIcon = {
                            Icon(Icons.Rounded.BrightnessHigh, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_keep_screen_on", highlightKey)
                    )

                    val blurAvailable = uiState.useAnimatedLyrics
                    SwitchSettingItem(
                        title = stringResource(R.string.presentation_batch_f_exp_lyric_blur_title),
                        subtitle = if (blurAvailable) {
                            stringResource(R.string.presentation_batch_f_exp_lyric_blur_subtitle)
                        } else {
                            stringResource(R.string.setcat_lyrics_blur_requires_animated)
                        },
                        checked = uiState.animatedLyricsBlurEnabled,
                        onCheckedChange = settingsViewModel::setAnimatedLyricsBlurEnabled,
                        enabled = blurAvailable,
                        leadingIcon = {
                            Icon(Icons.Rounded.BlurOn, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_animated_blur", highlightKey)
                    )

                    AnimatedVisibility(
                        visible = blurAvailable && uiState.animatedLyricsBlurEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        LyricsSliderItem(
                            title = stringResource(R.string.presentation_batch_f_exp_blur_strength),
                            subtitle = stringResource(R.string.presentation_batch_f_exp_blur_strength_subtitle),
                            valueText = stringResource(
                                R.string.presentation_batch_f_exp_blur_strength_value,
                                blurStrengthDraft
                            ),
                            icon = Icons.Outlined.LinearScale,
                            value = blurStrengthDraft,
                            valueRange = MIN_LYRICS_BLUR_STRENGTH..MAX_LYRICS_BLUR_STRENGTH,
                            steps = ((MAX_LYRICS_BLUR_STRENGTH - MIN_LYRICS_BLUR_STRENGTH) * 10).roundToInt() - 1,
                            onValueChange = { blurStrengthDraft = it },
                            onValueChangeFinished = {
                                settingsViewModel.setAnimatedLyricsBlurStrength(blurStrengthDraft)
                            }
                        )
                    }
                }
            }

            item(key = "lyrics_upcoming_look") {
                LyricsSettingsSubsection(title = stringResource(R.string.lyrics_typography_upcoming_section)) {
                    LyricsLookItems(
                        look = typography.upcoming,
                        fontDescription = stringResource(R.string.lyrics_typography_upcoming_font_subtitle),
                        outlineStrength = upcomingStrengthDraft,
                        onOutlineStrengthChange = { upcomingStrengthDraft = it },
                        onOutlineStrengthChangeFinished = {
                            val strength = upcomingStrengthDraft
                            typographyViewModel.updateUpcoming { it.copy(outlineStrength = strength) }
                        },
                        onLookChange = typographyViewModel::updateUpcoming,
                        fontModifier = Modifier.settingHighlight("item_lyrics_upcoming_look", highlightKey)
                    )
                }
            }

            item(key = "lyrics_current_look") {
                LyricsSettingsSubsection(title = stringResource(R.string.lyrics_typography_current_section)) {
                    LyricsLookItems(
                        look = typography.current,
                        fontDescription = stringResource(R.string.lyrics_typography_current_font_subtitle),
                        outlineStrength = currentStrengthDraft,
                        onOutlineStrengthChange = { currentStrengthDraft = it },
                        onOutlineStrengthChangeFinished = {
                            val strength = currentStrengthDraft
                            typographyViewModel.updateCurrent { it.copy(outlineStrength = strength) }
                        },
                        onLookChange = typographyViewModel::updateCurrent,
                        fontModifier = Modifier.settingHighlight("item_lyrics_current_look", highlightKey)
                    )

                    val resources = LocalResources.current
                    SliderSettingsItem(
                        label = stringResource(R.string.lyrics_typography_extra_size_title),
                        value = extraSizeDraft,
                        valueRange = 0f..LyricsTypography.MAX_EXTRA_SIZE_SP,
                        steps = LyricsTypography.MAX_EXTRA_SIZE_SP.toInt() - 1,
                        onValueChange = { extraSizeDraft = it.roundToInt().toFloat() },
                        onValueChangeFinished = { typographyViewModel.setCurrentExtraSize(extraSizeDraft) },
                        valueText = {
                            resources.getString(R.string.lyrics_typography_extra_size_value, it.roundToInt())
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_current_size", highlightKey)
                    )

                    SettingsItem(
                        title = stringResource(R.string.lyrics_typography_reset_title),
                        subtitle = stringResource(R.string.lyrics_typography_reset_subtitle),
                        leadingIcon = {
                            Icon(Icons.Rounded.RestartAlt, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_look_reset", highlightKey),
                        onClick = typographyViewModel::reset
                    )
                }
            }

            item(key = "lyrics_management") {
                LyricsSettingsSubsection(
                    title = stringResource(R.string.setcat_lyrics_management),
                    addBottomSpace = false
                ) {
                    val onlineLyricsTitle = stringResource(R.string.setcat_external_lyrics_title)
                    val needsOnlineLyrics = stringResource(R.string.lyrics_option_needs_online, onlineLyricsTitle)
                    SwitchSettingItem(
                        title = onlineLyricsTitle,
                        subtitle = stringResource(R.string.setcat_external_lyrics_subtitle),
                        checked = uiState.externalLyricsEnabled,
                        onCheckedChange = settingsViewModel::setExternalLyricsEnabled,
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.rounded_lyrics_24),
                                null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    )
                    ThemeSelectorItem(
                        label = stringResource(R.string.setcat_lyrics_source_priority_label),
                        description = stringResource(R.string.setcat_lyrics_source_priority_desc),
                        options = mapOf(
                            LyricsSourcePreference.EMBEDDED_FIRST.name to stringResource(R.string.setcat_lyrics_embedded_first),
                            LyricsSourcePreference.API_FIRST.name to stringResource(R.string.setcat_lyrics_online_first),
                            LyricsSourcePreference.LOCAL_FIRST.name to stringResource(R.string.setcat_lyrics_local_first)
                        ),
                        optionDescriptions = if (uiState.externalLyricsEnabled) {
                            emptyMap()
                        } else {
                            mapOf(LyricsSourcePreference.API_FIRST.name to needsOnlineLyrics)
                        },
                        disabledOptionKeys = if (uiState.externalLyricsEnabled) {
                            emptySet()
                        } else {
                            setOf(LyricsSourcePreference.API_FIRST.name)
                        },
                        selectedKey = uiState.lyricsSourcePreference.name,
                        onSelectionChanged = { key ->
                            settingsViewModel.setLyricsSourcePreference(LyricsSourcePreference.fromName(key))
                        },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.rounded_lyrics_24),
                                null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_source_priority", highlightKey)
                    )
                    ThemeSelectorItem(
                        label = stringResource(R.string.settings_lyrics_embedded_fallback_title),
                        description = stringResource(R.string.settings_lyrics_embedded_fallback_subtitle),
                        options = mapOf(
                            EmbeddedLyricsFallbackPolicy.ASK.name to
                                stringResource(R.string.settings_lyrics_embedded_fallback_ask),
                            EmbeddedLyricsFallbackPolicy.GO_ONLINE.name to
                                stringResource(R.string.settings_lyrics_embedded_fallback_online),
                            EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED.name to
                                stringResource(R.string.settings_lyrics_embedded_fallback_keep)
                        ),
                        optionDescriptions = if (uiState.externalLyricsEnabled) {
                            emptyMap()
                        } else {
                            mapOf(EmbeddedLyricsFallbackPolicy.GO_ONLINE.name to needsOnlineLyrics)
                        },
                        disabledOptionKeys = if (uiState.externalLyricsEnabled) {
                            emptySet()
                        } else {
                            setOf(EmbeddedLyricsFallbackPolicy.GO_ONLINE.name)
                        },
                        selectedKey = embeddedLyricsFallbackPolicy.name,
                        onSelectionChanged = { key ->
                            settingsViewModel.setEmbeddedLyricsFallbackPolicy(EmbeddedLyricsFallbackPolicy.fromName(key))
                        },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.rounded_lyrics_24),
                                null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_embedded_fallback", highlightKey)
                    )
                    SettingsItem(
                        title = stringResource(R.string.setcat_reset_imported_lyrics_title),
                        subtitle = stringResource(R.string.setcat_reset_imported_lyrics_subtitle),
                        leadingIcon = {
                            Icon(Icons.Outlined.ClearAll, null, tint = MaterialTheme.colorScheme.secondary)
                        },
                        modifier = Modifier.settingHighlight("item_lyrics_reset_imported", highlightKey),
                        onClick = { showClearLyricsDialog = true }
                    )
                }
            }
        }
    }

    if (showClearLyricsDialog) {
        AppAlertDialog(
            icon = { Icon(Icons.Outlined.Warning, null) },
            title = { Text(stringResource(R.string.dialog_reset_lyrics_title)) },
            text = { Text(stringResource(R.string.dialog_cannot_undo)) },
            onDismissRequest = { showClearLyricsDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearLyricsDialog = false
                        playerViewModel.resetAllLyrics()
                    }
                ) {
                    Text(stringResource(R.string.confirm), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLyricsDialog = false }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }
}

@Composable
private fun LyricsSettingsSubsection(
    title: String,
    addBottomSpace: Boolean = true,
    content: @Composable () -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
    }
    if (addBottomSpace) {
        Spacer(modifier = Modifier.height(10.dp))
    }
}

/** The font, weight and effect of one kind of lyrics line. */
@Composable
private fun LyricsLookItems(
    look: LyricsLineLook,
    fontDescription: String,
    outlineStrength: Float,
    onOutlineStrengthChange: (Float) -> Unit,
    onOutlineStrengthChangeFinished: () -> Unit,
    onLookChange: ((LyricsLineLook) -> LyricsLineLook) -> Unit,
    fontModifier: Modifier
) {
    ThemeSelectorItem(
        label = stringResource(R.string.lyrics_typography_font_title),
        description = fontDescription,
        options = LyricsFont.entries.associate { it.storageValue to stringResource(it.labelRes) },
        selectedKey = look.font.storageValue,
        onSelectionChanged = { key -> onLookChange { it.copy(font = LyricsFont.fromStorage(key)) } },
        leadingIcon = {
            Icon(Icons.Rounded.TextFields, null, tint = MaterialTheme.colorScheme.secondary)
        },
        modifier = fontModifier
    )

    val automaticWeight = stringResource(R.string.lyrics_typography_weight_auto)
    ThemeSelectorItem(
        label = stringResource(R.string.lyrics_typography_weight_title),
        description = stringResource(R.string.lyrics_typography_weight_subtitle),
        options = mapOf(AUTOMATIC_WEIGHT_KEY to automaticWeight) +
            LyricsLineLook.WEIGHTS.associate { it.toString() to stringResource(weightLabelRes(it)) },
        selectedKey = look.weight?.toString() ?: AUTOMATIC_WEIGHT_KEY,
        onSelectionChanged = { key -> onLookChange { it.copy(weight = key.toIntOrNull()) } },
        leadingIcon = {
            Icon(Icons.Rounded.FormatBold, null, tint = MaterialTheme.colorScheme.secondary)
        }
    )

    ThemeSelectorItem(
        label = stringResource(R.string.lyrics_typography_effect_title),
        description = stringResource(R.string.lyrics_typography_effect_subtitle),
        options = mapOf(
            LyricsTextEffect.FILLED.storageValue to stringResource(R.string.lyrics_typography_effect_filled),
            LyricsTextEffect.OUTLINE.storageValue to stringResource(R.string.lyrics_typography_effect_outline)
        ),
        selectedKey = look.effect.storageValue,
        onSelectionChanged = { key -> onLookChange { it.copy(effect = LyricsTextEffect.fromStorage(key)) } },
        leadingIcon = {
            Icon(Icons.Rounded.FormatColorText, null, tint = MaterialTheme.colorScheme.secondary)
        }
    )

    AnimatedVisibility(
        visible = look.effect == LyricsTextEffect.OUTLINE,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val resources = LocalResources.current
        SliderSettingsItem(
            label = stringResource(R.string.lyrics_typography_outline_strength),
            value = outlineStrength,
            valueRange = LyricsLineLook.MIN_OUTLINE_STRENGTH..LyricsLineLook.MAX_OUTLINE_STRENGTH,
            steps = 7,
            onValueChange = onOutlineStrengthChange,
            onValueChangeFinished = onOutlineStrengthChangeFinished,
            valueText = { resources.getString(R.string.lyrics_typography_outline_strength_value, it) }
        )
    }
}

private const val AUTOMATIC_WEIGHT_KEY = "auto"

private val LyricsFont.labelRes: Int
    get() = when (this) {
        LyricsFont.APP -> R.string.lyrics_typography_font_app
        LyricsFont.SYSTEM -> R.string.lyrics_typography_font_system
        LyricsFont.CLEAN -> R.string.lyrics_typography_font_clean
        LyricsFont.WIDE -> R.string.lyrics_typography_font_wide
        LyricsFont.NARROW -> R.string.lyrics_typography_font_narrow
        LyricsFont.SLANTED -> R.string.lyrics_typography_font_slanted
        LyricsFont.POSTER -> R.string.lyrics_typography_font_poster
        LyricsFont.TALL -> R.string.lyrics_typography_font_tall
    }

private fun weightLabelRes(weight: Int): Int = when (weight) {
    300 -> R.string.lyrics_typography_weight_light
    400 -> R.string.lyrics_typography_weight_regular
    500 -> R.string.lyrics_typography_weight_medium
    600 -> R.string.lyrics_typography_weight_semibold
    700 -> R.string.lyrics_typography_weight_bold
    800 -> R.string.lyrics_typography_weight_extrabold
    else -> R.string.lyrics_typography_weight_black
}

/**
 * Two sample lines drawn the way the lyrics view draws them, with the values the sliders have while
 * they are being dragged.
 */
@Composable
private fun LyricsSettingsPreview(fontSizeSp: Float, typography: LyricsTypography) {
    val baseStyle = MaterialTheme.typography.titleLarge
    val density = LocalDensity.current
    val looks = remember(baseStyle, fontSizeSp, typography, density) {
        baseStyle.withLyricsFontSize(fontSizeSp).lyricLooks(typography, keepsOneWeight = false, density)
    }
    val onSurface = MaterialTheme.colorScheme.onSurface

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = onSurface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.rounded_lyrics_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_lyrics_preview_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_lyrics_preview_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            LyricsPreviewLine(
                label = stringResource(R.string.settings_lyrics_preview_ambient_label),
                text = stringResource(R.string.settings_lyrics_preview_ambient),
                style = looks.waiting ?: looks.current,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                textColor = onSurface.copy(alpha = WAITING_LYRIC_ALPHA)
            )
            LyricsPreviewLine(
                label = stringResource(R.string.settings_lyrics_preview_focused_label),
                text = stringResource(R.string.settings_lyrics_preview_focused),
                style = looks.current,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                textColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun LyricsPreviewLine(
    label: String,
    text: String,
    style: TextStyle,
    containerColor: Color,
    labelColor: Color,
    textColor: Color
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .outlinedLyricsLayer(style.isOutlined)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = labelColor.copy(alpha = 0.10f),
                contentColor = labelColor,
                shape = CircleShape
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            LyricText(
                text = text,
                style = style,
                color = { textColor },
                textAlign = TextAlign.Start
            )
        }
    }
}

@Composable
private fun LyricsSliderItem(
    title: String,
    subtitle: String,
    valueText: String,
    icon: ImageVector,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(end = 8.dp)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.heightIn(min = 24.dp)
                        ) {
                            Text(
                                text = valueText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Slider(
                state = rememberSyncedSliderState(
                    value = value,
                    steps = steps,
                    valueRange = valueRange
                ),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                modifier = Modifier.sliderSemantics(title, valueText)
            )
        }
    }
}
