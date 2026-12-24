package com.pixel.player.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Collects only [slice] of this flow's value, so the caller recomposes when the slice changes.
 *
 * The state starts from the slice of the current value: with a null or empty initial value the
 * first frame would be laid out without content that is already known. That value is read once
 * inside remember, so composition never depends on the whole [StateFlow].
 */
@Composable
internal fun <T, R> StateFlow<T>.collectSliceAsState(slice: (T) -> R): State<R> {
    val initialSlice = remember(this) { slice(value) }
    val slices = remember(this) { map { slice(it) }.distinctUntilChanged() }
    return slices.collectAsStateWithLifecycle(initialValue = initialSlice)
}
