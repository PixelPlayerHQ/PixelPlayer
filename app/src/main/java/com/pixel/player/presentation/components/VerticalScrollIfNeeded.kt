package com.pixel.player.presentation.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier

/** Whether the content is taller than its space. Until it is measured, [ScrollState.maxValue] is [Int.MAX_VALUE]. */
internal val ScrollState.isOverflowing: Boolean
    get() = maxValue in 1 until Int.MAX_VALUE

/**
 * Scrolls only while something does not fit. A plain [verticalScroll] takes every vertical drag even
 * then, so a parent that is dragged itself, such as the player, would never see one.
 */
internal fun Modifier.verticalScrollIfNeeded(state: ScrollState): Modifier =
    verticalScroll(state, enabled = state.isOverflowing)
