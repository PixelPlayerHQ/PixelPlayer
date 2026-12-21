package com.lostf1sh.pixelplayeross.presentation.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HalfResolutionBlurTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun requireRenderEffect() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    }

    @Test
    fun contentKeepsItsPlaceAndTouchTargetsWhileBlurred() {
        val radiusPx = mutableFloatStateOf(0f)
        var rightTaps = 0
        composeRule.setContent {
            // Odd sizes do not halve evenly; the content must still reach its last pixel.
            val (width, height) = with(LocalDensity.current) { WIDTH.toDp() to HEIGHT.toDp() }
            Row(
                modifier = Modifier
                    .testTag(CONTENT_TAG)
                    .requiredSize(width, height)
                    .then(remember { Modifier.halfResolutionBlur(radiusPx) })
            ) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Color.Red))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color.Blue)
                        .clickable(interactionSource = null, indication = null) { rightTaps++ }
                )
            }
        }

        val radii = listOf(0f, 8f, 0f)
        radii.forEach { radius ->
            composeRule.runOnIdle { radiusPx.floatValue = radius }
            val content = composeRule.onNodeWithTag(CONTENT_TAG)

            // Both corners are far enough from the middle that the blur does not mix the colors.
            val pixels = content.captureToImage().toPixelMap()
            assertThat(pixels.width).isEqualTo(WIDTH)
            assertThat(pixels.height).isEqualTo(HEIGHT)
            assertSameColor(pixels[0, 0], Color.Red)
            assertSameColor(pixels[WIDTH - 1, HEIGHT - 1], Color.Blue)

            content.performTouchInput { click(Offset(WIDTH - 5f, HEIGHT - 5f)) }
        }
        composeRule.runOnIdle { assertThat(rightTaps).isEqualTo(radii.size) }
    }

    private fun assertSameColor(actual: Color, expected: Color) {
        assertThat(actual.red).isWithin(COLOR_TOLERANCE).of(expected.red)
        assertThat(actual.green).isWithin(COLOR_TOLERANCE).of(expected.green)
        assertThat(actual.blue).isWithin(COLOR_TOLERANCE).of(expected.blue)
    }

    private companion object {
        const val CONTENT_TAG = "content"
        const val WIDTH = 301
        const val HEIGHT = 201
        const val COLOR_TOLERANCE = 0.02f
    }
}
