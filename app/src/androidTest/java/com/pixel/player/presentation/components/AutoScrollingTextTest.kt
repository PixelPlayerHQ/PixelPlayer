package com.pixel.player.presentation.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoScrollingTextTest {

    private object AnimationsOff : MotionDurationScale {
        override val scaleFactor: Float get() = 0f
    }

    @get:Rule
    val composeRule = createComposeRule(AnimationsOff)

    private val title = "A song title that is much wider than its available label"

    private fun setTitle(title: String = this.title) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AutoScrollingText(
                text = title,
                modifier = Modifier.width(120.dp).background(Color.White),
                style = TextStyle(color = Color.Black),
                gradientEdgeColor = Color.White,
            )
        }
        composeRule.mainClock.advanceTimeBy(64)
    }

    /** How dark [text] is between two shares of the width it is shown in. */
    private fun inkOf(text: String, from: Float, to: Float): Long {
        val image = composeRule.onNodeWithText(text).captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)
        var ink = 0L
        for (x in (image.width * from).toInt() until (image.width * to).toInt()) {
            for (y in 0 until image.height) ink += 255 - AndroidColor.red(image.getPixel(x, y))
        }
        return ink
    }

    @Test
    fun aLongRightToLeftTitleRestsAtItsBeginning() {
        // Only the first word has much ink, and it belongs at the right edge.
        val title = "طططططط" + ".".repeat(200)
        setTitle(title)

        assertThat(inkOf(title, 0.5f, 1f)).isGreaterThan(2 * inkOf(title, 0f, 0.5f))
    }

    @Test
    fun aLongTitleFadesWhereItRunsOutOfSpace() {
        val title = "m".repeat(60)
        setTitle(title)

        assertThat(inkOf(title, 0.95f, 1f)).isLessThan(inkOf(title, 0.45f, 0.5f) / 2)
    }

    @Test
    fun aLongRightToLeftTitleFadesOnTheLeft() {
        val title = "ط".repeat(60)
        setTitle(title)

        assertThat(inkOf(title, 0f, 0.05f)).isLessThan(inkOf(title, 0.95f, 1f) / 2)
    }

    @Test
    fun aLongTitleScrollsWhileSystemAnimationsAreOff() {
        setTitle()
        val before = composeRule.onNodeWithText(title).captureToImage().asAndroidBitmap()

        composeRule.mainClock.advanceTimeBy(5_000)

        val after = composeRule.onNodeWithText(title).captureToImage().asAndroidBitmap()
        assertThat(before.sameAs(after)).isFalse()
    }

    @Test
    fun aLongTitleReportsOnlyTheWidthItIsShownIn() {
        setTitle()

        val bounds = composeRule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot

        assertThat(bounds.width).isWithin(1f).of(with(composeRule.density) { 120.dp.toPx() })
    }
}
