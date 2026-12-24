package com.pixel.player.data.playlist.nlp

import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.File
import kotlin.random.Random

/**
 * Requests people type, and what the mix must hold for each. The rules that read a request affect
 * one another, so every change to them has to pass this whole list.
 */
class SmartMixRequestTest {

    /** A [request] and what its mix must be: [fits] for every song, or the exact [songs] in order. */
    data class Case(
        val request: String,
        val size: Int? = null,
        val songs: List<Song>? = null,
        val fits: (Song) -> Boolean = { true },
    ) {
        override fun toString() = request
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests", "localizedRequests")
    fun `a request gives the songs it asks for`(case: Case) {
        val mix = mix(case.request)
        val shown = mix.joinToString { "${it.artist} (${it.genre}, ${it.year})" }
        if (case.songs != null) assertEquals(case.songs.map { it.id }, mix.map { it.id }, shown)
        if (case.size != null) assertEquals(case.size, mix.size, shown)
        if (case.songs == null && case.size != 0) assertTrue(mix.isNotEmpty(), "no songs")
        assertTrue(mix.all(case.fits), shown)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("locales")
    fun `every suggested moment is a mood the engine knows`(locale: String) {
        val xml = resource(locale)
        val expected = mapOf(
            MixMoment.MORNING to setOf(MoodProfile.HAPPY, MoodProfile.WORKOUT),
            MixMoment.STUDY to setOf(MoodProfile.CHILL),
            MixMoment.WORKOUT to setOf(MoodProfile.WORKOUT),
            MixMoment.FEEL_GOOD to setOf(MoodProfile.HAPPY),
            MixMoment.CHILL_EVENING to setOf(MoodProfile.CHILL),
            MixMoment.LATE_NIGHT to setOf(MoodProfile.CHILL),
            MixMoment.PARTY to setOf(MoodProfile.HAPPY),
        )
        for (moment in MixMoment.entries) {
            val label = string(xml, "mix_moment_" + moment.name.lowercase())
            val moods = parse(label).requiredMoods
            assertTrue(moods.isNotEmpty() && expected.getValue(moment).containsAll(moods), "\"$label\" is read as $moods")
            assertTrue(mix(label).isNotEmpty(), "\"$label\" finds no songs")
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("locales")
    fun `every suggested decade covers its ten years`(locale: String) {
        val xml = resource(locale)
        val format = string(xml, "mix_suggest_decade_genre")
        val decades = Regex("""<string-array name="mix_decades"[^>]*>(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)!!.groupValues[1].let { Regex("<item>([^<]+)</item>").findAll(it) }
            .map { unescape(it.groupValues[1]) }.toList()
        assertEquals(8, decades.size)
        decades.forEachIndexed { i, decade ->
            val label = format.replace("%1\$s", decade).replace("%2\$s", "Rock")
            val first = 1950 + i * 10
            val parsed = parse(label)
            assertEquals(listOf(first..first + 9), parsed.yearRanges, "\"$label\"")
            assertTrue(parsed.requiredGenres.isNotEmpty(), "\"$label\" names no genre")
        }
        val nineties = mix(format.replace("%1\$s", decades[4]).replace("%2\$s", "Rock"))
        assertTrue(nineties.isNotEmpty() && nineties.all { isRock(it) && it.year in 1990..1999 }, nineties.joinToString { "${it.year}" })
    }

    @Test
    fun `years are read with the words around them`() {
        val expected = mapOf(
            "2000" to listOf(2000..2000),
            "30s" to listOf(1930..1939),
            "00s" to listOf(2000..2009),
            "80s and 90s" to listOf(1980..1989, 1990..1999),
            "años 80 y 90" to listOf(1980..1989, 1990..1999),
            "2000'ler" to listOf(2000..2009),
            "1990 to 2000" to listOf(1990..2000),
            "1990-2000" to listOf(1990..2000),
            "between 1980 and 1985" to listOf(1980..1985),
            "entre 1980 y 1985" to listOf(1980..1985),
            "desde 1990 hasta 2000" to listOf(1990..2000),
            "from the 80s to the 90s" to listOf(1980..1999),
            "before 1990" to listOf(1..1989),
            "antes de 1990" to listOf(1..1989),
            "1990 öncesi" to listOf(1..1989),
            "1990'dan önce" to listOf(1..1989),
            "1990年以前" to listOf(1..1989),
            "1990년 이전" to listOf(1..1989),
            "after 2000" to listOf(2001..Int.MAX_VALUE),
            "since the 90s" to listOf(1990..Int.MAX_VALUE),
            "after 1980 and before 1990" to listOf(1981..1989),
        )
        for ((request, ranges) in expected) assertEquals(ranges, parse(request).yearRanges, request)
    }

    @Test
    fun `names that look like other words stay names`() {
        val songs = listOf(song("a", "The 1975", "Pop"), song("b", "Nothing But Thieves", "Rock"), song("c", "50 Cent", "Rap"))
        val index = LibraryIndex.build(songs)
        val year = PlaylistIntentEngine.parse("songs by The 1975", index)
        assertEquals(setOf("the 1975"), year.requiredArtists)
        assertTrue(year.yearRanges.isEmpty())
        val cue = PlaylistIntentEngine.parse("Nothing But Thieves", index)
        assertEquals(setOf("nothing but thieves"), cue.requiredArtists)
        assertFalse(cue.strictSelection)
        val number = PlaylistIntentEngine.parse("50 Cent songs", index)
        assertEquals(setOf("50 cent"), number.requiredArtists)
        assertNull(number.requestedLength)
    }

    @Test
    fun `the composer's length wins over one in the text`() {
        assertEquals(15, mix(SmartMixRequest.prompt("30 songs", selectedLength = 15), count = 15).size)
    }

    @Test
    fun `a tag of the library is matched before the mood in it`() {
        val songs = (1..5).flatMap { listOf(song("soft$it", "Act $it", "Soft Rock"), song("rock$it", "Band $it", "Rock")) }
        val ids = PlaylistIntentEngine.generate("soft rock", 25, 25, LibraryIndex.build(songs), emptyMap(), Random(1))
        assertEquals((1..5).map { "soft$it" }.toSet(), ids.toSet())
    }

    @Test
    fun `the reason names the requested guest, not the main artist`() {
        val collaboration = library.single { it.artists.isNotEmpty() }
        val index = LibraryIndex.build(library)
        val reasons = MixReasons.forSmartMix(
            index.songs.single { it.song.id == collaboration.id }, PlaylistIntentEngine.parse("Jay-Z", index),
            playCount = 0, bpm = null, similarArtistName = null,
        )
        assertEquals(MixReason.RequestedArtist("Jay-Z"), reasons.first())
    }

    companion object {
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS

        private fun song(id: String, artist: String, genre: String, year: Int = 1995, title: String = "Opus $id") =
            Song.emptySong().copy(id = id, title = title, artist = artist, genre = genre, album = "Disc $id", year = year, duration = 200_000)

        /** Every song gets its own date added; plays and likes are spread over all artists. */
        private val library: List<Song> = buildList {
            fun act(artist: String, genre: String, songs: Int, year: (Int) -> Int) = repeat(songs) { i ->
                add(song("${size + 1}", artist, genre, year(i)))
            }
            fun hit(title: String, artist: String, genre: String, year: Int) {
                add(song("${size + 1}", artist, genre, year, title))
            }
            act("Queen", "Rock", 12) { 1975 + it }
            act("AC/DC", "Rock", 8) { 1980 + it }
            act("Guns N' Roses", "Hard Rock", 8) { 1987 + it % 5 }
            act("Radiohead", "Alternative Rock", 8) { 1993 + it }
            hit("House of the Rising Sun", "The Animals", "Rock", 1964)
            act("Metallica", "Metal", 8) { 1983 + it }
            act("Linkin Park", "Nu Metal", 8) { 2000 + it }
            add(
                song("${size + 1}", "Linkin Park", "Nu Metal", 2004)
                    .copy(artists = listOf(ArtistRef(1, "Linkin Park", isPrimary = true), ArtistRef(2, "Jay-Z")))
            )
            act("Drake", "Hip-Hop/Rap", 10) { 2010 + it }
            act("Jay-Z", "Hip-Hop/Rap", 8) { 1996 + it }
            act("Future", "Trap", 6) { 2014 + it }
            hit("Trapped", "2Pac", "Hip-Hop/Rap", 1991)
            act("Adele", "Pop", 8) { 2008 + it }
            act("Dua Lipa", "Pop", 8) { 2017 + it % 4 }
            act("P!nk", "Pop", 6) { 2001 + it }
            hit("Everything", "Michael Bublé", "Pop", 2007)
            hit("Never Gonna Give You Up", "Rick Astley", "Pop", 1987)
            act("Brian Eno", "Ambient", 10) { 1978 + it }
            act("Ludovico Einaudi", "Classical", 8) { 1996 + it }
            act("Max Richter", "Classical", 6) { 2002 + it }
            act("Miles Davis", "Jazz", 8) { 1957 + it }
            act("Daft Punk", "House", 8) { 1997 + it }
            act("Avicii", "Dance", 6) { 2011 + it }
            act("周杰伦", "华语流行", 6) { 2000 + it }
            act("孙燕姿", "华语流行", 6) { 2000 + it }
            act("五月天", "摇滚", 6) { 2001 + it }
            act("아이유", "발라드", 6) { 2010 + it }
        }.mapIndexed { i, song -> song.copy(dateAdded = (i + 1) * DAY_MS, isFavorite = i % 9 == 4) }

        private val engagements: Map<String, SongEngagementStats> = buildMap {
            library.forEachIndexed { i, song ->
                val plays = if (i % 5 == 0) 500 - i else 0
                if (plays > 0) put(song.id, SongEngagementStats(plays, plays * 180_000L, 1_000 * DAY_MS - i * HOUR_MS))
            }
        }
        private val byId = library.associateBy { it.id }
        private val index = LibraryIndex.build(library)
        private val concepts = sequenceOf("src/main/assets/nlp/concepts.txt", "app/src/main/assets/nlp/concepts.txt")
            .map(::File).first { it.isFile }.bufferedReader().use { ConceptTable.parse(it.lineSequence()) }

        private fun mix(request: String, count: Int = 25): List<Song> = PlaylistIntentEngine.generate(
            request, count, count, index, engagements, Random(3), concepts = concepts,
        ).map(byId::getValue)

        private fun parse(request: String) = PlaylistIntentEngine.parse(request, index, concepts)

        private fun isRock(song: Song) = "Rock" in song.genre.orEmpty()
        private fun isPop(song: Song) = song.genre == "Pop"
        private fun isHipHop(song: Song) = song.genre == "Hip-Hop/Rap"
        private fun isGuitar(song: Song) = isRock(song) || "Metal" in song.genre.orEmpty()
        private fun isCalm(song: Song) = song.genre in setOf("Ambient", "Classical", "Jazz")
        private fun plays(song: Song) = engagements[song.id]?.playCount ?: 0
        private fun isBy(artist: String): (Song) -> Boolean =
            { song -> song.artist == artist || song.artists.any { it.name == artist } }
        private fun notBy(artist: String): (Song) -> Boolean = { !isBy(artist)(it) }

        private val newestFirst = library.sortedByDescending { it.dateAdded }
        private val mostPlayedFirst = library.filter { plays(it) > 0 }.sortedByDescending(::plays)
        private val lastPlayedFirst = library.filter { plays(it) > 0 }
            .sortedByDescending { engagements.getValue(it.id).lastPlayedTimestamp }

        private fun named(title: String) = library.filter { it.title == title }

        @JvmStatic
        fun requests(): List<Case> = listOf(
            // Artists and genres
            Case("Queen", size = 12, fits = isBy("Queen")),
            Case("only Queen please", size = 12, fits = isBy("Queen")),
            Case("rock", fits = ::isRock),
            Case("Jay-Z", size = 9, fits = isBy("Jay-Z")),
            Case("MissingArtist songs", size = 0),
            Case("only MissingArtist for a workout", size = 0),

            // Requests made of filler
            Case("all songs", size = 25),
            Case("everything except Drake", size = 25, fits = notBy("Drake")),

            // Exclusions
            Case("rock without Queen or AC/DC", fits = { isRock(it) && notBy("Queen")(it) && notBy("AC/DC")(it) }),
            Case("don't play Drake", size = 25, fits = notBy("Drake")),
            Case("I don't want to hear Drake", size = 25, fits = notBy("Drake")),
            Case("never play Drake", size = 25, fits = notBy("Drake")),
            Case("never played Drake", size = 8, fits = { isBy("Drake")(it) && plays(it) == 0 }),
            Case("no songs by Drake", size = 25, fits = notBy("Drake")),
            Case("anything but rock", size = 25, fits = { !isRock(it) }),
            Case("nothing but rock", fits = ::isRock),
            Case("no rap, only rock", fits = ::isRock),
            Case("only rock, no rap", fits = ::isRock),
            Case("not too heavy rock", fits = ::isRock),
            Case("Queen ve AC/DC hariç rock", fits = { isRock(it) && notBy("Queen")(it) && notBy("AC/DC")(it) }),
            Case("no chill songs", size = 25, fits = { !isCalm(it) }),
            Case("not for sleep", size = 25, fits = { !isCalm(it) }),
            Case("no dance", size = 25, fits = { it.genre != "Dance" }),

            // Similar music
            Case("songs like AC/DC", fits = { isGuitar(it) && notBy("AC/DC")(it) }),
            Case("songs like Guns N' Roses", fits = { isGuitar(it) && notBy("Guns N' Roses")(it) }),
            Case("something like Jay-Z", fits = notBy("Jay-Z")),
            Case("something like Einaudi", size = 6, fits = isBy("Max Richter")),
            Case("AC/DC gibi şarkılar", fits = { isGuitar(it) && notBy("AC/DC")(it) }),
            Case("像周杰伦的歌", size = 6, fits = isBy("孙燕姿")),

            // Listening habits
            Case("songs I liked", fits = { it.isFavorite }),
            Case("songs I like", fits = { it.isFavorite }),
            Case("most played", songs = mostPlayedFirst.take(25)),
            Case("en çok dinlenenler", songs = mostPlayedFirst.take(25)),
            Case("recently played", songs = lastPlayedFirst.take(25)),
            Case("never played", size = 25, fits = { plays(it) == 0 }),
            Case("songs I've never heard", size = 25, fits = { plays(it) == 0 }),
            Case("recently added", songs = newestFirst.take(25)),
            Case("recently added rock", songs = newestFirst.filter(::isRock).take(25)),

            // Years
            Case("80s and 90s rock", size = 25, fits = { isRock(it) && it.year in 1980..1999 }),
            Case("rock from 1990 to 2000", size = 10, fits = { isRock(it) && it.year in 1990..2000 }),
            Case("rock before 1990", size = 25, fits = { isRock(it) && it.year < 1990 }),
            Case("90's rock", size = 9, fits = { isRock(it) && it.year in 1990..1999 }),

            // Moods, alone and with a genre or artist
            Case("chill", fits = ::isCalm),
            Case("workout", fits = { !isCalm(it) }),
            Case("soft rock", size = 25, fits = ::isRock),
            Case("sad pop", fits = ::isPop),
            Case("chill hip hop", fits = ::isHipHop),
            Case("sad Adele", size = 8, fits = isBy("Adele")),
            Case("dance", fits = { !isCalm(it) }),

            // Titles
            Case("House of the Rising Sun", songs = named("House of the Rising Sun")),
            Case("trapped", songs = named("Trapped")),
            Case("Everything", songs = named("Everything")),
            Case("never gonna give you up", songs = named("Never Gonna Give You Up")),

            // Lengths
            Case("30 songs", size = 30),
            Case("50 rock songs", size = 37, fits = ::isRock),
            Case("half an hour of rock", size = 9, fits = ::isRock),
            Case("1.5 hours of rock", size = 27, fits = ::isRock),

            // Names typed without punctuation, or with a typing mistake
            Case("ACDC", size = 8, fits = isBy("AC/DC")),
            Case("Pink", size = 6, fits = isBy("P!nk")),
            Case("Metalica", size = 8, fits = isBy("Metallica")),
            Case("songs like Metalica", fits = { isGuitar(it) && notBy("Metallica")(it) }),

            // Scripts written without spaces
            Case("周杰伦的歌", size = 6, fits = isBy("周杰伦")),
            Case("听周杰伦", size = 6, fits = isBy("周杰伦")),
            Case("听张三", size = 0),
            Case("不要周杰伦", size = 25, fits = notBy("周杰伦")),
            Case("摇滚音乐", size = 6, fits = isBy("五月天")),
            Case("발라드를 틀어줘", size = 6, fits = isBy("아이유")),
        )

        /** An exclusion, a number of songs and a length of time in every language. */
        @JvmStatic
        fun localizedRequests(): List<Case> =
            exclusions.map { Case(it, fits = { song -> isRock(song) && notBy("Queen")(song) }) } +
                songCounts.map { Case(it, size = 30, fits = ::isRock) } +
                // Every song lasts 200 seconds.
                durations.map { Case(it, size = 36, fits = ::isRock) }

        private val exclusions = listOf(
            "Rock without Queen", "Rock except Queen",
            "Rock sin Queen", "Rock excepto Queen",
            "Rock ohne Queen", "Rock außer Queen",
            "Rock sans Queen", "Rock sauf Queen",
            "Rock senza Queen", "Rock tranne Queen",
            "Rock sem Queen", "Rock exceto Queen",
            "Rock без Queen", "Rock кроме Queen",
            "Rock bez Queen", "Rock kromě Queen", "Rock okrem Queen",
            "Rock uten Queen", "Rock unntatt Queen",
            "Rock tanpa Queen", "Rock kecuali Queen",
            "Queen olmadan rock", "Queen hariç rock",
            "Rock không có Queen", "Rock trừ Queen",
            "Queen 빼고 Rock", "Queen 말고 Rock",
            "Rock 不要Queen", "除了Queen以外的Rock",
            "Rock بدون Queen", "Rock ما عدا Queen",
        )

        private val songCounts = listOf(
            "30 rock songs", "30 canciones de rock", "30 Rock-Songs", "30 Lieder Rock", "30 chansons rock",
            "30 canzoni rock", "30 músicas de rock", "30 песен Rock", "30 písní Rock", "30 piesní Rock",
            "30 rock-låter", "30 lagu rock", "30 rock şarkısı", "30 bài hát rock", "Rock 30곡", "30首Rock歌曲", "30 أغنية Rock",
        )

        private val durations = listOf(
            "2 hours of rock", "dos horas de rock", "zwei Stunden Rock", "deux heures de rock", "due ore di rock",
            "duas horas de rock", "2 часа Rock", "dvě hodiny Rock", "dve hodiny Rock", "to timer rock", "2 jam rock",
            "iki saat rock", "2 tiếng rock", "Rock 두 시간", "两小时Rock", "ساعتين Rock",
        )

        @JvmStatic
        fun locales(): List<String> = listOf(
            "values", "values-ar", "values-cs", "values-de", "values-es", "values-fr", "values-in", "values-it", "values-ko",
            "values-nb", "values-pt-rBR", "values-ru", "values-sk", "values-tr", "values-vi", "values-zh-rCN",
        )

        private fun resource(locale: String): String = sequenceOf(
            File("src/main/res/$locale/strings_smart_mix.xml"),
            File("app/src/main/res/$locale/strings_smart_mix.xml"),
        ).first { it.isFile }.readText()

        private fun string(xml: String, name: String) =
            unescape(Regex("""<string name="$name"[^>]*>([^<]+)</string>""").find(xml)!!.groupValues[1])

        private fun unescape(text: String) = text.trim().replace("\\'", "'")
    }
}
