package com.pixel.player.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.node.Ref

/**
 * [value], or while it is null the last one that wasn't. Content that is animating out reads its
 * data through this, so it leaves as it was instead of emptying when the state behind it is cleared.
 */
@Composable
fun <T : Any> rememberLastShown(value: T?): T? {
    val last = remember { Ref<T>() }
    if (value != null) last.value = value
    return last.value
}
