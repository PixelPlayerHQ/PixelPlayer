package com.pixel.player.presentation.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * [SheetState] for a modal bottom sheet host, hidden initially.
 *
 * Replacement for the deprecated `rememberModalBottomSheetState`; unlike the deprecated
 * function, the partially expanded state is controlled solely by [skipPartiallyExpanded]
 * (no automatic exclusion based on sheet height).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberModalSheetState(
    skipPartiallyExpanded: Boolean = false,
    confirmValueChange: (SheetValue) -> Boolean = { true },
): SheetState = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = if (skipPartiallyExpanded) {
        setOf(SheetValue.Hidden, SheetValue.Expanded)
    } else {
        setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
    },
    confirmValueChange = confirmValueChange,
)

/** Closes a modal sheet from its own content, with the same slide as a swipe. See [rememberSheetCloser]. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class SheetCloser internal constructor(
    private val sheetState: SheetState,
    private val scope: CoroutineScope,
    private val onDismiss: () -> Unit,
) {
    private var isClosing = false

    /**
     * Slides the sheet out, then runs [action] and drops the sheet. Until then further calls are
     * ignored. [action] always runs, also when the slide is interrupted.
     */
    fun close(action: () -> Unit = {}) {
        if (isClosing) return
        isClosing = true
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            isClosing = false
            action()
            onDismiss()
        }
    }
}

/** [onDismiss] must take the sheet that uses [sheetState] out of the composition. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetCloser(sheetState: SheetState, onDismiss: () -> Unit): SheetCloser {
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return remember(sheetState, scope) { SheetCloser(sheetState, scope) { currentOnDismiss() } }
}
