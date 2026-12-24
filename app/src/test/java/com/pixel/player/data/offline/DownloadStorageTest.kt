package com.pixel.player.data.offline

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DownloadStorageTest {
    private var free = DownloadStorage.RESERVED_BYTES + 1_000L
    private val storage = DownloadStorage { free }

    @Test
    fun `a download has to fit next to what the others still have to write`() {
        assertThat(storage.claim("a", 700L)).isTrue()
        assertThat(storage.claim("b", 400L)).isFalse()
        assertThat(storage.claim("c", 300L)).isTrue()

        storage.release("a")

        assertThat(storage.claim("b", 400L)).isTrue()
    }

    @Test
    fun `a running download needs less with every byte it writes`() {
        assertThat(storage.claim("a", 1_000L)).isTrue()
        free -= 600L

        assertThat(storage.claim("a", 400L)).isTrue()
        assertThat(storage.hasRoomFor(1L)).isFalse()
    }
}
