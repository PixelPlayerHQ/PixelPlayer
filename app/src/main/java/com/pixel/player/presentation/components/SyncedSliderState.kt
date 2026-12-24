package com.pixel.player.presentation.components

import androidx.annotation.IntRange
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * [SliderState] for a [Slider] whose value is hoisted elsewhere, such as a preference. When
 * `onValueChange` is passed, Material 3 leaves the state alone and reports drags to the caller, so
 * the hoisted [value] is copied back after each composition instead of during it.
 */
@Composable
fun rememberSyncedSliderState(
    value: Float,
    @IntRange(from = 0) steps: Int = 0,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
): SliderState {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    SideEffect { state.value = value }
    return state
}

/**
 * Tells screen readers what a [Slider] is called and its [value] as the interface shows it. Without
 * them they only read the raw position, with no name and no unit.
 */
fun Modifier.sliderSemantics(name: String, value: String? = null): Modifier = semantics {
    contentDescription = name
    if (value != null) stateDescription = value
}
