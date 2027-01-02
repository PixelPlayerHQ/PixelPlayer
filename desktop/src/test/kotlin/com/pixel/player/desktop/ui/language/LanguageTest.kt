package com.pixel.player.desktop.ui.language

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Texts
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test

class LanguageTest {
    private val translations = Language.entries - Language.English

    /** What a language may leave as it is in English: units, and what only joins other texts. */
    private val shared = setOf(
        "getDecibelUnit", "getBitUnit", "getKiloHertzUnit", "getBitrateUnit", "band", "minutes", "seconds", "output",
        "getMegabyteUnit", "getGigabyteUnit", "getSentenceEnd", "getLyricsTab", "getDecimalSeparator", "getGroupSeparator", "number", "getControlKey",
    )

    private val open: List<Method> = Texts::class.java.declaredMethods
        .filterNot { Modifier.isFinal(it.modifiers) || Modifier.isPrivate(it.modifiers) || Modifier.isStatic(it.modifiers) || it.isSynthetic }
        .onEach { it.isAccessible = true }

    private fun Texts.say(method: Method, vararg arguments: Any): String = method.invoke(this, *arguments).toString()

    @Test
    fun `every language has every text`() {
        assertThat(open.size).isGreaterThan(300)
        for (language in translations) {
            val own = language.texts.javaClass.declaredMethods.map { it.name to it.parameterTypes.toList() }.toSet()
            val missing = open.filter { it.name !in shared && (it.name to it.parameterTypes.toList()) !in own }.map { it.name }
            assertWithMessage(language.label).that(missing).isEmpty()
        }
    }

    @Test
    fun `a text keeps what is put into it in every language`() {
        for (method in open.filter { it.parameterCount > 0 }) {
            val arguments = Array<Any>(method.parameterCount) { if (method.parameterTypes[it] == String::class.java) "«$it»" else 41 + it * 16 }
            val expected = arguments.filter { "$it" in Language.English.texts.say(method, *arguments) }
            for (language in translations) {
                val text = language.texts.say(method, *arguments)
                assertWithMessage("${language.label}: $text").that(arguments.filter { "$it" in text }).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `numbers of songs follow the plural rules and the figures of the language`() {
        fun songs(language: Language, vararg counts: Int) = counts.map(language.texts::songs)
        assertThat(songs(Language.English, 0, 1, 2, 1234)).containsExactly("0 songs", "1 song", "2 songs", "1,234 songs").inOrder()
        assertThat(songs(Language.Turkish, 1, 2, 1234567)).containsExactly("1 şarkı", "2 şarkı", "1.234.567 şarkı").inOrder()
        assertThat(songs(Language.French, 0, 1, 2)).containsExactly("0 chanson", "1 chanson", "2 chansons").inOrder()
        assertThat(songs(Language.Portuguese, 0, 1, 2)).containsExactly("0 música", "1 música", "2 músicas").inOrder()
        assertThat(songs(Language.Spanish, 1, 2, 1234, 12345)).containsExactly("1 canción", "2 canciones", "1234 canciones", "12.345 canciones").inOrder()
        assertThat(songs(Language.Czech, 1, 2, 4, 5, 22)).containsExactly("1 skladba", "2 skladby", "4 skladby", "5 skladeb", "22 skladeb").inOrder()
        assertThat(songs(Language.Slovak, 1, 3, 0)).containsExactly("1 skladba", "3 skladby", "0 skladieb").inOrder()
        assertThat(songs(Language.Russian, 1, 2, 5, 11, 12, 21, 22, 111, 1234)).containsExactly(
            "1 трек", "2 трека", "5 треков", "11 треков", "12 треков", "21 трек", "22 трека", "111 треков", "1\u00A0234 трека",
        ).inOrder()
        assertThat(songs(Language.Arabic, 1, 2, 3, 11, 100, 103))
            .containsExactly("أغنية واحدة", "أغنيتان", "3 أغانٍ", "11 أغنية", "100 أغنية", "103 أغانٍ").inOrder()
    }

    /** A noun or a verb that was left in one form would show here, for any of the counts. */
    @Test
    fun `everything that counts has all the forms of the language`() {
        val counts = listOf(1, 2, 3, 5, 11, 21, 22, 25, 100)
        val forms = mapOf(Language.Russian to 3, Language.Czech to 3, Language.Slovak to 3, Language.Arabic to 4)
        val counting = open.filter {
            it.name in setOf("songs", "folders", "albums", "artists", "files", "addSongs", "removedSongs", "downloading", "lyricsResults", "notFound")
        }
        for ((language, expected) in forms) for (method in counting) {
            val wordings = counts.map { language.texts.say(method, it).replace(Regex("\\d+"), "#") }.toSet()
            if (wordings.size == 1) continue
            assertWithMessage("${language.label}: $wordings").that(wordings.size).isAtLeast(expected)
        }
    }

    @Test
    fun `the system decides by the first language that the app has`() {
        fun of(vararg tags: String) = Language.preferred(tags.toList())
        assertThat(of("tr-TR", "en-US")).isEqualTo(Language.Turkish)
        assertThat(of("ja-JP", "de-AT", "en-GB")).isEqualTo(Language.German)
        assertThat(of("pt-PT")).isEqualTo(Language.Portuguese)
        assertThat(of("nn-NO")).isEqualTo(Language.Norwegian)
        assertThat(of("zh-Hans-CN")).isEqualTo(Language.Chinese)
        assertThat(of("zh-Hant-TW", "ko-KR")).isEqualTo(Language.Korean)
        assertThat(of("ja-JP")).isEqualTo(Language.English)
        assertThat(of()).isEqualTo(Language.English)
    }

    /** Every pixel has to be that of a window which was in the language from the start. */
    @Test
    fun `an open window changes its language at once`() {
        for (screen in listOf(Screen.Settings, Screen.Equalizer, Screen.Songs)) for (language in listOf(Language.Turkish, Language.Arabic)) {
            fun picture(first: Language, second: Language) = Stage(1280, 820, isDark = true, language = first).use { stage ->
                // The wave of the seek bar would move on by the clock.
                stage.app.togglePlay()
                stage.app.go(screen)
                stage.settle()
                stage.app.speak(second)
                stage.settle()
                stage.picture().use { it.pixels() }
            }
            assertWithMessage("$screen in ${language.label}").that(picture(Language.English, language).contentEquals(picture(language, language))).isTrue()
        }
    }

    private fun Image.pixels(): ByteArray = checkNotNull(Bitmap.makeFromImage(this).readPixels())
}
