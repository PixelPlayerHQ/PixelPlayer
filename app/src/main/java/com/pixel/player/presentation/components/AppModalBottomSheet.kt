package com.pixel.player.presentation.components

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import java.util.function.Consumer
import kotlin.math.min
import kotlin.math.roundToInt

/** Whether the user wants the app blurred behind open bottom sheets. */
val LocalBottomSheetBlur = compositionLocalOf { false }

private val SheetBlurRadius = 24.dp

/**
 * Every new radius is a call to the window manager or a new blur effect, so a slide takes only
 * this many of them.
 */
private const val SheetBlurSteps = 12

/**
 * Material's [ModalBottomSheet], used by every sheet of the app. With [LocalBottomSheetBlur] on,
 * the app behind it blurs as far as the sheet is open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalSheetState(),
    sheetGesturesEnabled: Boolean = true,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    content: @Composable ColumnScope.() -> Unit
) {
    val heights = if (LocalBottomSheetBlur.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        remember { SheetHeights() }
    } else {
        null
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = if (heights != null) heights.measuring.then(modifier) else modifier,
        sheetState = sheetState,
        sheetGesturesEnabled = sheetGesturesEnabled,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets
    ) {
        if (heights != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BlurBehindSheet(sheetState, heights)
        }
        content()
    }
}

/**
 * Whether the system blurs behind windows right now. Some devices never do, and others stop, for
 * example while battery saver is on.
 */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun rememberCrossWindowBlurEnabled(): Boolean {
    val context = LocalContext.current
    val windowManager = remember(context) { context.getSystemService(WindowManager::class.java) }
    var isEnabled by remember(windowManager) { mutableStateOf(windowManager.isCrossWindowBlurEnabled) }
    DisposableEffect(windowManager) {
        val listener = Consumer<Boolean> { isEnabled = it }
        windowManager.addCrossWindowBlurEnabledListener(listener)
        onDispose { windowManager.removeCrossWindowBlurEnabledListener(listener) }
    }
    return isEnabled
}

/** Measured height of a sheet and of the window it slides through. */
private class SheetHeights {
    var window by mutableIntStateOf(0)
        private set
    var sheet by mutableIntStateOf(0)
        private set

    val measuring = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        window = constraints.maxHeight
        sheet = placeable.height
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/**
 * Runs inside the sheet, whose dialog window can blur what is behind it. Where the system does not
 * allow that, the content of the activity blurs itself in [BottomSheetBlurHost].
 */
@RequiresApi(Build.VERSION_CODES.S)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlurBehindSheet(sheetState: SheetState, heights: SheetHeights) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val contentBlur = LocalSheetContentBlur.current
    val isWindowBlurEnabled = rememberCrossWindowBlurEnabled()
    val setRadius: (Int) -> Unit = remember(window, contentBlur, isWindowBlurEnabled) {
        if (window != null && isWindowBlurEnabled) {
            { radius: Int -> window.blurBehind(radius) }
        } else {
            contentBlur.newSheet()
        }
    }
    val maxRadiusPx = with(LocalDensity.current) { SheetBlurRadius.roundToPx() }

    LaunchedEffect(setRadius, sheetState, heights, maxRadiusPx) {
        snapshotFlow {
            // The sheet has no offset before its first layout, which also sets its positions.
            if (sheetState.hasExpandedState) {
                sheetBlurRadius(
                    offset = sheetState.requireOffset(),
                    windowHeight = heights.window,
                    sheetHeight = heights.sheet,
                    restsHalfOpen = sheetState.hasPartiallyExpandedState,
                    maxRadius = maxRadiusPx
                )
            } else {
                0
            }
        }.collect { setRadius(it) }
    }
    DisposableEffect(setRadius) {
        onDispose { setRadius(0) }
    }
}

/**
 * Blur radius for a sheet whose top edge is at [offset]. The blur is complete at the first height
 * the sheet rests at, so dragging a half open sheet further up does not change it.
 */
internal fun sheetBlurRadius(
    offset: Float,
    windowHeight: Int,
    sheetHeight: Int,
    restsHalfOpen: Boolean,
    maxRadius: Int
): Int {
    val restingHeight = if (restsHalfOpen) min(sheetHeight, windowHeight / 2) else sheetHeight
    if (restingHeight <= 0) return 0
    val visibleFraction = ((windowHeight - offset) / restingHeight).coerceIn(0f, 1f)
    return (visibleFraction * SheetBlurSteps).roundToInt() * maxRadius / SheetBlurSteps
}

@RequiresApi(Build.VERSION_CODES.S)
private fun Window.blurBehind(radiusPx: Int) {
    val params = attributes
    if (params.blurBehindRadius == radiusPx) return
    params.blurBehindRadius = radiusPx
    params.flags = if (radiusPx > 0) {
        params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    } else {
        params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
    }
    attributes = params
}
