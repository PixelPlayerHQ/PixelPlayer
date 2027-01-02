package com.pixel.player.desktop.ui

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class StringsTest {
    @Test
    fun `a path gives up folders from its middle, never the name of the file`() {
        val path = "~/Music/Old/2014/Various Artists/Intro.flac"
        fun short(length: Int) = Strings.shortPath(path) { it.length <= length }
        assertThat(short(100)).isEqualTo(path)
        assertThat(short(41)).isEqualTo("~/Music/…/2014/Various Artists/Intro.flac")
        assertThat(short(30)).isEqualTo("~/Music/Old/2014/…/Intro.flac")
        assertThat(short(26)).isEqualTo("~/Music/Old/…/Intro.flac")
        assertThat(short(12)).isEqualTo("Intro.flac")
        assertThat(short(3)).isEqualTo("Intro.flac")
    }

    @Test
    fun `initials come from the first artist and from any script`() {
        assertThat(listOf("Don Toliver;SahBabii", "MASS OF THE FERMENTING DREGS", "göksel", "夢を見たい", "(G)I-DLE", "¥$", "").map(Strings::initials))
            .containsExactly("DT", "MO", "G", "夢", "G", "¥", "").inOrder()
    }
}
