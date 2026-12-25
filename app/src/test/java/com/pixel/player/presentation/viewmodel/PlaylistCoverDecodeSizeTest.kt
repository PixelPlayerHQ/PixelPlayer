package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlaylistCoverDecodeSizeTest {

    @Test
    fun `a huge photo is decoded only as large as the cover`() {
        assertThat(playlistCoverDecodeSize(16_320, 12_240, cropScale = 1f)).isEqualTo(1365 to 1024)
        assertThat(playlistCoverDecodeSize(12_240, 16_320, cropScale = 1f)).isEqualTo(1024 to 1365)
    }

    @Test
    fun `a small picture is not enlarged and a strip keeps at least a pixel`() {
        assertThat(playlistCoverDecodeSize(600, 400, cropScale = 5f)).isEqualTo(600 to 400)
        assertThat(playlistCoverDecodeSize(30_000, 2, cropScale = 1f)).isEqualTo(3072 to 1)
    }
}
