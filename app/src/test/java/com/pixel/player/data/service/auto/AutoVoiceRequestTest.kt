package com.pixel.player.data.service.auto

import android.os.Bundle
import android.provider.MediaStore
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class AutoVoiceRequestTest {

    @Test
    fun `focus extras select what the request names`() {
        mapOf(
            MediaStore.Audio.Media.ENTRY_CONTENT_TYPE to AutoVoiceRequest.Focus.SONG,
            MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE to AutoVoiceRequest.Focus.ALBUM,
            MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE to AutoVoiceRequest.Focus.ARTIST,
            MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE to AutoVoiceRequest.Focus.PLAYLIST,
            MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE to AutoVoiceRequest.Focus.GENRE,
            "vnd.android.cursor.item/*" to AutoVoiceRequest.Focus.ANY,
        ).forEach { (focusType, expected) ->
            val request = AutoVoiceRequest.from("query", extras(MediaStore.EXTRA_MEDIA_FOCUS to focusType))
            assertThat(request.focus).isEqualTo(expected)
        }
    }

    @Test
    fun `structured fields are read from the media extras`() {
        val request = AutoVoiceRequest.from(
            "yesterday by the beatles",
            extras(
                MediaStore.EXTRA_MEDIA_FOCUS to MediaStore.Audio.Media.ENTRY_CONTENT_TYPE,
                MediaStore.EXTRA_MEDIA_TITLE to "Yesterday",
                MediaStore.EXTRA_MEDIA_ARTIST to "The Beatles",
                MediaStore.EXTRA_MEDIA_ALBUM to "Help!",
                MediaStore.EXTRA_MEDIA_PLAYLIST to " ",
            )
        )

        assertThat(request).isEqualTo(
            AutoVoiceRequest(
                query = "yesterday by the beatles",
                focus = AutoVoiceRequest.Focus.SONG,
                artist = "The Beatles",
                album = "Help!",
                title = "Yesterday",
                playlist = null,
            )
        )
    }

    @Test
    fun `a bare query without extras is an unstructured request`() {
        assertThat(AutoVoiceRequest.from("", extras = null))
            .isEqualTo(AutoVoiceRequest(query = "", focus = AutoVoiceRequest.Focus.ANY))
        assertThat(AutoVoiceRequest.from("queen", extras()))
            .isEqualTo(AutoVoiceRequest(query = "queen", focus = AutoVoiceRequest.Focus.ANY))
    }

    @Test
    fun `plain names drop what a catalog adds to them`() {
        fun plain(name: String) = AutoVoiceRequest(query = "", title = name).withPlainNames().title

        assertThat(plain("Hamilton (Original Broadway Cast Recording)")).isEqualTo("Hamilton")
        assertThat(plain("Heroes - 2017 Remaster")).isEqualTo("Heroes")
        assertThat(plain("Abbey Road [Super Deluxe]")).isEqualTo("Abbey Road")
        // Part of the name itself.
        assertThat(plain("(What's the Story) Morning Glory?")).isEqualTo("(What's the Story) Morning Glory?")
        assertThat(plain("Anti-Hero")).isEqualTo("Anti-Hero")
    }

    private fun extras(vararg values: Pair<String, String>): Bundle {
        val byKey = values.toMap()
        return mockk {
            every { getString(any()) } answers { byKey[firstArg()] }
        }
    }
}
