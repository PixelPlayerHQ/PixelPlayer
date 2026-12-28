package com.pixel.player.data.playlist

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlaylistIconImagesTest {

    private fun pixels(vararg alphaCounts: Pair<Int, Int>): IntArray =
        alphaCounts.flatMap { (alpha, count) -> List(count) { (alpha shl 24) or 0x336699 } }.toIntArray()

    @Test
    fun `a shape on a transparent background can be an icon`() {
        assertThat(playlistIconFit(pixels(0 to 700, 255 to 300))).isEqualTo(PlaylistIconFit.USABLE)
        // A shape that nearly fills the picture.
        assertThat(playlistIconFit(pixels(0 to 10, 255 to 990))).isEqualTo(PlaylistIconFit.USABLE)
    }

    @Test
    fun `an image without a transparent background would be a filled square`() {
        assertThat(playlistIconFit(pixels(255 to 1000))).isEqualTo(PlaylistIconFit.NO_TRANSPARENCY)
        assertThat(playlistIconFit(pixels(0 to 9, 255 to 991))).isEqualTo(PlaylistIconFit.NO_TRANSPARENCY)
        assertThat(playlistIconFit(pixels(250 to 1000))).isEqualTo(PlaylistIconFit.NO_TRANSPARENCY)
    }

    @Test
    fun `an image with nothing to see can't be used`() {
        assertThat(playlistIconFit(pixels(0 to 1000))).isEqualTo(PlaylistIconFit.UNUSABLE)
        assertThat(playlistIconFit(pixels(5 to 1000))).isEqualTo(PlaylistIconFit.UNUSABLE)
    }

    @Test
    fun `thin lines blurred by scaling down still count as a shape`() {
        assertThat(playlistIconFit(pixels(0 to 950, 60 to 50))).isEqualTo(PlaylistIconFit.USABLE)
    }

    @Test
    fun `a large image is scaled down in its proportions and a small one stays as it is`() {
        assertThat(playlistIconDecodeSize(4096, 2048)).isEqualTo(512 to 256)
        assertThat(playlistIconDecodeSize(96, 48)).isEqualTo(96 to 48)
        assertThat(playlistIconDecodeSize(2, 30_000)).isEqualTo(1 to 512)
    }

    @Test
    fun `built-in names are told apart from saved and picked images`() {
        assertThat(isCustomPlaylistIcon("Piano")).isFalse()
        assertThat(isCustomPlaylistIcon("/data/user/0/app/files/playlist_icon_1.png")).isTrue()
        assertThat(isCustomPlaylistIcon("content://media/1")).isTrue()
        assertThat(isPickedPlaylistIcon("/data/user/0/app/files/playlist_icon_1.png")).isFalse()
    }
}
