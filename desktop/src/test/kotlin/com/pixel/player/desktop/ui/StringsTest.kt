package com.pixel.player.desktop.ui

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.MacHost
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.ui.language.Language
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class StringsTest {
    private val before = Host.current

    @BeforeEach
    fun onMac() {
        Host.current = MacHost
    }

    @AfterEach
    fun backHome() {
        Host.current = before
    }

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
    fun `another account tells only what gets lost, with its size in the figures of the language`() {
        fun text(language: Language, downloads: Int, bytes: Long, favorites: Int) =
            language.texts.changeAccountText(ServerLoss(downloads, bytes, favorites)).replace('\u00A0', ' ')
        assertThat(text(Language.English, 1, 400_000, 0)).isEqualTo("1 downloaded song (1 MB) will be deleted from this Mac.")
        assertThat(text(Language.English, 0, 0, 1)).isEqualTo("1 change to favorites that the server doesn’t have yet will be lost.")
        assertThat(text(Language.English, 12, 999_900_000, 0)).contains("(1.0 GB)")
        assertThat(text(Language.Turkish, 12, 1_340_000_000, 3)).isEqualTo(
            "İndirilen 12 şarkı (1,3 GB) bu Mac’ten silinir.\n" +
                "Favorilerde yaptığınız ve sunucuya henüz iletilmemiş 3 değişiklik kaybolur.",
        )
    }

    @Test
    fun `initials come from the first artist and from any script`() {
        assertThat(listOf("Don Tolmera;SolBarri", "MOSS ON THE FERMENTED BRICKS", "göksel", "星を見たい", "(G)I-DLE", "€£", "").map(Strings::initials))
            .containsExactly("DT", "MO", "G", "星", "G", "€", "").inOrder()
    }
}
