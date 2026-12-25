package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.charset.Charset
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class LegacyTextDecoderTest {

    @TempDir
    lateinit var musicDir: File

    private fun assertDecodes(charset: String, text: String) {
        val bytes = text.toByteArray(Charset.forName(charset))
        assertThat(bytes.decodeOrNull(Charsets.UTF_8)).isNull()
        assertThat(LegacyTextDecoder.decode(bytes)).isEqualTo(text)
    }

    private fun assertRefuses(charset: String, text: String) {
        assertThat(LegacyTextDecoder.decode(text.toByteArray(Charset.forName(charset)))).isNull()
    }

    @Test
    fun `East Asian encodings are told apart`() {
        assertDecodes("GB18030", "[00:01.00]你问我爱你有多深\n[00:05.20]我爱你有几分\n[00:10.00]我的情也真")
        assertDecodes("GB18030", "[00:01.00]愛情なんて忘れて\n[00:01.00]忘掉爱情什么的\n[00:05.00]一个人舞动华尔兹")
        assertDecodes("Big5", "[00:01.00]你問我愛你有多深\n[00:05.20]我愛你有幾分\n[00:10.00]我的情也真")
        assertDecodes("Shift_JIS", "[00:01.00]愛情なんて忘れて\n[00:05.00]一人ワルツを踊る")
        assertDecodes("EUC-KR", "[00:01.00]사랑했지만 그대를 사랑했지만\n[00:05.00]그저 이렇게 멀리서 바라볼 뿐")
    }

    @Test
    fun `short text that fits several East Asian encodings is read in the language it is written in`() {
        assertDecodes("GB18030", "[00:01.00]你好")
        assertDecodes("GB18030", "[00:01.00]我爱你\n[00:02.00]你好吗")
        assertDecodes("EUC-KR", "[00:01.00]사랑해")
        assertDecodes("EUC-KR", "[00:01.00]안녕 내 사랑\n[00:05.00]愛")
        assertDecodes("EUC-JP", "[00:01.00]愛情なんて忘れて\n[00:05.00]一人ワルツを踊る")
        assertDecodes("GB18030", "[00:01.00]愛情なんて忘れて\n[00:05.00]一人ワルツを踊る")
    }

    @Test
    fun `text that could be either Korean or Chinese is refused`() {
        // Rare characters in both languages, so neither reading is more likely.
        assertRefuses("GB18030", "[00:01.00]膊唬")
    }

    @Test
    fun `Cyrillic encodings are told apart`() {
        assertDecodes("windows-1251", "[00:01.00]Группа крови на рукаве\n[00:05.00]Мой порядковый номер — на рукаве")
        assertDecodes("windows-1251", "[00:01.00]Ой у лузі червона калина похилилася")
        assertDecodes("KOI8-R", "[00:01.00]Группа крови на рукаве\n[00:05.00]Мой порядковый номер на рукаве")
    }

    @Test
    fun `Latin encodings are told apart`() {
        assertDecodes("windows-1252", "[00:01.00]Où sont passées les années d’été, ça y est, déjà là-bas")
        assertDecodes("windows-1252", "[00:01.00]Über den Wolken muß die Freiheit wohl grenzenlos sein, schön")
        assertDecodes("windows-1252", "[00:01.00]¿Dónde estás, corazón? Mañana será otro día")
        assertDecodes("windows-1252", "[00:01.00]Don’t stop, it’s “alright” — I’m fine")
        assertDecodes("windows-1250", "[00:01.00]gdy głowa pełna marzeń, śpij już łagodnie")
        assertDecodes("windows-1250", "[00:01.00]Ještě včera svítilo měsíční světlo na kůň")
        assertDecodes("windows-1250", "[00:01.00]Őszi szél fúj a kertben, hűvös az este")
        assertDecodes("windows-1254", "[00:01.00]Aşkın bana yeter, gözlerin ışığım")
    }

    @Test
    fun `Latin lists whose accents are nearly all capitals are neither Chinese nor Cyrillic`() {
        assertDecodes("windows-1252", "Die Ärzte - Junge.mp3\nDie Ärzte - Schrei nach Liebe.mp3\nDie Ärzte - Zu spät.mp3")
        assertDecodes("windows-1252", "Ásgeir - King and Cross.mp3\nÁsgeir - Torrent.mp3")
        assertDecodes("windows-1252", "Âme - Rej.mp3")
        assertDecodes("windows-1252", "À la claire fontaine.mp3")
    }

    @Test
    fun `short Big5 text with only plain second bytes is still Chinese`() {
        assertDecodes("Big5", "[00:01.00]你好")
    }

    @Test
    fun `text it cannot tell is refused instead of guessed`() {
        assertRefuses("windows-1253", "[00:01.00]Σε θέλω πολύ αγάπη μου\n[00:05.00]Η καρδιά μου χτυπάει για σένα")
        assertRefuses("windows-1255", "[00:01.00]אני אוהב אותך כל כך\n[00:05.00]הלב שלי דופק בשבילך")
        assertRefuses("windows-1256", "[00:01.00]حبيبي يا نور العين\n[00:05.00]يا ساكن خيالي")
        assertThat(LegacyTextDecoder.decode(ByteArray(4_000) { (it * 7_919 % 251).toByte() })).isNull()
    }

    @Test
    fun `a GBK lrc file next to the song is read`() {
        val file = File(musicDir, "song.lrc")
        file.writeBytes("[00:01.00]你问我爱你有多深\n[00:05.20]我爱你有几分".toByteArray(Charset.forName("GBK")))

        val result = LyricsImportSecurity.validateLocalLyricsFile(file) as LyricsImportValidationResult.Valid

        assertThat(result.value.parsedLyrics.synced!!.map { it.line }).containsExactly("你问我爱你有多深", "我爱你有几分").inOrder()
    }
}
