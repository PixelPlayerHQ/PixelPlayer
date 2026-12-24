package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MultiLangRomanizerTest {

    /** Each line together with its expected reading, all in one song. */
    private fun assertReadings(vararg lines: Pair<String, String?>) {
        assertThat(MultiLangRomanizer.romanizeLines(lines.map { it.first }))
            .containsExactlyElementsIn(lines.map { it.second }).inOrder()
    }

    @Test
    fun `Korean consonants that join across syllables are written once`() = assertReadings(
        "합니다" to "Hamnida",
        "몰라" to "Molla",
        "국내" to "Gungnae",
        "연락" to "Yeollak",
        "축하해" to "Chukhahae",
        "있는" to "Inneun",
        "좋다" to "Jota",
        "좋고" to "Joko",
        "많다" to "Manta",
        "옷이" to "Osi",
        "같은" to "Gateun",
        "사랑" to "Sarang"
    )

    @Test
    fun `Hindi gets the vowels it does not write`() = assertReadings(
        "नमस्ते" to "Namaste",
        "कल" to "Kal",
        "हम सनम" to "Ham sanam",
        "समझना" to "Samajhnaa",
        "लड़का" to "Larkaa",
        "मुहब्बत" to "Muhabbat",
        "इंतज़ार" to "Intazaar",
        "मित्र" to "Mitra",
        "दोस्त" to "Dost",
        "ज्ञान" to "Gyaan",
        "न" to "Na"
    )

    @Test
    fun `Hindi words spelled with vowel signs stay as they were`() = assertReadings(
        "तुम ही हो" to "Tum hee ho",
        "मेरे दिल में" to "Mere dil men"
    )

    @Test
    fun `Punjabi gets the vowels it does not write`() = assertReadings(
        "ਮਨ" to "Man",
        "ਸੋਹਣੀ" to "Sohnee",
        "ਤੇਰੇ ਨਾਲ" to "Tere naal",
        "ਪੰਜਾਬ" to "Panjaab",
        "ਸੱਚ" to "Sacch",
        "ਆਜਾ" to "Aajaa"
    )

    @Test
    fun `Chinese syllables with ü keep the letter`() = assertReadings(
        "旅行" to "Lü xing",
        "女人" to "Nü ren"
    )

    @Test
    fun `Chinese lyrics that borrow a kana keep their pinyin`() = assertReadings(
        "我爱你の世界" to "Wo ai ni のshi jie",
        "月亮代表我的心" to "Yue liang dai biao wo de xin",
        "爱・情" to "Ai ・qing"
    )

    @Test
    fun `Han lines of Japanese lyrics are not read as Chinese`() {
        // The Japanese readings need the dictionary, which is not installed here.
        assertReadings("夜空" to null, "君の名は" to null, "Hello" to null)
    }

    @Test
    fun `Russian keeps the usual ogo and ego`() = assertReadings(
        "много" to "Mnogo",
        "огонь" to "Ogony",
        "его" to "Yego",
        "ты и я" to "Ty i ya"
    )

    @Test
    fun `Bulgarian is told from the whole song and keeps its hard sign`() = assertReadings(
        "България" to "Balgariya",
        "къща" to "Kashta",
        "щастие" to "Shtastie"
    )

    @Test
    fun `Serbian spelling is the same on every line`() = assertReadings(
        "Љубав и цвеће" to "Ljubav i cveće",
        "Жена" to "Žena",
        "Хвала" to "Hvala",
        "Шума" to "Šuma",
        "Јутро" to "Jutro"
    )

    @Test
    fun `a foreign word does not change the language of a Cyrillic song`() = assertReadings(
        "мы были там" to "My byli tam",
        "ты и мы" to "Ty i my",
        "вы и Љубав" to "Vy i Lyubav",
        "жена" to "Zhena"
    )

    @Test
    fun `lines in Latin script need no reading`() = assertReadings("Hello" to null, "" to null, "¿Qué?" to null)
}
