package com.pixel.player.presentation.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CoverArtCropTest {

    @Test
    fun `an untouched image is cropped to its middle at full resolution`() {
        assertThat(visibleSquare(3_000, 2_000, frameSize = 500f, scale = 1f, offset = Offset.Zero))
            .isEqualTo(IntRect(500, 0, 2_500, 2_000))
        assertThat(visibleSquare(1_000, 1_600, frameSize = 500f, scale = 1f, offset = Offset.Zero))
            .isEqualTo(IntRect(0, 300, 1_000, 1_300))
    }

    @Test
    fun `zooming in and dragging picks the part the frame shows`() {
        // One frame pixel is one image pixel here. Dragging to the right shows more of the left.
        assertThat(visibleSquare(1_000, 1_000, frameSize = 500f, scale = 2f, offset = Offset(100f, -50f)))
            .isEqualTo(IntRect(150, 300, 650, 800))
    }

    @Test
    fun `the square never leaves the image`() {
        assertThat(visibleSquare(1_000, 800, frameSize = 400f, scale = 1f, offset = Offset(900f, 900f)))
            .isEqualTo(IntRect(0, 0, 800, 800))
        val tiny = visibleSquare(3, 2, frameSize = 500f, scale = 4f, offset = Offset(-10_000f, 0f))
        assertThat(tiny.width).isEqualTo(1)
        assertThat(tiny.right).isEqualTo(3)
    }
}
