package com.pixel.player.data.media

import android.content.Context
import android.content.res.Resources
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.google.common.truth.Truth.assertThat
import com.pixel.player.utils.MediaItemBuilder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class MediaMapperTest {

    /** What was put into the extras; the Android stub of [Bundle] keeps nothing. */
    private val extras = HashMap<String, String?>()

    @BeforeEach
    fun setUp() {
        mockkConstructor(Bundle::class)
        every { anyConstructed<Bundle>().putString(any(), any()) } answers { extras[firstArg()] = secondArg() }
        every { anyConstructed<Bundle>().getString(any()) } answers { extras[firstArg()] }
        every { anyConstructed<Bundle>().remove(any()) } answers { extras.remove(firstArg()) }
    }

    @AfterEach
    fun tearDown() = unmockkConstructor(Bundle::class)

    @Test
    fun `a song read back from the session keeps the stored placeholder of a missing artist`() {
        val resources = mockk<Resources> { every { getString(any()) } returns "Bilinmeyen sanatçı" }
        val stored = MediaMetadata.Builder()
            .setTitle("Artist - Song")
            .setArtist("<unknown>")
            .setExtras(Bundle().apply { putString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI, "content://media/1") })
            .build()
        val shown = MediaItemBuilder.withNameLabels(stored, resources)
        assertThat(shown.artist.toString()).isEqualTo("Bilinmeyen sanatçı")

        val song = MediaMapper(mockk<Context>(relaxed = true))
            .resolveSongFromMediaItem(MediaItem.Builder().setMediaId("1").setMediaMetadata(shown).build())

        assertThat(song?.title).isEqualTo("Artist - Song")
        assertThat(song?.artist).isEqualTo("<unknown>")
    }
}
