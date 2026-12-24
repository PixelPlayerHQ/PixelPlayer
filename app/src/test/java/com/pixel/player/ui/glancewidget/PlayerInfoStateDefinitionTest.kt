package com.pixel.player.ui.glancewidget

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.data.model.QueueItem
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class PlayerInfoStateDefinitionTest {

    private val serializer = PlayerInfoJsonSerializer(Json { ignoreUnknownKeys = true })

    @Test
    fun `the state comes back as it was, without blowing up the cover`() = runTest {
        val info = PlayerInfo(
            mediaId = "7",
            songTitle = "Title",
            isPlaying = true,
            albumArt = ByteArray(60_000) { (it * 31).toByte() },
            queue = listOf(QueueItem(mediaId = "8", albumArtUri = "content://cover/8"))
        )
        val written = ByteArrayOutputStream().also { serializer.writeTo(info, it) }.toByteArray()

        assertThat(serializer.readFrom(written.inputStream())).isEqualTo(info)
        assertThat(written.size).isLessThan(90_000)
    }

    @Test
    fun `removing one widget does not name the file all of them share`() {
        val directory = File("files")
        val context = mockk<Context> { every { filesDir } returns directory }

        val first = PlayerInfoStateDefinition.getLocation(context, "appWidget-1")

        assertThat(first).isNotEqualTo(File(directory, "datastore/pixelPlayPlayerInfo_v1_json"))
        assertThat(first).isNotEqualTo(PlayerInfoStateDefinition.getLocation(context, "appWidget-2"))
    }
}
