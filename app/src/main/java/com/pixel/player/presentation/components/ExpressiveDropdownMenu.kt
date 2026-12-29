package com.pixel.player.presentation.components

import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.pixel.player.data.preferences.HomePin
import kotlinx.collections.immutable.ImmutableList

/**
 * Material 3 expressive menu: one rounded group whose items take leading, middle and trailing
 * shapes. [vibrant] switches to the tertiary-based container for menus that sit on prominent UI.
 * Picking an action dismisses the menu before running it. With a [homePin] the last item pins that
 * to Home or takes it off.
 */
@Composable
fun ExpressiveDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: ImmutableList<DetailHeroMenuAction>,
    modifier: Modifier = Modifier,
    vibrant: Boolean = false,
    homePin: HomePin? = null,
) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
    ) {
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShape(index = 0, count = 1),
            containerColor = if (vibrant) {
                MenuDefaults.groupVibrantContainerColor
            } else {
                MenuDefaults.groupStandardContainerColor
            },
        ) {
            val itemCount = if (homePin == null) actions.size else actions.size + 1
            val itemColors = if (vibrant) MenuDefaults.itemVibrantColors() else MenuDefaults.itemColors()
            actions.forEachIndexed { index, action ->
                DropdownMenuItem(
                    onClick = {
                        onDismissRequest()
                        action.onClick()
                    },
                    text = { Text(action.label) },
                    shape = MenuDefaults.itemShape(index = index, count = itemCount).shape,
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    colors = itemColors,
                )
            }
            if (homePin != null) {
                HomePinDropdownMenuItem(
                    pin = homePin,
                    onDismissRequest = onDismissRequest,
                    shape = MenuDefaults.itemShape(index = actions.size, count = itemCount).shape,
                    colors = itemColors,
                )
            }
        }
    }
}
