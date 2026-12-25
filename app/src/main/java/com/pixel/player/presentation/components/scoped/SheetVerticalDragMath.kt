package com.pixel.player.presentation.components.scoped

import com.pixel.player.presentation.viewmodel.PlayerSheetState

/** Release speed, in dp/s, from which the direction of the fling decides on its own. */
internal const val SHEET_FLING_VELOCITY_DP = 125f

/** Share of the track the card has to leave behind before letting it go at rest moves it on. */
private const val SHEET_COMMIT_FRACTION = 0.1f

/**
 * Where a released card goes. A finger that is still moving shows the way. One that has stopped
 * counts only if the card is clearly off its starting place, so pulling it out and pushing it back
 * leaves the sheet as it was.
 *
 * @param dragY net travel of the finger, positive downwards.
 */
internal fun resolveVerticalSheetTargetState(
    currentSheetState: PlayerSheetState,
    dragY: Float,
    velocityY: Float,
    flingVelocity: Float,
    expansionFraction: Float
): PlayerSheetState = when {
    velocityY <= -flingVelocity -> PlayerSheetState.EXPANDED
    velocityY >= flingVelocity -> PlayerSheetState.COLLAPSED

    currentSheetState == PlayerSheetState.EXPANDED ->
        if (dragY > 0f && expansionFraction < 1f - SHEET_COMMIT_FRACTION) {
            PlayerSheetState.COLLAPSED
        } else {
            PlayerSheetState.EXPANDED
        }

    else ->
        if (dragY < 0f && expansionFraction > SHEET_COMMIT_FRACTION) {
            PlayerSheetState.EXPANDED
        } else {
            PlayerSheetState.COLLAPSED
        }
}
