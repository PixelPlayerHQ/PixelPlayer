package com.pixel.player.presentation.components.subcomps

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.pixel.player.R
import com.pixel.player.data.model.Lyrics
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SegmentedActionItem
import com.pixel.player.presentation.components.SegmentedSwitchItem
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.ToggleSegmentButton
import com.pixel.player.presentation.components.player.BottomToggleRow
import com.pixel.player.ui.theme.SegmentedGroupCorner
import androidx.compose.ui.text.style.TextOverflow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsMoreBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    lyrics: Lyrics?,
    showSyncedLyrics: Boolean,
    isSyncControlsVisible: Boolean,
    onSaveLyricsAsLrc: () -> Unit,
    canCopyLyrics: Boolean,
    onCopyLyrics: () -> Unit,
    onResetImportedLyrics: () -> Unit,
    onToggleSyncControls: () -> Unit,
    isImmersiveTemporarilyDisabled: Boolean,
    onSetImmersiveTemporarilyDisabled: (Boolean) -> Unit,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    lyricsAlignment: String,
    onLyricsAlignmentChange: (String) -> Unit,
    hasTranslatedLyrics: Boolean,
    hasRomanizedLyrics: Boolean,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onShowTranslationChange: (Boolean) -> Unit,
    onShowRomanizationChange: (Boolean) -> Unit,
    immersiveLyricsEnabled: Boolean,
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    isFavoriteProvider: () -> Boolean,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = MaterialTheme.colorScheme.onPrimary,
    tertiaryColor: Color = MaterialTheme.colorScheme.tertiary,
    onTertiaryColor: Color = MaterialTheme.colorScheme.onTertiary,
    /** Starts picking lines for a share card; null hides the row. */
    onShareLyrics: (() -> Unit)? = null,
) {
    val navigationBarsPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showResetDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        // A tall sheet (landscape, small screens, many control rows) reaches the top of the
        // window; keep its handle and first rows below the status bar.
        contentWindowInsets = { WindowInsets.statusBars }
    ) {
        SheetTitle(text = stringResource(R.string.lyrics), color = contentColor)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val itemBackgroundColor = contentColor.copy(alpha = 0.08f)

            SegmentedActionGroup {
                if (lyrics != null) {
                    SegmentedActionItem(
                        label = stringResource(R.string.save_lyrics_dialog_title).substringBefore("?"),
                        icon = painterResource(R.drawable.outline_save_24),
                        onClick = {
                            onDismissRequest()
                            onSaveLyricsAsLrc()
                        },
                        containerColor = itemBackgroundColor,
                        contentColor = contentColor,
                        iconTint = contentColor
                    )
                }
                if (canCopyLyrics) {
                    SegmentedActionItem(
                        label = stringResource(R.string.lyrics_more_copy_lyrics),
                        icon = rememberVectorPainter(Icons.Rounded.ContentCopy),
                        onClick = {
                            onDismissRequest()
                            onCopyLyrics()
                        },
                        containerColor = itemBackgroundColor,
                        contentColor = contentColor,
                        iconTint = contentColor
                    )
                }
                if (onShareLyrics != null) {
                    SegmentedActionItem(
                        label = stringResource(R.string.lyrics_share_as_image),
                        icon = rememberVectorPainter(Icons.Rounded.Share),
                        onClick = {
                            onDismissRequest()
                            onShareLyrics()
                        },
                        containerColor = itemBackgroundColor,
                        contentColor = contentColor,
                        iconTint = contentColor
                    )
                }
                SegmentedActionItem(
                    label = stringResource(R.string.reset_imported_lyrics),
                    icon = painterResource(R.drawable.outline_restart_alt_24),
                    onClick = { showResetDialog = true },
                    containerColor = itemBackgroundColor,
                    contentColor = contentColor,
                    iconTint = contentColor
                )
            }

            if (showResetDialog) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = { Text(stringResource(R.string.lyrics_more_dialog_reset_title)) },
                    text = { Text(stringResource(R.string.lyrics_more_dialog_reset_message)) },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                showResetDialog = false
                                onDismissRequest()
                                onResetImportedLyrics()
                            }
                        ) {
                            Text(stringResource(R.string.action_reset), color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(
                            onClick = { showResetDialog = false }
                        ) {
                            Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                LyricsSheetSectionLabel(stringResource(R.string.lyrics_more_appearance), accentColor)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(SegmentedGroupCorner))
                        .background(itemBackgroundColor)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_more_alignment),
                        color = contentColor,
                        style = MaterialTheme.typography.bodyLarge
                    )

                    // The sides are absolute, so neither the buttons nor their icons are mirrored.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ToggleSegmentButton(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                active = lyricsAlignment == "left",
                                activeColor = accentColor,
                                inactiveColor = containerColor,
                                activeContentColor = onAccentColor,
                                inactiveContentColor = contentColor.copy(alpha = 0.78f),
                                activeCornerRadius = 50.dp,
                                onClick = { onLyricsAlignmentChange("left") },
                                imageVector = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                                contentDesc = stringResource(R.string.cd_lyrics_align_left)
                            )

                            ToggleSegmentButton(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                active = lyricsAlignment == "center",
                                activeColor = accentColor,
                                inactiveColor = containerColor,
                                activeContentColor = onAccentColor,
                                inactiveContentColor = contentColor.copy(alpha = 0.78f),
                                activeCornerRadius = 50.dp,
                                onClick = { onLyricsAlignmentChange("center") },
                                imageVector = Icons.Rounded.FormatAlignCenter,
                                contentDesc = stringResource(R.string.cd_lyrics_align_center)
                            )

                            ToggleSegmentButton(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                active = lyricsAlignment == "right",
                                activeColor = accentColor,
                                inactiveColor = containerColor,
                                activeContentColor = onAccentColor,
                                inactiveContentColor = contentColor.copy(alpha = 0.78f),
                                activeCornerRadius = 50.dp,
                                onClick = { onLyricsAlignmentChange("right") },
                                imageVector = Icons.AutoMirrored.Rounded.FormatAlignRight,
                                contentDesc = stringResource(R.string.cd_lyrics_align_right)
                            )
                        }
                    }
                }
            }

            val switchColors = SwitchDefaults.colors(
                checkedThumbColor = onAccentColor,
                checkedTrackColor = accentColor,
                uncheckedThumbColor = contentColor,
                uncheckedTrackColor = contentColor.copy(alpha = 0.3f)
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                LyricsSheetSectionLabel(stringResource(R.string.lyrics_more_controls), accentColor)
                SegmentedActionGroup {
                    if (showSyncedLyrics) {
                        SegmentedActionItem(
                            label = stringResource(
                                if (isSyncControlsVisible) {
                                    R.string.lyrics_more_hide_sync_controls
                                } else {
                                    R.string.lyrics_more_adjust_sync
                                }
                            ),
                            icon = rememberVectorPainter(Icons.Rounded.Tune),
                            onClick = {
                                onDismissRequest()
                                onToggleSyncControls()
                            },
                            containerColor = itemBackgroundColor,
                            contentColor = contentColor,
                            iconTint = contentColor
                        )
                    }
                    if (hasRomanizedLyrics) {
                        SegmentedSwitchItem(
                            label = stringResource(R.string.lyrics_more_show_romanization),
                            icon = rememberVectorPainter(Icons.Rounded.Abc),
                            checked = showRomanization,
                            onCheckedChange = onShowRomanizationChange,
                            containerColor = itemBackgroundColor,
                            contentColor = contentColor,
                            iconTint = contentColor,
                            switchColors = switchColors
                        )
                    }
                    if (hasTranslatedLyrics) {
                        SegmentedSwitchItem(
                            label = stringResource(R.string.lyrics_more_show_translations),
                            icon = rememberVectorPainter(Icons.Rounded.Translate),
                            checked = showTranslation,
                            onCheckedChange = onShowTranslationChange,
                            containerColor = itemBackgroundColor,
                            contentColor = contentColor,
                            iconTint = contentColor,
                            switchColors = switchColors
                        )
                    }
                    if (showSyncedLyrics && immersiveLyricsEnabled) {
                        SegmentedSwitchItem(
                            label = stringResource(R.string.lyrics_more_disable_immersive_once),
                            icon = rememberVectorPainter(Icons.Rounded.VisibilityOff),
                            checked = isImmersiveTemporarilyDisabled,
                            onCheckedChange = onSetImmersiveTemporarilyDisabled,
                            containerColor = itemBackgroundColor,
                            contentColor = contentColor,
                            iconTint = contentColor,
                            switchColors = switchColors
                        )
                    }
                    SegmentedSwitchItem(
                        label = stringResource(R.string.lyrics_more_keep_screen_on),
                        icon = rememberVectorPainter(Icons.Rounded.BrightnessHigh),
                        checked = keepScreenOn,
                        onCheckedChange = onKeepScreenOnChange,
                        containerColor = itemBackgroundColor,
                        contentColor = contentColor,
                        iconTint = contentColor,
                        switchColors = switchColors
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .padding(vertical = 0.dp, horizontal = 0.dp)
            ) {
                 BottomToggleRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .padding(horizontal = 20.dp),
                    isShuffleEnabled = isShuffleEnabled,
                    repeatMode = repeatMode,
                    isFavoriteProvider = isFavoriteProvider,
                    onShuffleToggle = onShuffleToggle,
                    onRepeatToggle = onRepeatToggle,
                    onFavoriteToggle = onFavoriteToggle
                )
            }

            // Bottom inset lives inside the scroll content so the last row can scroll
            // clear of the navigation bar.
            Spacer(modifier = Modifier.height(16.dp + navigationBarsPadding))
        }
    }
}

@Composable
private fun LyricsSheetSectionLabel(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
    )
}
