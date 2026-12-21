package com.lostf1sh.pixelplayeross.presentation.share

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.BackgroundVocals
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import kotlin.random.Random
import org.junit.jupiter.api.Test

class LyricsShareSelectionTest {

    @Test
    fun `toggling adds and removes a line`() {
        val added = toggleLyricLine(emptySet(), 3, selectable = true)
        assertThat(added).isEqualTo(LyricLineToggle.Updated(setOf(3)))

        val removed = toggleLyricLine(setOf(3), 3, selectable = true)
        assertThat(removed).isEqualTo(LyricLineToggle.Updated(emptySet()))
    }

    @Test
    fun `a full selection refuses another line but still lets one go`() {
        val full = (0 until MAX_SHARE_LYRIC_LINES).toSet()

        assertThat(toggleLyricLine(full, 10, selectable = true)).isEqualTo(LyricLineToggle.LimitReached)
        assertThat(toggleLyricLine(full, 0, selectable = true))
            .isEqualTo(LyricLineToggle.Updated(full - 0))
    }

    @Test
    fun `empty lines cannot be selected`() {
        assertThat(toggleLyricLine(emptySet(), 2, selectable = false)).isEqualTo(LyricLineToggle.NotSelectable)
    }

    @Test
    fun `state keeps selected lines and builds the card in lyric order`() {
        val lyrics = Lyrics(plain = listOf("one", "two", "three", "four"))
        val state = LyricsShareSelectionState()
        state.start()
        state.toggle(3, selectable = true)
        state.toggle(0, selectable = true)

        state.openEditor(song = song(), lyrics = lyrics, synced = false)

        val content = state.editorContent as ShareCardContent.Lyrics
        assertThat(content.lines).containsExactly("one", "four").inOrder()
    }

    @Test
    fun `plain lines print only their first row`() {
        val lyrics = Lyrics(plain = listOf("original\ntranslation"))

        assertThat(lyrics.shareLineText(0, synced = false)).isEqualTo("original")
    }

    @Test
    fun `synced lines fall back to backing vocals and skip instrumentals`() {
        val lyrics = Lyrics(
            synced = listOf(
                SyncedLine(time = 0, line = "  "),
                SyncedLine(time = 1000, line = "", background = BackgroundVocals(text = "ooh ooh")),
                SyncedLine(time = 2000, line = "[00:02.00]sung"),
            )
        )

        assertThat(lyrics.shareLineText(0, synced = true)).isNull()
        assertThat(lyrics.shareLineText(1, synced = true)).isEqualTo("ooh ooh")
        assertThat(lyrics.shareLineText(2, synced = true)).isEqualTo("sung")
        assertThat(lyrics.shareLineText(9, synced = true)).isNull()
    }

    @Test
    fun `randomize always changes the look and keeps the layout`() {
        val options = ShareCardOptions(
            theme = ShareCardTheme.MINIMAL,
            tone = ShareCardTone.DARK,
            aspect = ShareCardAspect.SQUARE,
            showCover = false,
        )
        val random = Random(42)

        repeat(50) {
            val next = options.randomized(random)
            assertThat(next).isNotEqualTo(options)
            assertThat(next.aspect).isEqualTo(ShareCardAspect.SQUARE)
            assertThat(next.showCover).isFalse()
        }
    }

    @Test
    fun `theme cycle wraps around`() {
        val last = ShareCardOptions(theme = ShareCardTheme.entries.last(), tone = ShareCardTone.LIGHT)

        assertThat(last.withNextTheme().theme).isEqualTo(ShareCardTheme.entries.first())
    }

    private fun song() = com.lostf1sh.pixelplayeross.data.model.Song(
        id = "1",
        title = "Title",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "",
        contentUriString = "",
        albumArtUriString = null,
        duration = 1000L,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
    )
}
