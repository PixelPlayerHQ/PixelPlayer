package com.lostf1sh.pixelplayeross.presentation.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WavyProgressTrackTest {

    @get:Rule
    val composeRule = createComposeRule()

    /**
     * The seek bar draws Material's wavy indicator itself, so that it can pace the wave. Everything
     * but the pace has to stay the same: wave shape, caps, gap, track and the dot at the end.
     */
    @Test
    fun drawsTheSameBarAsMaterial() {
        var progress by mutableFloatStateOf(0f)
        var isWaving by mutableStateOf(true)
        composeRule.setContent {
            val stroke = with(LocalDensity.current) { Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round) }
            Column(Modifier.background(Color.White)) {
                Box(Modifier.testTag(MATERIAL)) {
                    LinearWavyProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.width(300.dp),
                        color = Color.Blue,
                        trackColor = Color.Gray,
                        stroke = stroke,
                        trackStroke = stroke,
                        gapSize = 14.dp,
                        stopSize = 3.dp,
                        amplitude = { if (isWaving && it > 0f) 1f else 0f },
                        wavelength = 30.dp,
                        waveSpeed = 0.dp,
                    )
                }
                Box(Modifier.testTag(PACED)) {
                    WavyProgressTrack(
                        progress = { progress },
                        isWaving = isWaving,
                        gapSize = { 14.dp },
                        color = Color.Blue,
                        trackColor = Color.Gray,
                        stroke = stroke,
                        stopSize = 3.dp,
                        wavelength = 30.dp,
                        waveSpeed = 0.dp,
                        modifier = Modifier.width(300.dp),
                    )
                }
            }
        }

        for (waving in listOf(true, false)) {
            // 0.004 ends inside the bar's first cap, 0.009 just past it.
            for (value in listOf(0f, 0.004f, 0.009f, 0.03f, 0.31f, 0.77f, 0.95f, 0.985f, 1f)) {
                composeRule.runOnUiThread {
                    isWaving = waving
                    progress = value
                }
                composeRule.waitForIdle()

                assertWithMessage("pixels that differ at progress $value, waving $waving")
                    .that(differentPixels(capture(MATERIAL), capture(PACED)))
                    .isEqualTo(0)
            }
        }
    }

    private fun capture(tag: String): Bitmap =
        composeRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()

    /** Counts pixels that differ by more than antialiasing noise. */
    private fun differentPixels(a: Bitmap, b: Bitmap): Int {
        assertWithMessage("width").that(b.width).isEqualTo(a.width)
        assertWithMessage("height").that(b.height).isEqualTo(a.height)
        return (0 until a.height).sumOf { y ->
            (0 until a.width).count { x ->
                val p = a.getPixel(x, y)
                val q = b.getPixel(x, y)
                (0..24 step 8).any { shift -> abs((p shr shift and 0xFF) - (q shr shift and 0xFF)) > PIXEL_NOISE }
            }
        }
    }

    private companion object {
        const val MATERIAL = "material"
        const val PACED = "paced"
        const val PIXEL_NOISE = 24
    }
}
