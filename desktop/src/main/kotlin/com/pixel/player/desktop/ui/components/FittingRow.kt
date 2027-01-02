package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.SubcomposeLayout

/**
 * A row for texts that are longer in some languages. [content] gets the number of things it has to leave
 * out, such as the words of its buttons: none where the whole row fits, otherwise as few as possible, up to [steps].
 */
@Composable
fun FittingRow(
    steps: Int,
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.(shrunk: Int) -> Unit,
) = SubcomposeLayout(modifier) { constraints ->
    fun row(shrunk: Int): Measurable = subcompose(shrunk) {
        Row(Modifier, arrangement, Alignment.CenterVertically) { content(shrunk) }
    }.single()
    var shrunk = 0
    var row = row(shrunk)
    while (shrunk < steps && row.maxIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth) row = row(++shrunk)
    val placeable = row.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}
