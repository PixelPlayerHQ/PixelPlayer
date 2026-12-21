package com.lostf1sh.pixelplayeross.presentation.components.player

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.presentation.components.TimerOptionsBottomSheet
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import kotlinx.collections.immutable.ImmutableList

/** One secondary player control: a toggle when it has an on state, else an action. */
@Immutable
internal class PlayerToolbarAction(
    val icon: Painter,
    val label: String,
    val checked: Boolean,
    val checkedContainerColor: Color,
    val checkedContentColor: Color,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * The player's secondary controls as a Material 3 Expressive connected button group
 * (Metrolist's player toolbar): toggle buttons whose shape morphs when checked or pressed,
 * sized to share the row and spilling into an overflow menu when the row is too narrow.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerControlsToolbar(
    actions: ImmutableList<PlayerToolbarAction>,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    if (actions.isEmpty()) return
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val gapPx = with(density) { ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx() }
        val minItemPx = with(density) { ToolbarMinItemWidth.roundToPx() }
        val layout = remember(constraints.maxWidth, actions.size, density) {
            computeToolbarLayout(
                availableWidthPx = constraints.maxWidth,
                itemCount = actions.size,
                gapPx = gapPx,
                minItemWidthPx = minItemPx,
                maxItemWidthPx = with(density) { ToolbarMaxItemWidth.roundToPx() },
                overflowWidthPx = minItemPx
            )
        }
        // Whole pixels converted back to Dp so ButtonGroup's own fit check (on rounded
        // intrinsic widths) reaches exactly the decision computed above.
        val itemWidth = with(density) { layout.itemWidthPx.toDp() }
        val overflowWidth = with(density) { minItemPx.toDp() }
        val lastVisibleIndex = layout.visibleCount - 1

        ButtonGroup(
            overflowIndicator = { menuState ->
                ButtonGroupDefaults.OverflowIndicator(
                    menuState = menuState,
                    modifier = Modifier.size(width = overflowWidth, height = ToolbarHeight),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = containerColor,
                        contentColor = contentColor
                    )
                )
            },
            // Not fillMaxWidth: a group whose minWidth equals its maxWidth hands its items
            // minWidth > maxWidth once it reserves room for the overflow indicator (crash).
            modifier = Modifier.widthIn(max = maxWidth),
            // Start-aligned: ButtonGroup places the overflow indicator right after the shown
            // items, so centering the items inside the group would push them under it. The
            // surrounding Box centers the whole group instead.
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically
        ) {
            actions.forEachIndexed { index, action ->
                customItem(
                    buttonGroupContent = {
                        val interactionSource = remember { MutableInteractionSource() }
                        ToggleButton(
                            checked = action.checked,
                            onCheckedChange = { action.onClick() },
                            enabled = action.enabled,
                            shapes = when {
                                layout.visibleCount <= 1 && actions.size == 1 ->
                                    ToggleButtonDefaults.shapesFor(ToolbarHeight)
                                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                index == lastVisibleIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            colors = ToggleButtonDefaults.colors(
                                containerColor = containerColor,
                                contentColor = contentColor,
                                checkedContainerColor = action.checkedContainerColor,
                                checkedContentColor = action.checkedContentColor
                            ),
                            elevation = null,
                            contentPadding = PaddingValues(0.dp),
                            interactionSource = interactionSource,
                            modifier = Modifier
                                .animateWidth(interactionSource)
                                .width(itemWidth)
                                .height(ToolbarHeight)
                                .semantics { contentDescription = action.label }
                        ) {
                            Icon(
                                painter = action.icon,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    },
                    menuContent = { menuState ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            leadingIcon = { Icon(action.icon, contentDescription = null) },
                            trailingIcon = if (action.checked) {
                                { Icon(Icons.Rounded.Check, contentDescription = null) }
                            } else {
                                null
                            },
                            enabled = action.enabled,
                            onClick = {
                                menuState.dismiss()
                                action.onClick()
                            }
                        )
                    }
                )
            }
        }
    }
}

/** How many toolbar items show in the row, and each shown item's width. */
internal data class ToolbarLayout(val visibleCount: Int, val itemWidthPx: Int)

/**
 * Mirrors ButtonGroup's overflow decision in whole pixels: every item shows when all fit at
 * [minItemWidthPx]; otherwise the overflow indicator is reserved and only the items that fit
 * beside it show. Shown items share the remaining width, capped at [maxItemWidthPx].
 */
internal fun computeToolbarLayout(
    availableWidthPx: Int,
    itemCount: Int,
    gapPx: Int,
    minItemWidthPx: Int,
    maxItemWidthPx: Int,
    overflowWidthPx: Int
): ToolbarLayout {
    if (itemCount <= 0) return ToolbarLayout(0, minItemWidthPx)
    val allFit = itemCount * minItemWidthPx + (itemCount - 1) * gapPx <= availableWidthPx
    if (allFit) {
        val width = (availableWidthPx - (itemCount - 1) * gapPx) / itemCount
        return ToolbarLayout(itemCount, width.coerceAtMost(maxItemWidthPx))
    }
    // Each shown item is followed by a gap, the last one by the gap before the indicator.
    val visible = ((availableWidthPx - overflowWidthPx) / (minItemWidthPx + gapPx))
        .coerceIn(0, itemCount - 1)
    if (visible == 0) return ToolbarLayout(0, minItemWidthPx)
    val width = (availableWidthPx - overflowWidthPx - visible * gapPx) / visible
    return ToolbarLayout(visible, width.coerceIn(minItemWidthPx, maxItemWidthPx))
}

private val ToolbarHeight = 52.dp
private val ToolbarMinItemWidth = 48.dp
private val ToolbarMaxItemWidth = 72.dp

/** The sleep timer sheet opened from the toolbar; its countdown is collected only while shown. */
@Composable
internal fun PlayerSleepTimerSheet(
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    val durationTimer by playerViewModel.activeDurationTimer.collectAsStateWithLifecycle()
    val playCount by playerViewModel.playCount.collectAsStateWithLifecycle()
    val isEndOfTrackTimerActive by playerViewModel.isEndOfTrackTimerActive.collectAsStateWithLifecycle()
    TimerOptionsBottomSheet(
        durationTimer = durationTimer,
        isEndOfTrackTimerActive = isEndOfTrackTimerActive,
        playCount = playCount,
        onDismiss = onDismiss,
        onStartTimer = { minutes -> playerViewModel.setSleepTimer(minutes) },
        onPauseTimer = playerViewModel::pauseSleepTimer,
        onResumeTimer = playerViewModel::resumeSleepTimer,
        onExtendTimer = playerViewModel::extendSleepTimer,
        onCancelTimer = { playerViewModel.cancelSleepTimer() },
        onSetEndOfTrackTimer = { enable -> playerViewModel.setEndOfTrackTimer(enable) },
        onPlayCounter = { count -> playerViewModel.playCounted(count) },
        onCancelCountedPlay = { playerViewModel.cancelCountedPlay() },
    )
}
