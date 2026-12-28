package com.pixel.player.data.offline

import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DownloadLocationsTest {
    @TempDir
    lateinit var filesDir: File

    private val device = DownloadTestStorage { filesDir }
    private val locations = device.locations
    private val card by lazy { DownloadVolume("CARD", "SD card", File(filesDir, "card/cloud_downloads")) }

    @Test
    fun `downloads go to the internal storage until a volume is chosen`() = runTest {
        device.volumes += card

        assertThat(locations.target()).isEqualTo(File(filesDir, "cloud_downloads"))

        device.preferences.setVolumeId(card.id)

        assertThat(locations.target()).isEqualTo(card.directory)
        assertThat(card.directory.isDirectory).isTrue()
    }

    @Test
    fun `a chosen volume that is missing has no place, not even on another volume`() = runTest {
        device.preferences.setVolumeId(card.id)
        device.volumes += DownloadVolume("OTHER", "USB storage", File(filesDir, "usb/cloud_downloads"))

        assertThat(locations.target()).isNull()
        val location = locations.location.first()
        assertThat(location.directory).isNull()
        assertThat(location.volumeId).isEqualTo("CARD")

        device.volumes += card

        assertThat(locations.target()).isEqualTo(card.directory)
    }

    @Test
    fun `only files outside the connected places are on a missing volume`() {
        val onCard = File(card.directory, "song.flac").path
        assertThat(locations.connectedNow().isOnMissingVolume(onCard)).isTrue()

        device.volumes += card

        assertThat(locations.connectedNow().isOnMissingVolume(onCard)).isFalse()
        assertThat(locations.connectedNow().isOnMissingVolume(File(filesDir, "cloud_downloads/song.flac").path)).isFalse()
    }
}
