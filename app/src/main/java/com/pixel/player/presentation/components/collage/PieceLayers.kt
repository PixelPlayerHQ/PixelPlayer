package com.pixel.player.presentation.components.collage

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.offset

/** Clear pixels around a piece's picture, so that its edges stay smooth when the picture is turned. */
private const val PICTURE_MARGIN_PX = 1

private val ErasePaint = android.graphics.Paint().apply { blendMode = android.graphics.BlendMode.DST_OUT }

/**
 * Moves the content as one finished picture, for a piece that keeps its form. What is inside,
 * the clip included, is drawn only when it changes; [move] just places the result. Without that
 * a turned clip is rasterised again on the CPU for every frame.
 */
internal fun Modifier.movingPicture(move: GraphicsLayerScope.() -> Unit): Modifier = this
    .resizedBy(PICTURE_MARGIN_PX)
    .graphicsLayer {
        move()
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .resizedBy(-PICTURE_MARGIN_PX)

/** Gives the content [px] more on every side than it appears to take. */
private fun Modifier.resizedBy(px: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.offset(2 * px, 2 * px))
    layout(placeable.width - 2 * px, placeable.height - 2 * px) { placeable.place(-px, -px) }
}

/**
 * Cuts the content out along an outline, for a piece whose form changes as it moves. [ring] is the
 * piece's own. [addOutline] adds the points for a size to it, again whenever state it reads
 * changes; [degrees] turns the outline, but not the content, without that.
 *
 * This does not limit touches as a clip does.
 */
internal fun Modifier.cutOut(
    ring: OutlineRing,
    move: GraphicsLayerScope.() -> Unit,
    degrees: () -> Float = { 0f },
    addOutline: OutlineRing.(Size) -> Unit,
): Modifier = this
    .graphicsLayer {
        move()
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .drawWithCache {
        ring.clear()
        ring.addOutline(size)
        ring.close(size.width, size.height)
        onDrawWithContent {
            drawContent()
            rotate(degrees()) {
                drawContext.canvas.nativeCanvas.drawVertices(
                    android.graphics.Canvas.VertexMode.TRIANGLES,
                    ring.vertexCount * 2,
                    ring.positions, 0,
                    null, 0,
                    ring.colors, 0,
                    ring.indices, 0,
                    ring.indexCount,
                    ErasePaint,
                )
            }
        }
    }

internal fun Modifier.pieceClickable(
    description: String,
    interactionSource: MutableInteractionSource,
    longClickLabel: String?,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
): Modifier = this
    .semantics { contentDescription = description }
    .combinedClickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.Button,
        onLongClickLabel = longClickLabel,
        onLongClick = onLongClick,
        onClick = onClick,
    )
