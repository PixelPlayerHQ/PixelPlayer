package com.pixel.player.presentation.components.scoped

import android.annotation.SuppressLint
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Lets back close the full player. From Android 14 on the card follows the gesture.
 *
 * Back goes to the handler registered last. This one is composed only while [enabled] and again for
 * every [registrationKey], the screen behind the player, so it comes before that screen's own
 * handlers. For the same reason it would come before those of a panel inside the player, so the
 * caller has to turn it off while one is open.
 *
 * @param scope the sheet's scope. The card settles in it because this handler, and any scope of its
 * own, is gone as soon as the player closes.
 */
@SuppressLint("NoCollectCallFound") // followBackGesture collects the events.
@Composable
internal fun PlayerSheetPredictiveBackHandler(
    enabled: Boolean,
    registrationKey: Any?,
    scope: CoroutineScope,
    sheetMotionController: SheetMotionController,
    isExpanded: () -> Boolean,
    onCollapse: () -> Unit
) {
    if (!enabled) return
    key(registrationKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            PredictiveBackHandler { events ->
                followBackGesture(
                    progress = events.map { it.progress },
                    sheetMotionController = sheetMotionController,
                    settleScope = scope,
                    isExpanded = isExpanded,
                    onCommit = onCollapse
                )
            }
        } else {
            BackHandler(onBack = onCollapse)
        }
    }
}

/**
 * Moves the card with a back gesture, from wherever it is when the gesture starts, and settles it
 * where [isExpanded] says once the gesture is over. Only a finished gesture calls [onCommit].
 */
internal suspend fun followBackGesture(
    progress: Flow<Float>,
    sheetMotionController: SheetMotionController,
    settleScope: CoroutineScope,
    isExpanded: () -> Boolean,
    onCommit: () -> Unit
) {
    try {
        sheetMotionController.stop()
        val startFraction = sheetMotionController.fraction
        progress.collect { sheetMotionController.snapToFraction(startFraction * (1f - it)) }
        onCommit()
    } finally {
        settleScope.launch { sheetMotionController.animateTo(isExpanded()) }
    }
}
