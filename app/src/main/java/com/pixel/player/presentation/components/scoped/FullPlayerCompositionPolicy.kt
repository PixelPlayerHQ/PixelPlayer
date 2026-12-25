package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal data class FullPlayerCompositionPolicy(
    val shouldRenderFullPlayer: Boolean
)

/**
 * Decides whether the full-player composable tree should be in composition.
 *
 * It is composed shortly after a first song appears and then stays, whichever song plays, until
 * there is none: building it again for every song would land in the mini player's transition.
 *
 * Accepts [Animatable] instead of a raw Float so that the expansion fraction is
 * read inside [derivedStateOf] / [snapshotFlow] — never as a `remember` key or
 * `LaunchedEffect` key. This prevents per-frame recomposition of the caller during
 * sheet drag gestures.
 */
@Composable
internal fun rememberFullPlayerCompositionPolicy(
    hasCurrentSong: Boolean,
    currentSheetState: PlayerSheetState,
    expansionFraction: Animatable<Float, AnimationVector1D>,
    collapsedWarmDelayMs: Long = 650L
): FullPlayerCompositionPolicy {
    var keepFullPlayerComposed by remember(hasCurrentSong) { mutableStateOf(false) }

    LaunchedEffect(hasCurrentSong, currentSheetState) {
        if (!hasCurrentSong || keepFullPlayerComposed) return@LaunchedEffect
        if (currentSheetState != PlayerSheetState.EXPANDED) {
            // A drag that has opened the player this far keeps it, even if it is let go again.
            withTimeoutOrNull(collapsedWarmDelayMs) {
                snapshotFlow { expansionFraction.value > 0.12f }.first { it }
            }
        }
        keepFullPlayerComposed = true
    }

    val shouldRenderFullPlayer by remember(hasCurrentSong, currentSheetState) {
        derivedStateOf {
            hasCurrentSong && (
                currentSheetState == PlayerSheetState.EXPANDED ||
                    expansionFraction.value > 0.015f ||
                    keepFullPlayerComposed
                )
        }
    }

    return FullPlayerCompositionPolicy(
        shouldRenderFullPlayer = shouldRenderFullPlayer
    )
}
