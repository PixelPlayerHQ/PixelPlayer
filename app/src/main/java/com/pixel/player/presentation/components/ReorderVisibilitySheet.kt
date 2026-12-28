package com.pixel.player.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.pixel.player.R
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Something the user can show, hide and move in [reorderableRows]. */
@Immutable
internal class ReorderEntry(val key: String, val label: String, val icon: Painter)

@Immutable
internal class ReorderVisibilityLabels(
    val title: String,
    val visibleTitle: String,
    val hiddenTitle: String,
    val showAction: String,
    val hideAction: String,
    val resetTitle: String,
    val resetBody: String
)

private val DraggedRowShape = RoundedCornerShape(SegmentedGroupCorner)

/** The stored order *is* the list of visible items, so every known key missing from it is hidden. */
internal fun hiddenKeys(allKeys: List<String>, visibleKeys: List<String>): List<String> =
    allKeys.filter { it !in visibleKeys }

/**
 * Moves the visible item keyed [fromKey] to the position of the one keyed [toKey].
 *
 * The editor list also carries section headers and hidden rows, so list item indices are not
 * positions in [keys]; both ends are resolved by key instead. Returns null, meaning "ignore this
 * move", when either key is not a visible item or both point at the same one.
 */
internal fun moveByKey(keys: List<String>, fromKey: Any?, toKey: Any?): List<String>? {
    val fromIndex = keys.indexOf(fromKey as? String ?: return null)
    val toIndex = keys.indexOf(toKey as? String ?: return null)
    if (fromIndex < 0 || toIndex < 0 || fromIndex == toIndex) return null
    return keys.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
}

/**
 * The drag state of a list with [reorderableRows]. [onReorder] gets the new order of [keys] with
 * every place a dragged row passes.
 */
@Composable
internal fun rememberKeyReorderState(
    listState: LazyListState,
    keys: () -> List<String>,
    onReorder: (List<String>) -> Unit,
    scrollThresholdPadding: PaddingValues = PaddingValues(0.dp)
): ReorderableLazyListState {
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    return rememberReorderableLazyListState(
        lazyListState = listState,
        scrollThresholdPadding = scrollThresholdPadding,
        onMove = { from, to ->
            val moved = moveByKey(keys(), from.key, to.key)
                ?: return@rememberReorderableLazyListState
            onReorder(moved)
            performAppCompatHapticFeedback(
                view,
                appHapticsConfig,
                HapticFeedbackConstantsCompat.SEGMENT_FREQUENT_TICK
            )
        }
    )
}

/** One draggable row for each of [keys], ending in its [trailing] control. */
internal fun LazyListScope.reorderableRows(
    keys: ImmutableList<String>,
    entriesByKey: Map<String, ReorderEntry>,
    reorderState: ReorderableLazyListState,
    onDropped: () -> Unit = {},
    trailing: @Composable (key: String) -> Unit
) {
    reorderableRows(
        keys = keys,
        label = { key -> entriesByKey[key]?.label ?: key },
        leading = { key -> EntryIcon(entriesByKey[key]?.icon) },
        reorderState = reorderState,
        onDropped = onDropped,
        trailing = { _, key -> trailing(key) }
    )
}

/** One draggable row for each of [keys], with its [leading] picture and [trailing] control. */
internal fun LazyListScope.reorderableRows(
    keys: ImmutableList<String>,
    label: (key: String) -> String,
    leading: @Composable (key: String) -> Unit,
    reorderState: ReorderableLazyListState,
    supportingText: (key: String) -> String? = { null },
    onDropped: () -> Unit = {},
    trailing: @Composable (index: Int, key: String) -> Unit
) {
    itemsIndexed(keys, key = { _, key -> key }, contentType = { _, _ -> "visible" }) { index, key ->
        val view = LocalView.current
        val appHapticsConfig = LocalAppHapticsConfig.current
        ReorderableItem(reorderState, key = key) { isDragging ->
            DraggableRow(
                label = label(key),
                supportingText = supportingText(key),
                leading = { leading(key) },
                shape = segmentedRowShape(index, keys.size),
                isDragging = isDragging,
                dragHandle = {
                    FilledIconButton(
                        onClick = {},
                        modifier = Modifier
                            .draggableHandle(
                                onDragStarted = {
                                    performAppCompatHapticFeedback(
                                        view,
                                        appHapticsConfig,
                                        HapticFeedbackConstantsCompat.GESTURE_START
                                    )
                                },
                                onDragStopped = {
                                    performAppCompatHapticFeedback(
                                        view,
                                        appHapticsConfig,
                                        HapticFeedbackConstantsCompat.GESTURE_END
                                    )
                                    onDropped()
                                }
                            )
                            .size(44.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = stringResource(R.string.cd_drag_handle)
                        )
                    }
                },
                trailing = { trailing(index, key) }
            )
        }
    }
}

/** Asks before the default order comes back. */
@Composable
internal fun ReorderResetDialog(title: String, body: String, onReset: () -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onReset()
                    onDismiss()
                },
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.action_reset), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

/**
 * Lets the user choose which of [entries] are visible and drag those into order. At least one
 * stays visible. Changes are handed to [onSave] when the user confirms them.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReorderVisibilitySheet(
    visibleKeys: ImmutableList<String>,
    entries: List<ReorderEntry>,
    labels: ReorderVisibilityLabels,
    onSave: (List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    var showResetDialog by remember { mutableStateOf(false) }
    var localKeys by remember { mutableStateOf(visibleKeys) }

    LaunchedEffect(visibleKeys) {
        localKeys = visibleKeys
    }

    if (showResetDialog) {
        ReorderResetDialog(
            title = labels.resetTitle,
            body = labels.resetBody,
            onReset = {
                onReset()
                localKeys = visibleKeys
            },
            onDismiss = { showResetDialog = false }
        )
    }

    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    val listState = rememberLazyListState()
    val reorderableState = rememberKeyReorderState(
        listState = listState,
        keys = { localKeys },
        onReorder = { localKeys = it.toImmutableList() }
    )

    val entriesByKey = entries.associateBy { it.key }
    val hiddenEntries = hiddenKeys(entries.map { it.key }, localKeys).mapNotNull(entriesByKey::get)

    AppModalBottomSheet(
        onDismissRequest = { onDismiss() },
        sheetState = sheetState
    ) {
        Scaffold(
            topBar = {
                SheetTitle(
                    text = labels.title,
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
            },
            floatingActionButton = {
                FloatingToolBar(
                    onReset = { showResetDialog = true },
                    onClick = {
                        onSave(localKeys)
                        sheetCloser.close()
                    }
                )
            },
            floatingActionButtonPosition = FabPosition.Center,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) { paddingValues ->
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp),
                // Leaves room for the last hidden row above the floating toolbar.
                contentPadding = PaddingValues(bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
            ) {
                item(key = "visible_header", contentType = "header") {
                    SectionHeader(title = labels.visibleTitle, count = localKeys.size)
                }

                reorderableRows(localKeys, entriesByKey, reorderableState) { key ->
                    HideButton(
                        label = labels.hideAction,
                        enabled = localKeys.size > 1,
                        onClick = {
                            if (localKeys.size > 1) {
                                localKeys = (localKeys - key).toImmutableList()
                            }
                        }
                    )
                }

                if (hiddenEntries.isNotEmpty()) {
                    item(key = "hidden_header", contentType = "header") {
                        SectionHeader(title = labels.hiddenTitle, count = hiddenEntries.size)
                    }
                    itemsIndexed(
                        hiddenEntries,
                        key = { _, entry -> "hidden_${entry.key}" },
                        contentType = { _, _ -> "hidden" }
                    ) { index, entry ->
                        HiddenRow(
                            entry = entry,
                            shape = segmentedRowShape(index, hiddenEntries.size),
                            showAction = labels.showAction,
                            onShow = {
                                localKeys = (localKeys + entry.key).toImmutableList()
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun segmentedRowShape(index: Int, count: Int): Shape =
    getSegmentedItemShape(index, count, SegmentedGroupCorner, SegmentedRowCorner)

/** Header for the visible and hidden groups, with the number of items in each. */
@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EntryIcon(icon: Painter?) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun DraggableRow(
    label: String,
    supportingText: String?,
    leading: @Composable () -> Unit,
    shape: Shape,
    isDragging: Boolean,
    dragHandle: @Composable () -> Unit,
    trailing: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = if (isDragging) DraggedRowShape else shape,
        color = if (isDragging) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = if (isDragging) 8.dp else 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            dragHandle()
            leading()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            trailing()
        }
    }
}

@Composable
private fun HideButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f)
        )
    ) {
        Icon(Icons.Rounded.Remove, label)
    }
}

/** An item the user has hidden: tap to bring it back at the end of the visible list. */
@Composable
private fun HiddenRow(
    entry: ReorderEntry,
    shape: Shape,
    showAction: String,
    onShow: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onShow,
        modifier = Modifier
            .fillMaxWidth()
            // Adds the outer corners of the group to the ones the row draws itself.
            .clip(shape)
            .pressMorphClip(interactionSource),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = entry.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = entry.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            FilledIconButton(
                onClick = onShow,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(Icons.Rounded.Add, showAction)
            }
        }
    }
}

@Composable
private fun FloatingToolBar(
    onReset: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.padding(8.dp),
        shape = CircleShape,
        // One step above the rows it floats over.
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 3.dp
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onReset, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(R.drawable.outline_restart_alt_24),
                    contentDescription = stringResource(R.string.cd_reset),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            MediumExtendedFloatingActionButton(
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = onClick,
                icon = { Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.action_done)) },
                text = { Text(stringResource(R.string.action_done)) }
            )
        }
    }
}
