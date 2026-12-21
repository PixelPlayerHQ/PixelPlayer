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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.presentation.components.TimerOptionsBottomSheet
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel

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
    actions: List<PlayerToolbarAction>,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    if (actions.isEmpty()) return
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween
        val itemWidth = ((maxWidth - gap * (actions.size - 1)) / actions.size)
            .coerceIn(ToolbarMinItemWidth, ToolbarMaxItemWidth)

        ButtonGroup(
            overflowIndicator = { menuState ->
                ButtonGroupDefaults.OverflowIndicator(
                    menuState = menuState,
                    modifier = Modifier.size(width = ToolbarMinItemWidth, height = ToolbarHeight),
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
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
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
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                actions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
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
