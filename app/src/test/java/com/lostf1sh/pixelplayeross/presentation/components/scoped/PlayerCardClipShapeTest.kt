package com.lostf1sh.pixelplayeross.presentation.components.scoped

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.isSimple
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerCardClipShapeTest {

    private fun card(width: Float, height: Float, topRadius: Float, bottomRadius: Float) = RoundRect(
        rect = Rect(0f, 0f, width, height),
        topLeft = CornerRadius(topRadius),
        topRight = CornerRadius(topRadius),
        bottomRight = CornerRadius(bottomRadius),
        bottomLeft = CornerRadius(bottomRadius)
    )

    private val cards = listOf(
        card(1344f, 240f, topRadius = 120f, bottomRadius = 37.5f),
        card(1392f, 1671f, topRadius = 60f, bottomRadius = 18.75f),
        card(1438f, 3040f, topRadius = 4.8f, bottomRadius = 1.5f),
        // The bottom corners are the rounder ones with a small navigation bar radius.
        card(1344f, 240f, topRadius = 15f, bottomRadius = 37.5f),
        card(1344f, 240f, topRadius = 0f, bottomRadius = 37.5f),
        card(1344f, 240f, topRadius = 96f, bottomRadius = 96f),
        // Radii that do not fit the collapsed height are scaled down together.
        card(1344f, 240f, topRadius = 225f, bottomRadius = 37.5f)
    )

    @Test
    fun bothClipsTogetherKeepTheCardCorners() {
        cards.forEach { card ->
            val topClip = card.singleRadiusClip(PlayerCardCorners.Top)
            val bottomClip = card.singleRadiusClip(PlayerCardCorners.Bottom)
            val cornerPx = maxOf(card.topLeftCornerRadius.x, card.bottomLeftCornerRadius.x) + 3f

            var inset = -2.13f
            while (inset < cornerPx) {
                var y = -2.29f
                while (y < cornerPx) {
                    listOf(
                        Offset(inset, y),
                        Offset(card.width - inset, y),
                        Offset(inset, card.height - y),
                        Offset(card.width - inset, card.height - y)
                    ).forEach { point ->
                        assertEquals(
                            card.contains(point),
                            topClip.contains(point) && bottomClip.contains(point)
                        ) { "$card at $point" }
                    }
                    y += 1.37f
                }
                inset += 1.37f
            }
        }
    }

    /**
     * Skia joins two round-rect clips when the card's corner lies inside both, and the joined clip
     * has two radii again. That costs a card-sized mask upload in every frame of the transition.
     */
    @Test
    fun differentRadiiGiveClipsThatStaySeparateAndHaveOneRadius() {
        cards.filter { !it.isSimple && it.topLeftCornerRadius.x > 0f }.forEach { card ->
            val topClip = card.singleRadiusClip(PlayerCardCorners.Top)
            val bottomClip = card.singleRadiusClip(PlayerCardCorners.Bottom)
            assertTrue(topClip.isSimple, "$topClip")
            assertTrue(bottomClip.isSimple, "$bottomClip")

            if (card.topLeftCornerRadius.x > card.bottomLeftCornerRadius.x) {
                assertFalse(bottomClip.contains(Offset(0f, 0f)), "$bottomClip")
            } else {
                assertFalse(topClip.contains(Offset(0f, card.height - 0.001f)), "$topClip")
            }
        }
    }
}
