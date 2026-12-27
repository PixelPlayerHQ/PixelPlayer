package com.pixel.player.presentation.components.player

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ExpressivePlayerLayoutTest {

    @Test
    fun `upright phones fit the expressive player`() {
        assertThat(fitsExpressivePlayer(DpSize(411.dp, 915.dp), fontScale = 1f)).isTrue()
        assertThat(fitsExpressivePlayer(DpSize(360.dp, 640.dp), fontScale = 1f)).isTrue()
    }

    @Test
    fun `landscape, unfolded and short windows keep the default player`() {
        assertThat(fitsExpressivePlayer(DpSize(915.dp, 411.dp), fontScale = 1f)).isFalse()
        assertThat(fitsExpressivePlayer(DpSize(673.dp, 841.dp), fontScale = 1f)).isFalse()
        assertThat(fitsExpressivePlayer(DpSize(411.dp, 450.dp), fontScale = 1f)).isFalse()
        assertThat(fitsExpressivePlayer(DpSize(590.dp, 700.dp), fontScale = 1f)).isFalse()
    }

    @Test
    fun `large text needs a taller window`() {
        assertThat(fitsExpressivePlayer(DpSize(360.dp, 640.dp), fontScale = 2f)).isFalse()
    }

    @Test
    fun `a tall window crops only a little off the sides of the wide cover`() {
        val placement = place(width = 400, height = 1000)

        assertThat(placement.wideHeight).isEqualTo(460)
        assertThat(placement.squareSide).isEqualTo(352)
    }

    @Test
    fun `in a low window the cover gets smaller and not the controls`() {
        val placement = place(width = 400, height = 700)

        assertThat(placement.infoLimit).isEqualTo(700 - 24 - 360)
        assertThat(placement.wideHeight).isEqualTo(placement.infoLimit)
        assertThat(placement.squareTop).isAtLeast(88)
        assertThat(placement.squareTop + placement.squareSide).isLessThan(placement.infoLimit)
    }

    @Test
    fun `sizes never turn negative`() {
        val placement = place(width = 30, height = 200)

        assertThat(placement.wideHeight).isEqualTo(0)
        assertThat(placement.squareSide).isEqualTo(0)
    }

    private fun place(width: Int, height: Int) = placeExpressiveCover(
        width = width,
        height = height,
        topBarHeight = 88,
        bottomInset = 24,
        infoHeight = 360,
        sideMargin = 24,
        spacing = 8
    )
}
