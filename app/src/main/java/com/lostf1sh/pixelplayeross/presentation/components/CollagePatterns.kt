package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.utils.shapes.RoundedStarShape

/**
 * Hand-placed pieces of the classic collage, preserved as they were. The shape patterns don't
 * live here: they are authored in stage units in `collage/CollageLayouts.kt`.
 */
internal fun classicCollageConfigs(min: Dp, boxMaxHeight: Dp): List<Config> = listOf(
    // Top section
    Config(size = min * 0.8f, width = min * 0.48f, height = min * 0.8f, align = Alignment.Center, rot = 45f, shape = RoundedCornerShape(percent = 50), offsetX = 0.dp, offsetY = 0.dp, motion = ClassicMotion.Rock(degrees = 5f, frequency = 1f)),
    Config(size = min * 0.4f, width = min * 0.24f, height = min * 0.24f, align = Alignment.TopStart, rot = 0f, shape = CircleShape, offsetX = (300.dp * 0.05f), offsetY = (boxMaxHeight * 0.05f), motion = ClassicMotion.Drift(x = 3.dp, y = 2.dp, frequency = 1f)),
    Config(size = min * 0.4f, width = min * 0.24f, height = min * 0.24f, align = Alignment.BottomEnd, rot = 0f, shape = CircleShape, offsetX = -(300.dp * 0.05f), offsetY = -(boxMaxHeight * 0.05f), motion = ClassicMotion.Drift(x = (-3).dp, y = (-2).dp, frequency = 0.8f)),
    // Bottom section
    Config(size = min * 0.6f, width = min * 0.35f, height = min * 0.35f, align = Alignment.TopStart, rot = -20f, shape = RoundedCornerShape(20.dp), offsetX = (300.dp * 0.1f), offsetY = (boxMaxHeight * 0.1f), motion = ClassicMotion.Rock(degrees = -4f, frequency = 1.25f)),
    Config(size = min * 0.9f, width = min * 0.9f, height = min * 0.9f, align = Alignment.BottomEnd, rot = 0f, shape = RoundedStarShape(sides = 6, curve = 0.09, rotation = 45f), offsetX = 42.dp, offsetY = 0.dp, motion = ClassicMotion.Turn(degreesPerSecond = 10f) { angle -> RoundedStarShape(sides = 6, curve = 0.09, rotation = 45f + angle) })
)
