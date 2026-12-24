package com.pixel.player.data.playlist

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class M3uFolderTest {

    @Test
    fun `replacement names keep incomplete writes out of scans and backups recoverable`() {
        val names = m3uReplacementNames(
            desiredName = "Road Trip.m3u8",
            transactionId = "transaction",
        )

        assertThat(names.temporary).endsWith(".tmp")
        assertThat(names.temporary.lowercase().endsWith(".m3u")).isFalse()
        assertThat(names.temporary.lowercase().endsWith(".m3u8")).isFalse()
        assertThat(names.backup).endsWith(".m3u8")
        assertThat(names.temporary).isNotEqualTo(names.backup)
    }
}
