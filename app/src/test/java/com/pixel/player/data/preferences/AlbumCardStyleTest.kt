package com.pixel.player.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AlbumCardStyleTest {

    @Test
    fun `without a choice, or with one of a newer version, covers fade as before`() {
        assertThat(AlbumCardStyle.fromStorageKey(null)).isEqualTo(AlbumCardStyle.FADE)
        assertThat(AlbumCardStyle.fromStorageKey("from_a_newer_version")).isEqualTo(AlbumCardStyle.FADE)
    }
}
