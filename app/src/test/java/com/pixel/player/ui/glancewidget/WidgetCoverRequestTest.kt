package com.pixel.player.ui.glancewidget

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WidgetCoverRequestTest {

    private val cover = WidgetCover.of(byteArrayOf(1, 2, 3))

    private fun request(size: Int, cover: WidgetCover = this.cover) =
        widgetCoverRequest(cover, WidgetCoverShape(size.dp, size.dp, 16.dp), density = 2.75f, clipsCorners = true)

    @Test
    fun `a large widget does not get the small bitmap of another one`() {
        val small = request(44)
        val large = request(150)

        assertThat(large.key).isNotEqualTo(small.key)
        assertThat(large.widthPx).isAtLeast((150 * 2.75f).toInt())
    }

    @Test
    fun `another cover is another bitmap`() {
        assertThat(request(44, WidgetCover.of(byteArrayOf(1, 2, 4))).key).isNotEqualTo(request(44).key)
        assertThat(request(44, WidgetCover.of(byteArrayOf(1, 2, 3))).key).isEqualTo(request(44).key)
    }
}
