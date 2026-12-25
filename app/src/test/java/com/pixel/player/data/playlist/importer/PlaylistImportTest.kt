package com.pixel.player.data.playlist.importer

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.readPlaylistText
import java.io.ByteArrayInputStream
import org.junit.jupiter.api.Test

class PlaylistImportTest {

    private val library = listOf(
        song("1", "Halo", "Beyoncé"),
        song("2", "Halo", "Depeche Mode"),
        song("3", "Señorita", "Shawn Mendes", artists = listOf("Shawn Mendes", "Camila Cabello")),
        song("4", "Get Lucky", "Daft Punk", album = "Random Access Memories", durationMs = 369_000),
        song("5", "Here Comes the Sun", "The Beatles", album = "Abbey Road"),
        song("6", "Café del Mar", "Energy 52"),
        song("7", "Bohemian Rhapsody", "Queen"),
    )
    private val matcher = PlaylistMatcher(library)

    private fun match(title: String, artist: String? = null, ambiguous: Boolean = false, album: String? = null, durationMs: Long? = null) =
        matcher.match(ImportEntry(source = title, title = title, artist = artist, album = album, durationMs = durationMs, ambiguousOrder = ambiguous))

    @Test
    fun `diacritics and case do not matter`() {
        val result = match("HALO", artist = "Beyonce")

        assertThat(result.song?.id).isEqualTo("1")
        assertThat(result.confidence).isEqualTo(MatchConfidence.EXACT)
    }

    @Test
    fun `featured artists are stripped from titles and still match the credits`() {
        val result = match("Señorita (feat. Camila Cabello)", artist = "Camila Cabello")

        assertThat(result.song?.id).isEqualTo("3")
        assertThat(result.confidence).isEqualTo(MatchConfidence.EXACT)
    }

    @Test
    fun `the artist picks between songs with the same title`() {
        assertThat(match("Halo", artist = "Depeche Mode").song?.id).isEqualTo("2")
    }

    @Test
    fun `a title shared by several artists without an artist needs review`() {
        assertThat(match("Halo").confidence).isEqualTo(MatchConfidence.LIKELY)
    }

    @Test
    fun `a version note alone is likely, album and length make it exact`() {
        assertThat(match("Get Lucky - Radio Edit", artist = "Daft Punk").confidence).isEqualTo(MatchConfidence.LIKELY)
        val confirmed = match("Get Lucky (Remastered)", artist = "Daft Punk", album = "Random Access Memories", durationMs = 368_000)

        assertThat(confirmed.song?.id).isEqualTo("4")
        assertThat(confirmed.confidence).isEqualTo(MatchConfidence.EXACT)
    }

    @Test
    fun `a leading The and a typo still find the song`() {
        val result = match("Bohemian Rapsody", artist = "Queen")

        assertThat(result.song?.id).isEqualTo("7")
        assertThat(result.confidence).isEqualTo(MatchConfidence.LIKELY)
        assertThat(match("Here Comes The Sun", artist = "Beatles").song?.id).isEqualTo("5")
    }

    @Test
    fun `title and artist the other way round are recognized`() {
        val result = match("Queen", artist = "Bohemian Rhapsody", ambiguous = true)

        assertThat(result.song?.id).isEqualTo("7")
    }

    @Test
    fun `songs not in the library stay unmatched`() {
        assertThat(match("Smells Like Teen Spirit", artist = "Nirvana").confidence).isEqualTo(MatchConfidence.NONE)
        // Same title by another artist is a different recording.
        assertThat(match("Halo", artist = "Bon Jovi").song).isNull()
    }

    @Test
    fun `exportify csv rows keep quoted commas inside fields`() {
        val csv = """
            "Track URI","Track Name","Artist Name(s)","Album Name","Duration (ms)"
            "spotify:track:1","Señorita","Shawn Mendes,Camila Cabello","Señorita","190799"
            "spotify:track:2","Get Lucky (feat. Pharrell Williams, Nile Rodgers)","Daft Punk","Random Access Memories","369000"
        """.trimIndent()

        val parsed = PlaylistTextParser.parse(csv, "Road trip.csv")

        assertThat(parsed.format).isEqualTo(ImportFormat.CSV)
        assertThat(parsed.suggestedName).isEqualTo("Road trip")
        assertThat(parsed.entries.map { it.title })
            .containsExactly("Señorita", "Get Lucky (feat. Pharrell Williams, Nile Rodgers)").inOrder()
        assertThat(parsed.entries[0].artist).isEqualTo("Shawn Mendes,Camila Cabello")
        assertThat(parsed.entries[1].durationMs).isEqualTo(369_000)
        assertThat(parsed.entries.map { matcher.match(it).song?.id }).containsExactly("3", "4").inOrder()
    }

    @Test
    fun `plain lists read Artist - Title with optional numbering`() {
        val parsed = PlaylistTextParser.parse("1. Queen - Bohemian Rhapsody\n\n# comment\n2) Energy 52 – Cafe del Mar\nHalo")

        assertThat(parsed.format).isEqualTo(ImportFormat.TEXT)
        assertThat(parsed.entries.map { it.artist to it.title }).containsExactly(
            "Queen" to "Bohemian Rhapsody",
            "Energy 52" to "Cafe del Mar",
            null to "Halo",
        ).inOrder()
        assertThat(matcher.match(parsed.entries[1]).song?.id).isEqualTo("6")
    }

    @Test
    fun `m3u without usable paths takes titles from EXTINF or file names`() {
        val m3u = """
            #EXTM3U
            #PLAYLIST:Mix
            #EXTINF:354,Queen - Bohemian Rhapsody
            /storage/old-phone/Music/queen.mp3
            ../Music/03%20-%20The%20Beatles%20-%20Here%20Comes%20the%20Sun.flac
        """.trimIndent()

        val parsed = PlaylistTextParser.parse(m3u, "mix.m3u8")

        assertThat(parsed.format).isEqualTo(ImportFormat.M3U)
        assertThat(parsed.suggestedName).isEqualTo("Mix")
        assertThat(parsed.entries.map { it.artist to it.title }).containsExactly(
            "Queen" to "Bohemian Rhapsody",
            "The Beatles" to "Here Comes the Sun",
        ).inOrder()
        assertThat(parsed.entries[0].durationMs).isEqualTo(354_000)
        assertThat(parsed.entries.map { matcher.match(it).song?.id }).containsExactly("7", "5").inOrder()
    }

    @Test
    fun `a list longer than the limit says that its end is missing`() {
        val limit = PlaylistTextParser.MAX_ENTRIES
        val csvHeader = "Track Name,Artist Name\n"
        val lists = mapOf<String, (Int) -> String>(
            "list.txt" to { count -> (1..count).joinToString("\n") { "Artist - Song $it" } },
            "list.m3u" to { count -> "#EXTM3U\n" + (1..count).joinToString("\n") { "Music/Song $it.mp3" } },
            "list.csv" to { count -> csvHeader + (1..count).joinToString("\n") { "Song $it,Artist" } },
        )

        for ((fileName, list) in lists) {
            val complete = PlaylistTextParser.parse(list(limit), fileName)
            assertThat(complete.entries).hasSize(limit)
            assertThat(complete.isTruncated).isFalse()

            val longer = PlaylistTextParser.parse(list(limit + 1), fileName)
            assertThat(longer.entries).hasSize(limit)
            assertThat(longer.isTruncated).isTrue()
        }
    }

    @Test
    fun `an iTunes export in UTF-16 with bare CR line ends reads row by row`() {
        val export = "Name\tArtist\tAlbum\rSeñorita\tShawn Mendes\tSeñorita\rHalo\tBeyoncé\tI Am\r"
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + export.toByteArray(Charsets.UTF_16LE)

        val text = checkNotNull(ByteArrayInputStream(bytes).readPlaylistText(maxBytes = 10_000))
        val parsed = PlaylistTextParser.parse(text, "Mix.txt")

        assertThat(parsed.format).isEqualTo(ImportFormat.CSV)
        assertThat(parsed.entries.map { it.artist to it.title })
            .containsExactly("Shawn Mendes" to "Señorita", "Beyoncé" to "Halo").inOrder()
    }

    @Test
    fun `names match exactly first, then by a unique prefix`() {
        val names = listOf("Morning", "Morning run", "Evening chill")

        assertThat(PlaylistTextNormalizer.bestNameMatch(names, "morning") { it }).isEqualTo("Morning")
        assertThat(PlaylistTextNormalizer.bestNameMatch(names, "EVENING") { it }).isEqualTo("Evening chill")
        assertThat(PlaylistTextNormalizer.bestNameMatch(names, "night") { it }).isNull()
    }

    private fun song(
        id: String,
        title: String,
        artist: String,
        artists: List<String> = listOf(artist),
        album: String = "Album $id",
        durationMs: Long = 200_000,
    ) = Song(
        id = id,
        title = title,
        artist = artist,
        artistId = id.toLong(),
        artists = artists.mapIndexed { index, name -> ArtistRef(id = index.toLong(), name = name, isPrimary = index == 0) },
        album = album,
        albumId = id.toLong(),
        path = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = durationMs,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )
}
