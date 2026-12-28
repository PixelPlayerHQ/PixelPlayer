package com.pixel.player.data.cue

import java.nio.charset.Charset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CueParserTest {

    @Test
    fun `parses a standard single-file album sheet`() {
        val sheet = CueParser.parse(
            """
            PERFORMER "Pink Floyd"
            TITLE "The Wall"
            REM DATE 1979
            REM GENRE "Progressive Rock"
            REM DISCNUMBER 1
            FILE "Pink Floyd - The Wall.flac" WAVE
              TRACK 01 AUDIO
                TITLE "In the Flesh?"
                PERFORMER "Pink Floyd"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "The Thin Ice"
                PERFORMER "Pink Floyd"
                INDEX 01 03:17:40
              TRACK 03 AUDIO
                TITLE "Another Brick in the Wall, Part 1"
                PERFORMER "Pink Floyd"
                INDEX 01 05:45:20
            """.trimIndent()
        )

        assertNotNull(sheet)
        sheet!!
        assertEquals("The Wall", sheet.title)
        assertEquals("Pink Floyd", sheet.performer)
        assertEquals(1979, sheet.year)
        assertEquals("Progressive Rock", sheet.genre)
        assertEquals(1, sheet.discNumber)
        assertEquals(1, sheet.files.size)

        val file = sheet.files.single()
        assertEquals("Pink Floyd - The Wall.flac", file.fileName)
        assertEquals(3, file.tracks.size)

        val first = file.tracks[0]
        assertEquals(1, first.number)
        assertEquals("In the Flesh?", first.title)
        assertEquals("Pink Floyd", first.performer)
        assertEquals(0L, first.startMs)
        assertEquals(197_533L, first.endMs)

        val second = file.tracks[1]
        assertEquals(2, second.number)
        assertEquals("The Thin Ice", second.title)
        // 03:17:40 = 3 min + 17 s + 40 frames (40 * 1000 / 75 = 533 ms)
        assertEquals(197_533L, second.startMs)
        // 05:45:20 = 5 min + 45 s + 266 ms
        assertEquals(345_266L, second.endMs)

        val third = file.tracks[2]
        assertEquals(3, third.number)
        assertEquals(345_266L, third.startMs)
        // The last track ends where the audio file ends; the caller fills this in.
        assertNull(third.endMs)
    }

    @Test
    fun `pregap audio stays at the end of the previous track`() {
        val sheet = CueParser.parse(
            """
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                TITLE "One"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Two"
                INDEX 00 04:00:00
                INDEX 01 04:02:00
              TRACK 03 AUDIO
                TITLE "Three"
                INDEX 01 06:30:00
            """.trimIndent()
        )!!

        val tracks = sheet.files.single().tracks
        // The previous track covers the next track's INDEX 00..01 pregap instead of leaving a hole.
        assertEquals(242_000L, tracks[0].endMs)
        assertEquals(242_000L, tracks[1].startMs)
        assertEquals(390_000L, tracks[1].endMs)
    }

    @Test
    fun `supports unquoted file names and multiple FILE entries`() {
        val sheet = CueParser.parse(
            """
            PERFORMER "Artist"
            TITLE "Double Disc"
            FILE disc1.wav WAVE
              TRACK 01 AUDIO
                TITLE "Disc 1 Track 1"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Disc 1 Track 2"
                INDEX 01 02:00:00
            FILE "disc2.flac"
              TRACK 03 AUDIO
                TITLE "Disc 2 Track 1"
                INDEX 01 00:00:00
            """.trimIndent()
        )!!

        assertEquals(2, sheet.files.size)
        assertEquals("disc1.wav", sheet.files[0].fileName)
        assertEquals("disc2.flac", sheet.files[1].fileName)
        assertEquals(listOf(1, 2), sheet.files[0].tracks.map { it.number })
        assertEquals(listOf(3), sheet.files[1].tracks.map { it.number })
        assertEquals(0L, sheet.files[1].tracks.single().startMs)
    }

    @Test
    fun `skips data tracks and tracks without INDEX 01`() {
        val sheet = CueParser.parse(
            """
            FILE "mixed.bin" BINARY
              TRACK 01 MODE1/2352
                TITLE "Data"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Audio"
                INDEX 01 00:04:00
              TRACK 03 AUDIO
                TITLE "Broken"
            """.trimIndent()
        )!!

        val tracks = sheet.files.single().tracks
        assertEquals(listOf(2), tracks.map { it.number })
        assertEquals(4_000L, tracks.single().startMs)
        assertNull(tracks.single().endMs)
    }

    @Test
    fun `the title of a data track does not become the album's`() {
        val sheet = CueParser.parse(
            """
            TITLE "Album"
            PERFORMER "Band"
            FILE "mixed.bin" BINARY
              TRACK 01 MODE1/2352
                TITLE "Data"
                PERFORMER "Nobody"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                INDEX 01 00:04:00
            """.trimIndent()
        )!!

        assertEquals("Album", sheet.title)
        assertEquals("Band", sheet.performer)
    }

    @Test
    fun `decodes Windows-1251 cue sheets`() {
        val text = """
            PERFORMER "Сплин"
            TITLE "Гранатовый альбом"
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Английский чай"
                INDEX 01 00:00:00
        """.trimIndent()
        val bytes = text.toByteArray(Charset.forName("windows-1251"))

        val sheet = CueParser.parse(bytes)!!
        assertEquals("Сплин", sheet.performer)
        assertEquals("Гранатовый альбом", sheet.title)
        assertEquals("Английский чай", sheet.files.single().tracks.single().title)
    }

    @Test
    fun `decodes sheets written in the encoding of other languages`() {
        assertDecodes("windows-1252", "Stromae", "Racine carrée", "Ta fête", "Bâtard", "Moules frites")
        assertDecodes("windows-1252", "Die Ärzte", "Geräusch", "Als ich den Punk erfand", "Dinge von denen")
        assertDecodes("windows-1250", "Myslovitz", "Miłość w czasach popkultury", "Dla Ciebie", "Kraków", "Mieć czy być")
        assertDecodes("Shift_JIS", "スピッツ", "ハチミツ", "涙がキラリ☆", "歩き出せ、クローバー", "ロビンソン")
        assertDecodes("GB18030", "万能青年旅店", "冀西南林路行", "早", "泥河", "平等云雾", "采石", "山雀")
        assertDecodes("windows-1251", "ДДТ", "Metel", "Gorod", "Kapitan", "Vremya")
    }

    private fun assertDecodes(charset: String, performer: String, album: String, vararg titles: String) {
        val text = buildString {
            append("PERFORMER \"$performer\"\nTITLE \"$album\"\nFILE \"$performer - $album.flac\" WAVE\n")
            titles.forEachIndexed { index, title ->
                append("  TRACK 0${index + 1} AUDIO\n    TITLE \"$title\"\n    INDEX 01 0$index:00:00\n")
            }
        }

        val sheet = CueParser.parse(text.toByteArray(Charset.forName(charset)))!!

        assertEquals(performer, sheet.performer)
        assertEquals(album, sheet.title)
        // The album image is only found when its name is read correctly.
        assertEquals("$performer - $album.flac", sheet.files.single().fileName)
        assertEquals(titles.toList(), sheet.files.single().tracks.map { it.title })
    }

    @Test
    fun `decodes UTF-8 with BOM and keeps Cyrillic titles`() {
        val text = """
            PERFORMER "Сплин"
            TITLE "Гранатовый альбом"
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Английский чай"
                INDEX 01 00:00:00
        """.trimIndent()
        val body = text.toByteArray(Charsets.UTF_8)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body

        val sheet = CueParser.parse(bytes)!!
        assertEquals("Сплин", sheet.performer)
        assertEquals("Английский чай", sheet.files.single().tracks.single().title)
    }

    @Test
    fun `decodes UTF-16 with BOM`() {
        val text = "TITLE \"Über\"\nFILE \"a.flac\" WAVE\n  TRACK 01 AUDIO\n    TITLE \"Lied\"\n    INDEX 01 00:00:00"
        val body = text.toByteArray(Charsets.UTF_16LE)
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + body

        val sheet = CueParser.parse(bytes)!!
        assertEquals("Über", sheet.title)
        assertEquals("Lied", sheet.files.single().tracks.single().title)
    }

    @Test
    fun `tolerates malformed lines and returns null without tracks`() {
        val sheet = CueParser.parse(
            """
            PERFORMER "Artist"
            TITLE "Album"
            GARBAGE LINE THAT MEANS NOTHING
            FILE
              TRACK XX AUDIO
                INDEX 01 00:00:00
            """.trimIndent()
        )
        assertNull(sheet)

        val partial = CueParser.parse(
            """
            TITLE "Album"
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Track"
                INDEX 01 not-a-time
              TRACK 02 AUDIO
                TITLE "Good"
                INDEX 01 01:00:00
            """.trimIndent()
        )!!
        assertEquals(listOf(2), partial.files.single().tracks.map { it.number })
        assertEquals(60_000L, partial.files.single().tracks.single().startMs)
    }

    @Test
    fun `parses timestamps with minutes past 59`() {
        assertEquals(0L, CueParser.parseTimestamp("00:00:00"))
        assertEquals(1_000L, CueParser.parseTimestamp("00:01:00"))
        assertEquals(986L, CueParser.parseTimestamp("00:00:74"))
        assertEquals(61_000L, CueParser.parseTimestamp("01:01:00"))
        assertEquals(3_600_000L, CueParser.parseTimestamp("60:00:00"))
        assertNull(CueParser.parseTimestamp("bad"))
        assertNull(CueParser.parseTimestamp("1:2"))
    }

    @Test
    fun `handles tracks with their own performer and missing album fields`() {
        val sheet = CueParser.parse(
            """
            FILE "mix.flac" WAVE
              TRACK 01 AUDIO
                TITLE "Song A"
                PERFORMER "Artist A"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Song B"
                PERFORMER "Artist B"
                INDEX 01 03:00:00
            """.trimIndent()
        )!!

        assertNull(sheet.title)
        assertNull(sheet.performer)
        assertNull(sheet.year)
        assertNull(sheet.genre)
        assertNull(sheet.discNumber)
        val tracks = sheet.files.single().tracks
        assertEquals("Artist A", tracks[0].performer)
        assertEquals("Artist B", tracks[1].performer)
    }

    @Test
    fun `tabs separate a command from its values like spaces do`() {
        val sheet = CueParser.parse(
            "TITLE\t\"Album\"\nREM\tDATE\t1979\nREM GENRE\tRock\nFILE\timage.flac\tWAVE\n" +
                "\tTRACK\t01\tAUDIO\n\t\tTITLE\t\"One\"\n\t\tINDEX\t01\t00:00:00\n" +
                "\tTRACK\t02\tAUDIO\n\t\tINDEX\t01\t01:00:00\n"
        )!!

        assertEquals("Album", sheet.title)
        assertEquals(1979, sheet.year)
        assertEquals("Rock", sheet.genre)
        val file = sheet.files.single()
        assertEquals("image.flac", file.fileName)
        assertEquals("One", file.tracks[0].title)
        assertEquals(listOf(0L, 60_000L), file.tracks.map { it.startMs })
    }
}
