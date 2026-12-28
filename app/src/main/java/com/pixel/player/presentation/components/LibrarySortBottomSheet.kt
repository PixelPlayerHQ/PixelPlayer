package com.pixel.player.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.pixel.player.R
import com.pixel.player.data.model.SortDirection
import com.pixel.player.data.model.SortOption
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.appCornerShape
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Sort sheet for a library list.
 *
 * [secondaryOptions] adds a second set of options for other items on the same screen, such as the
 * songs inside a folder next to its subfolders. A switcher under the title then picks which set
 * the sheet shows, labelled [primaryTargetLabel] and [secondaryTargetLabel]; it opens on the
 * secondary set when [initiallyShowSecondary] is true.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibrarySortBottomSheet(
    title: String,
    options: ImmutableList<SortOption>,
    selectedOption: SortOption?,
    onDismiss: () -> Unit,
    onOptionSelected: (SortOption) -> Unit,
    onDirectionToggle: (SortOption) -> Unit = onOptionSelected,
    secondaryOptions: ImmutableList<SortOption> = persistentListOf(),
    secondarySelectedOption: SortOption? = null,
    onSecondaryOptionSelected: (SortOption) -> Unit = {},
    onSecondaryDirectionToggle: (SortOption) -> Unit = onSecondaryOptionSelected,
    primaryTargetLabel: String = "",
    secondaryTargetLabel: String = "",
    initiallyShowSecondary: Boolean = false,
    advancedSortingEnabled: Boolean? = null,
    onAdvancedSortingChange: (Boolean) -> Unit = {},
    showViewToggle: Boolean = false,
    viewSectionTitle: String = "View",
    viewToggleLabel: String = "Playlist View",
    viewToggleChecked: Boolean = false,
    onViewToggleChange: (Boolean) -> Unit = {},
    viewToggleContent: (@Composable () -> Unit)? = null,
    sourceToggleContent: (@Composable () -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
    /** Opens the sheet that changes the custom order, for lists that have one. */
    onChangeCustomOrder: () -> Unit = {}
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    val unselectedColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val boxBackgroundColor by animateColorAsState(
        targetValue = if (viewToggleChecked) MaterialTheme.colorScheme.tertiary else unselectedColor,
        label = "boxBackgroundColorAnimation"
    )

    val boxCornerRadius by animateDpAsState(
        targetValue = if (viewToggleChecked) 18.dp else 50.dp,
        label = "boxCornerRadiusAnimation"
    )

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        // Scrolls when both sort targets plus the view and source sections outgrow short screens.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 0.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SheetTitle(text = title, contentPadding = PaddingValues(bottom = 16.dp))

            if (advancedSortingEnabled != null) {
                LibrarySheetToggleCard(
                    label = stringResource(R.string.sort_advanced_sorting),
                    checked = advancedSortingEnabled,
                    boxBackgroundColor = if (advancedSortingEnabled) MaterialTheme.colorScheme.tertiary else unselectedColor,
                    boxCornerRadius = SegmentedGroupCorner,
                    onCheckedChange = onAdvancedSortingChange
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            val hasSecondaryTarget = secondaryOptions.isNotEmpty()
            var secondaryTargetChosen by rememberSaveable { mutableStateOf(initiallyShowSecondary) }
            val showSecondaryTarget = hasSecondaryTarget && secondaryTargetChosen

            if (hasSecondaryTarget) {
                LibrarySheetSortTargetSwitcher(
                    modifier = Modifier.padding(bottom = 12.dp),
                    primaryLabel = primaryTargetLabel,
                    secondaryLabel = secondaryTargetLabel,
                    secondarySelected = showSecondaryTarget,
                    onSecondarySelectedChange = { secondaryTargetChosen = it }
                )
            }

            val motionScheme = MaterialTheme.motionScheme
            AnimatedContent(
                targetState = showSecondaryTarget,
                transitionSpec = {
                    fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                        fadeOut(motionScheme.fastEffectsSpec())
                },
                label = "sortTargetSwitch"
            ) { secondary ->
                if (secondary) {
                    LibrarySheetSortSection(
                        options = secondaryOptions,
                        selectedOption = secondarySelectedOption,
                        onOptionSelected = { sheetCloser.close { onSecondaryOptionSelected(it) } },
                        onDirectionToggle = onSecondaryDirectionToggle
                    )
                } else {
                    LibrarySheetSortSection(
                        options = options,
                        selectedOption = selectedOption,
                        onOptionSelected = { sheetCloser.close { onOptionSelected(it) } },
                        onDirectionToggle = onDirectionToggle
                    )
                }
            }

            if (selectedOption?.isCustomOrder == true) {
                FilledTonalButton(
                    onClick = { sheetCloser.close(onChangeCustomOrder) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Text(stringResource(R.string.custom_order_change))
                }
            }

            if (showViewToggle || viewToggleContent != null) {
                Spacer(modifier = Modifier.height(12.dp))
                SheetSectionLabel(viewSectionTitle)

                if (viewToggleContent != null) {
                    viewToggleContent()
                } else {
                    LibrarySheetToggleCard(
                        label = viewToggleLabel,
                        checked = viewToggleChecked,
                        boxBackgroundColor = boxBackgroundColor,
                        boxCornerRadius = boxCornerRadius,
                        onCheckedChange = onViewToggleChange
                    )
                }
            }

            if (sourceToggleContent != null) {
                Spacer(modifier = Modifier.height(12.dp))
                SheetSectionLabel(stringResource(R.string.presentation_batch_g_sort_source))
                sourceToggleContent()
            }

            if (extraContent != null) {
                Spacer(modifier = Modifier.height(12.dp))
                extraContent()
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/** Names a group of controls below the title of a sheet. */
@Composable
internal fun SheetSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        modifier = modifier
            .padding(vertical = 8.dp)
            .semantics { heading() }
    )
}

/** One option of a single-choice list in a sheet, drawn as a row of a [SegmentedActionGroup]. */
@Composable
internal fun SheetChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            RadioButton(selected = selected, onClick = null)
        }
    }
}

@Composable
private fun LibrarySheetSortSection(
    options: ImmutableList<SortOption>,
    selectedOption: SortOption?,
    onOptionSelected: (SortOption) -> Unit,
    onDirectionToggle: (SortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        @Suppress("UNCHECKED_CAST")
        val safeOptions = remember(options) {
            (options as List<SortOption?>).filterNotNull()
        }
        val resolvedSelectedOption = remember(safeOptions, selectedOption) {
            safeOptions.firstOrNull { option ->
                option.storageKey == selectedOption?.storageKey
            } ?: selectedOption ?: safeOptions.firstOrNull()
        }
        val methodOptions = remember(safeOptions) {
            safeOptions
                .map { it.methodOption() }
                .distinctBy { it.methodKey }
        }
        val selectedDirection = resolvedSelectedOption?.direction
        val shouldShowDirectionToggle = remember(methodOptions) {
            methodOptions.any { it.canFlipDirection }
        }

        if (shouldShowDirectionToggle && resolvedSelectedOption != null) {
            val directionLabel = when (selectedDirection) {
                SortDirection.Descending -> stringResource(R.string.presentation_batch_g_sort_descending)
                SortDirection.Ascending -> stringResource(R.string.presentation_batch_g_sort_ascending)
                null -> stringResource(
                    if (resolvedSelectedOption.isCustomOrder) resolvedSelectedOption.methodLabelRes
                    else R.string.presentation_batch_g_sort_original_order
                )
            }
            val isDescending = selectedDirection == SortDirection.Descending

            LibrarySheetSortDirectionCard(
                modifier = Modifier.padding(bottom = 12.dp),
                label = directionLabel,
                isDescending = isDescending,
                enabled = resolvedSelectedOption.canFlipDirection,
                onClick = {
                    onDirectionToggle(resolvedSelectedOption.flipDirection())
                }
            )
        }

        SegmentedActionGroup {
            methodOptions.forEach { option ->
                SheetChoiceRow(
                    label = stringResource(option.methodLabelRes),
                    selected = resolvedSelectedOption?.methodKey == option.methodKey,
                    onClick = { onOptionSelected(option.resolveForDirection(selectedDirection)) }
                )
            }
        }
    }
}

@Composable
private fun LibrarySheetSortTargetSwitcher(
    primaryLabel: String,
    secondaryLabel: String,
    secondarySelected: Boolean,
    onSecondarySelectedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ToggleSegmentButton(
            modifier = Modifier.weight(1f),
            active = !secondarySelected,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
            activeContentColor = MaterialTheme.colorScheme.onPrimary,
            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            activeCornerRadius = 32.dp,
            onClick = { onSecondarySelectedChange(false) },
            text = primaryLabel
        )
        ToggleSegmentButton(
            modifier = Modifier.weight(1f),
            active = secondarySelected,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
            activeContentColor = MaterialTheme.colorScheme.onPrimary,
            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            activeCornerRadius = 32.dp,
            onClick = { onSecondarySelectedChange(true) },
            text = secondaryLabel
        )
    }
}

@Composable
private fun LibrarySheetSortDirectionCard(
    modifier: Modifier = Modifier,
    label: String,
    isDescending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val transition = updateTransition(
        targetState = isDescending,
        label = "sortDirectionTransition"
    )
    val containerColor by transition.animateColor(
        transitionSpec = { MaterialTheme.motionScheme.defaultEffectsSpec() },
        label = "sortDirectionContainerColor"
    ) { descending ->
        when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh
            descending -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.primaryContainer
        }
    }
    val contentColor by transition.animateColor(
        transitionSpec = { MaterialTheme.motionScheme.defaultEffectsSpec() },
        label = "sortDirectionContentColor"
    ) { descending ->
        when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
            descending -> MaterialTheme.colorScheme.onTertiaryContainer
            else -> MaterialTheme.colorScheme.onPrimaryContainer
        }
    }
    val iconContainerColor by animateColorAsState(
        targetValue = contentColor.copy(alpha = if (enabled) 0.16f else 0.1f),
        label = "sortDirectionIconContainerColor"
    )
    val iconRotationState = transition.animateFloat(
        transitionSpec = { MaterialTheme.motionScheme.defaultSpatialSpec() },
        label = "sortDirectionIconRotation"
    ) { descending ->
        if (descending) 0f else 180f
    }
    val iconScaleState = transition.animateFloat(
        transitionSpec = { MaterialTheme.motionScheme.fastSpatialSpec() },
        label = "sortDirectionIconScale"
    ) { descending ->
        if (descending) 1f else 1.08f
    }

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.72f }
            .pressMorphClip(
                interactionSource = interactionSource,
                restCorner = SegmentedGroupCorner,
                pressedCorner = SegmentedRowCorner
            )
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(iconContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer {
                            rotationZ = iconRotationState.value
                            val s = iconScaleState.value
                            scaleX = s
                            scaleY = s
                        }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.presentation_batch_g_sort_order),
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor.copy(alpha = 0.82f)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = contentColor
                )
            }
        }
    }
}

@Composable
internal fun LibrarySheetToggleCard(
    label: String,
    checked: Boolean,
    boxBackgroundColor: Color,
    boxCornerRadius: Dp,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp)
            .clip(
                appCornerShape(boxCornerRadius)
            )
            .background(color = boxBackgroundColor)
            .clickable(onClick = { onCheckedChange(!checked) })
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp, end = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = if (checked) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                // Checked, the card itself is `tertiary`, so the switch inverts the usual
                // roles: an onTertiary track with a tertiary thumb. Both pairs are contrast-
                // guaranteed in every palette, unlike onTertiaryContainer on tertiary.
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.tertiary,
                    checkedTrackColor = MaterialTheme.colorScheme.onTertiary,
                    checkedBorderColor = MaterialTheme.colorScheme.onTertiary,
                    checkedIconColor = MaterialTheme.colorScheme.onTertiary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.presentation_batch_g_cd_switch_on),
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}
