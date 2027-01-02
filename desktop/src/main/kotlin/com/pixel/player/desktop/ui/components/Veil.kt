package com.pixel.player.desktop.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lets something come out of the plain [ground] that it lies on, with a [light] from 0 to 1 that is
 * read when it draws. It looks like an opacity. That would need a texture as large as the content,
 * which stays in memory afterwards, and `ModulateAlpha` only avoids it until Compose draws
 * something in there as a finished picture. What comes up by [rise] or [sideways] from the end of
 * the line meanwhile is covered too.
 */
internal fun Modifier.veiled(ground: ColorProducer, rise: Dp = 0.dp, sideways: Dp = 0.dp, light: () -> Float): Modifier = drawWithContent {
    val shown = light()
    if (shown <= 0f) return@drawWithContent
    drawContent()
    if (shown >= 1f) return@drawWithContent
    val width = size.width + sideways.toPx()
    drawRect(ground(), Offset(fromStart(0f, width), 0f), Size(width, size.height + rise.toPx()), alpha = 1f - shown)
}
