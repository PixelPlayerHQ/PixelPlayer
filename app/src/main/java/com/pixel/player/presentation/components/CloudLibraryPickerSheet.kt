package com.pixel.player.presentation.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList

/**
 * One selectable entry in a cloud library picker. Non-selectable entries
 * (e.g. Jellyfin movie/show views) are rendered grayed out.
 */
@Immutable
data class CloudLibraryPickerItem(
    val id: String,
    val name: String,
    val selectable: Boolean
)

/**
 * Confirm-based library picker shown right after a successful cloud server login
 * when the server exposes more than one music library. Selection is local until
 * the user confirms; dismissing means "sync everything".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudLibraryPickerSheet(
    items: ImmutableList<CloudLibraryPickerItem>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val selectableIds = remember(items) {
        items.filter { it.selectable }.map { it.id }.toSet()
    }
    var selectedIds by remember(items) { mutableStateOf(selectableIds) }

    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    // Confirming ends the state the sheet is shown for; [onDismiss] would sync everything instead.
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss = {})

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                SheetTitle(
                    text = stringResource(R.string.auth_select_libraries_title),
                    contentPadding = PaddingValues(bottom = 4.dp)
                )
                Text(
                    text = stringResource(R.string.auth_select_libraries_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                Box(modifier = Modifier.clip(RoundedCornerShape(SegmentedGroupCorner))) {
                    CloudLibrarySelectorChoice(
                        icon = Icons.Rounded.SelectAll,
                        title = stringResource(R.string.dash_libraries_all),
                        subtitle = stringResource(R.string.dash_libraries_all_subtitle),
                        checked = selectedIds.size == selectableIds.size,
                        enabled = true,
                        onClick = { selectedIds = selectableIds }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(modifier = Modifier.clip(RoundedCornerShape(SegmentedGroupCorner))) {
                    items.forEach { item ->
                        if (item.selectable) {
                            CloudLibrarySelectorChoice(
                                icon = Icons.Rounded.LibraryMusic,
                                title = item.name,
                                subtitle = stringResource(R.string.dash_libraries_folder_subtitle),
                                checked = item.id in selectedIds,
                                enabled = true,
                                onClick = {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                }
                            )
                        } else {
                            CloudLibrarySelectorChoice(
                                icon = Icons.Rounded.Folder,
                                title = item.name,
                                subtitle = stringResource(R.string.dash_libraries_not_music),
                                checked = false,
                                enabled = false,
                                onClick = {}
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { sheetCloser.close { onConfirm(selectedIds) } },
                shapes = ButtonDefaults.shapes(),
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Rounded.CloudSync,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.auth_select_libraries_confirm))
            }
        }
    }
}

/**
 * Shared single-choice row used by the login-time picker and the dashboard
 * library selector sheets.
 */
@Composable
fun CloudLibrarySelectorChoice(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val containerColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
        checked -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        checked -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            // Half the gap on each side, so the rows of a plain column sit one gap apart.
            .padding(vertical = SegmentedRowGap / 2)
            .pressMorphClip(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick
            ),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (checked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(23.dp),
                    tint = when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        checked -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        !enabled -> contentColor
                        checked -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (enabled) {
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
