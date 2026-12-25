package com.pixel.player.ui.glancewidget

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.FileNotFoundException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class WidgetArtworkDecoderTest {

    private val rawUri = "content://com.pixel.player.artwork/song/1"
    private val uri = mockk<Uri> { every { scheme } returns "content" }
    private val resolver = mockk<ContentResolver>()
    private val context = mockk<Context> {
        every { applicationContext } returns this@mockk
        every { contentResolver } returns resolver
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(rawUri) } returns uri
    }

    @AfterEach
    fun tearDown() = unmockkStatic(Uri::class)

    @Test
    fun `a song whose provider has no cover gets the placeholder`() {
        every { resolver.openInputStream(uri) } throws FileNotFoundException("Local artwork is unavailable")

        val bitmap = decodeWidgetAlbumArtBitmap(context, rawUri, targetWidthPx = 128, targetHeightPx = 128)

        assertThat(bitmap).isNull()
        verify { resolver.openInputStream(uri) }
    }
}
