package com.pixel.player.presentation.components

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * A shape that is read when it is drawn or clipped to, so corners that are animated recompose
 * nothing. Remember it: a new instance is a new shape.
 */
@Stable
internal class DeferredShape(private val current: () -> Shape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        current().createOutline(size, layoutDirection, density)
}
