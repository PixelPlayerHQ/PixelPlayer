package com.pixel.player.desktop.ui.playlists

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.ui.components.Cover

/** Four covers, each in a shape of its own, or the first one alone when there are fewer. */
@Composable
fun Collage(coverIds: List<Long>, side: Dp, modifier: Modifier = Modifier) {
    if (coverIds.size < Playlist.MAX_COVERS) {
        Cover(coverIds.firstOrNull(), side, 18.dp, modifier.size(side))
        return
    }
    Box(modifier.size(side)) {
        val step = (side + Gap) / 2
        Shapes.forEachIndexed { place, shape ->
            ShapedCover(coverIds[place], (side - Gap) / 2, shape, Modifier.offset(step * (place % 2), step * (place / 2)))
        }
    }
}

/** A cover whose corners differ. In the light theme it has the same line inside its edge as the others. */
@Composable
internal fun ShapedCover(coverId: Long?, side: Dp, shape: Shape, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val edge = if (palette.colors.isDark) Modifier else Modifier.border(1.dp, palette[ColorRole.Ink].copy(alpha = EDGE_ALPHA), shape)
    Cover(coverId, side, 0.dp, modifier.size(side).clip(shape).then(edge))
}

private val Gap = 4.dp
private const val EDGE_ALPHA = 0.12f
private val Shapes = listOf(
    RoundedCornerShape(50, 50, 11, 11),
    RoundedCornerShape(11, 50, 50, 11),
    RoundedCornerShape(50),
    RoundedCornerShape(12, 12, 12, 54),
)
