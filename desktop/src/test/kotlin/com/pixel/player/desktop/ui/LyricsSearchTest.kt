package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.lyrics.LyricsAnswer
import com.pixel.player.desktop.preview.Stage
import org.junit.jupiter.api.Test

/** The sample LRCLIB has three entries for 'Bout It and none for anything else. */
class LyricsSearchTest {

    /** Lets the answers come, which are read and written on other threads. */
    private fun Stage.until(condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            Thread.sleep(5)
            frame()
        }
        assertThat(condition()).isTrue()
    }

    private fun stage(playsBoutIt: Boolean, test: Stage.() -> Unit) = Stage(1280, 820, isDark = true, playsBoutIt = playsBoutIt).use {
        it.app.openNowPlaying()
        it.app.showPanel(PanelTab.Lyrics)
        it.settle()
        it.test()
    }

    @Test
    fun `nothing is sent before Return, the best comes chosen, and its lyrics take the place of the old ones`() = stage(playsBoutIt = true) {
        app.searchLyrics(library.boutIt)
        settle()
        val search = app.lyricsSearch!!
        assertThat(search.text.text.toString()).isEqualTo("'Bout It JMSN")
        assertThat(search.answer).isNull()
        press(Key.Enter)
        until { search.answer != null }
        val found = (search.answer as LyricsAnswer.Found).lyrics
        assertThat(found.map { it.isSynced }).containsExactly(true, true, false).inOrder()
        assertThat(search.chosen).isSameInstanceAs(found.first())
        val before = app.lyricsVersion
        app.useLyrics(search, found.last())
        until { app.lyricsVersion > before }
        assertThat(app.lyricsSearch).isNull()
    }

    @Test
    fun `a new song and Escape end the search`() = stage(playsBoutIt = true) {
        app.searchLyrics(library.boutIt)
        settle()
        press(Key.Escape)
        assertThat(app.lyricsSearch).isNull()
        assertThat(app.mode).isEqualTo(WindowMode.NowPlaying)
        app.searchLyrics(library.boutIt)
        player.next()
        settle()
        assertThat(app.lyricsSearch).isNull()
    }
}
