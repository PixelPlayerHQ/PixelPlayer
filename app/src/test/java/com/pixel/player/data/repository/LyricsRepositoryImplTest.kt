package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import com.pixel.player.utils.LyricsUtils
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LyricsRepositoryImplTest {

    // Matching what LRCLIB returns

    @Test
    fun fetchFromRemote_whenExternalLyricsDisabled_doesNotCallLrcLib() = runTest {
        val dao = FakeLyricsDao()
        val lrcLib = FakeLrcLib { listOf(lrcLibRecord("Remote Track", "Remote Artist")) }
        val repository = lyricsRepository(dao, lrcLib, lyricsPreferences(externalLyricsEnabled = false))

        val result = repository.fetchFromRemote(lyricsSong("105", "Remote Track", "Remote Artist"), replaced = null)

        assertThat(result.isFailure).isTrue()
        assertThat(lrcLib.queries).isEmpty()
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun searchRemote_whenARequestFails_doesNotClaimThereAreNoLyrics() = runTest {
        val lrcLib = FakeLrcLib { query ->
            if (query.artist == null) emptyList() else throw IllegalStateException("Not the answer of LRCLIB")
        }

        val result = lyricsRepository(lrcLib = lrcLib).searchRemote(lyricsSong("105", "Remote Track", "Remote Artist"))

        assertThat(result.exceptionOrNull()).isInstanceOf(LyricsException::class.java)
    }

    @Test
    fun fetchFromRemote_rejectsDurationOnlySearchMatch() = runTest {
        val dao = FakeLyricsDao()
        val repository = lyricsRepository(
            dao,
            FakeLrcLib { listOf(lrcLibRecord("Completely Different Song", "Different Artist")) }
        )

        val result = repository.fetchFromRemote(lyricsSong("101", "Actual Song", "Actual Artist"), replaced = null)

        assertThat(result.exceptionOrNull()).isInstanceOf(NoLyricsFoundException::class.java)
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun fetchFromRemote_rejectsOriginalLyricsForRemix() = runTest {
        val dao = FakeLyricsDao()
        val repository = lyricsRepository(
            dao,
            FakeLrcLib { listOf(lrcLibRecord("Midnight City", "M83", duration = 242.0)) }
        )
        val song = lyricsSong(
            id = "102",
            title = "Midnight City (Remix)",
            artist = "M83",
            path = "/music/Midnight City (Remix).mp3",
            duration = 242_000L
        )

        assertThat(repository.fetchFromRemote(song, replaced = null).isFailure).isTrue()
        assertThat(repository.lyricsFor(song)).isNull()
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun fetchFromRemote_acceptsMatchingRemixVariant() = runTest {
        val dao = FakeLyricsDao()
        val repository = lyricsRepository(
            dao,
            FakeLrcLib { listOf(lrcLibRecord("Midnight City (Eric Prydz Remix)", "M83", duration = 242.0)) }
        )
        val song = lyricsSong(
            id = "103",
            title = "Midnight City (Eric Prydz Remix)",
            artist = "M83",
            path = "/music/Midnight City (Eric Prydz Remix).mp3",
            duration = 242_000L
        )

        val (lyrics, _) = repository.fetchFromRemote(song, replaced = null).getOrThrow()

        assertThat(lyrics.areFromRemote).isTrue()
        assertThat(dao.rows[103L]?.source).isEqualTo(LyricsOrigin.PICKED)
    }

    @Test
    fun fetchFromRemote_acceptsRomanizedTitleMatchForNonLatinSong() = runTest {
        val repository = lyricsRepository(
            lrcLib = FakeLrcLib { listOf(lrcLibRecord("Nabi", "IU", duration = 200.0)) }
        )

        val result = repository.fetchFromRemote(lyricsSong("107", "나비", "IU", duration = 200_000L), replaced = null)

        assertThat(result.isSuccess).isTrue()
    }

    @Test
    fun fetchFromRemote_prefersLrclibWordSyncedLyricsfile() = runTest {
        val dao = FakeLyricsDao()
        val wordSynced = lrcLibRecord(
            "Word Song",
            "Word Artist",
            lyricsfile = """
                version: '1.0'
                lines:
                  - text: 'Hello world'
                    start_ms: 1000
                    end_ms: 3000
                    words:
                      - text: 'Hello '
                        start_ms: 1000
                        end_ms: 1800
                      - text: 'world'
                        start_ms: 1800
                        end_ms: 3000
            """.trimIndent(),
        )
        val repository = lyricsRepository(dao, FakeLrcLib { listOf(wordSynced) })

        val (lyrics, rawLyrics) = repository
            .fetchFromRemote(lyricsSong("106", "Word Song", "Word Artist"), replaced = null)
            .getOrThrow()

        assertThat(lyrics.synced!!.single().words!!.map { it.time }).containsExactly(1000, 1800).inOrder()
        assertThat(rawLyrics).contains("<00:01.00>Hello ")
        val saved = dao.rows.getValue(106L)
        assertThat(saved.content).isEqualTo(rawLyrics)
        assertThat(saved.isSynced).isTrue()
    }

    @Test
    fun fetchFromRemote_doesNotTreatArtistNameInFilePathAsVariant() = runTest {
        val repository = lyricsRepository(
            lrcLib = FakeLrcLib { listOf(lrcLibRecord("Black Magic", "Little Mix", duration = 211.0)) }
        )
        val song = lyricsSong(
            id = "104",
            title = "Black Magic",
            artist = "Little Mix",
            path = "/music/Little Mix - Black Magic.mp3",
            duration = 211_000L
        )

        assertThat(repository.fetchFromRemote(song, replaced = null).isSuccess).isTrue()
    }

    @Test
    fun aQuickAnswerFullOfOtherArtistsDoesNotEndTheSearch() = runTest {
        // LRCLIB answers a title-only search first, and for a common title without the right artist.
        val lrcLib = FakeLrcLib { query ->
            if (query.title != null && query.artist != null) {
                delay(100)
                listOf(lrcLibRecord("Stay", "Rihanna"))
            } else {
                listOf(lrcLibRecord("Stay", "Zedd"), lrcLibRecord("Stay", "Hurts"))
            }
        }
        val song = lyricsSong("201", "Stay", "Rihanna")

        val searched = lyricsRepository(lrcLib = lrcLib).searchRemote(song).getOrThrow().second
        val automatic = lyricsRepository(lrcLib = lrcLib).lyricsFor(song)

        assertThat(searched.map { it.record.artistName }).containsExactly("Rihanna")
        assertThat(automatic).isNotNull()
    }

    /** Whether a record titled [recordTitle] is taken for the song [title] by the same artist. */
    private suspend fun isMatch(title: String, recordTitle: String): Boolean =
        lyricsRepository(lrcLib = FakeLrcLib { listOf(lrcLibRecord(recordTitle, "Queen")) })
            .lyricsFor(lyricsSong("202", title, "Queen")) != null

    @Test
    fun qualifiersThatOnlyNameAReleaseDoNotStandInTheWay() = runTest {
        val releases = listOf(
            "Imagine (Remastered 2010)",
            "Imagine - 2010 Remaster",
            "Imagine (Digitally Remastered)",
            "Imagine (Deluxe Edition)",
            "Imagine (Album Version)",
            "Imagine [Official Music Video]",
            "Imagine (Bonus Track)"
        )
        for (title in releases) {
            assertThat(listOf(title, isMatch(title, "Imagine"), isMatch("Imagine", title)))
                .isEqualTo(listOf(title, true, true))
        }
        assertThat(isMatch("Love Story (Acoustic Version)", "Love Story (Acoustic)")).isTrue()
    }

    @Test
    fun qualifiersThatNameAnotherRecordingStayStrict() = runTest {
        val recordings = mapOf(
            "Roxanne (Live)" to "Roxanne",
            "Roxanne (Live) [2003 Remaster]" to "Roxanne",
            "Roxanne (Radio Edit)" to "Roxanne",
            "Roxanne (Acoustic Version)" to "Roxanne",
            "Roxanne (Extended Version)" to "Roxanne",
            "Roxanne (Slowed)" to "Roxanne",
            "Roxanne (Taylor's Version)" to "Roxanne",
            "Love Story (Live) (Taylor's Version)" to "Love Story (Live)",
            "Love Story (Live)" to "Love Story (Live) (Taylor's Version)"
        )
        for ((title, recordTitle) in recordings) {
            assertThat(title to isMatch(title, recordTitle)).isEqualTo(title to false)
        }
    }

    @Test
    fun aLiveRecordingListedDifferentlyIsFoundByTheShortTitle() = runTest {
        val lrcLib = FakeLrcLib { query ->
            if (query.title == "Roxanne") listOf(lrcLibRecord("Roxanne - Live", "The Police")) else emptyList()
        }

        assertThat(lyricsRepository(lrcLib = lrcLib).lyricsFor(lyricsSong("204", "Roxanne (Live)", "The Police"))).isNotNull()
    }

    @Test
    fun aFileWithoutAnArtistTagIsReadAsArtistAndSongInEitherOrder() = runTest {
        for (title in listOf("Linkin Park - Numb", "Numb - Linkin Park", "01. Linkin Park - Numb")) {
            val lrcLib = FakeLrcLib { listOf(lrcLibRecord("Numb", "Linkin Park")) }

            val lyrics = lyricsRepository(lrcLib = lrcLib).lyricsFor(lyricsSong("205", title, "<unknown>"))

            assertThat(title to (lyrics != null)).isEqualTo(title to true)
            assertThat(lrcLib.queries.none { "<unknown>" in listOfNotNull(it.text, it.artist) }).isTrue()
        }
    }

    @Test
    fun aFileWithoutAnArtistTagDoesNotGetLyricsOfAnotherSong() = runTest {
        val answers = mapOf(
            // LRCLIB lists many uploads titled "Artist - Song" or after the artist alone.
            "Linkin Park - Numb HD" to listOf(
                lrcLibRecord("Linkin Park", "Linkin Park"),
                lrcLibRecord("Linkin Park - In The End", "Linkin Park"),
                lrcLibRecord("In The End", "Linkin Park")
            ),
            // A version or guest after the song does not turn the artist into a title.
            "Linkin Park - Numb Live" to listOf(lrcLibRecord("Linkin Park", "Someone")),
            "Eminem - Stan feat. Dido" to listOf(lrcLibRecord("Eminem", "Someone"))
        )
        for ((title, records) in answers) {
            val lyrics = lyricsRepository(lrcLib = FakeLrcLib { records }).lyricsFor(lyricsSong("206", title, "<unknown>"))

            assertThat(title to lyrics).isEqualTo(title to null)
        }
    }

    @Test
    fun aFileWithoutAnArtistTagMayNameAGuestOrAVersionInItsTitle() = runTest {
        val cases = listOf(
            Triple("Eminem - Stan (feat. Dido)", "Stan (feat. Dido)", "Eminem"),
            Triple("Bohemian Rhapsody - Remastered 2011", "Bohemian Rhapsody", "Queen"),
            Triple("Numb - Live (2003)", "Numb (Live)", "Linkin Park"),
            Triple("Lightning Crashes - Live", "Lightning Crashes", "Live"),
            Triple("Rammstein - Radio", "Radio", "Rammstein")
        )
        for ((title, recordTitle, recordArtist) in cases) {
            val record = lrcLibRecord(recordTitle, recordArtist)
            // LRCLIB lists a record only when it has every word asked for.
            val lrcLib = FakeLrcLib { query ->
                listOf(record).filter {
                    words(query.text.orEmpty()).all { it in words("$recordTitle $recordArtist") } &&
                        words(query.title.orEmpty()).all { it in words(recordTitle) } &&
                        words(query.artist.orEmpty()).all { it in words(recordArtist) }
                }
            }
            // The library sync credits the guest next to the missing artist.
            val song = lyricsSong("208", title, "<unknown>").copy(
                artists = listOf(ArtistRef(1L, "<unknown>", isPrimary = true)) +
                    if ("Dido" in title) listOf(ArtistRef(2L, "Dido")) else emptyList()
            )
            val repository = lyricsRepository(lrcLib = lrcLib)

            assertThat(title to (repository.lyricsFor(song) != null)).isEqualTo(title to true)
            assertThat(title to repository.searchRemote(song).getOrNull()?.second?.size).isEqualTo(title to 1)
        }
    }

    private fun words(text: String) = text.lowercase().split(Regex("""\W+""")).filter { it.isNotEmpty() }.toSet()

    // Lyrics damaged into U+FFFD: builds before 0.3.0-alpha.19 could save Vietnamese lyrics that way.

    @Test
    fun damagedTagLyricsGiveWayToACleanLrcFile() = runTest {
        val musicDir = Files.createTempDirectory("pixelplayer-music").toFile()
        File(musicDir, "Mua Thu.lrc").writeText("[00:01.00]Anh vẫn nhớ thân em")
        val song = lyricsSong("132", "Mùa Thu", "Sài Gòn Echo", path = File(musicDir, "Mua Thu.flac").path)
        val repository = lyricsRepository(tagFields = mapOf("LYRICS" to arrayOf("[00:01.00]Anh v�n nh? th�n em")))

        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("Anh vẫn nhớ thân em")
    }

    @Test
    fun aCueTrackTakesItsOwnFileAndNeverTheLyricsOfTheWholeAlbum() = runTest {
        val musicDir = Files.createTempDirectory("pixelplayer-cue").toFile()
        File(musicDir, "Album.lrc").writeText("[00:01.00]Every song in a row")
        File(musicDir, "02 - Who_.lrc").writeText("[00:01.00]Only the second song")
        val repository = lyricsRepository(
            isOnline = false,
            tagFields = mapOf("LYRICS" to arrayOf("[00:01.00]Every song in a row, in the tag"))
        )
        fun track(number: Int, title: String) =
            lyricsSong("${1_000 + number}", title, "Band", path = File(musicDir, "Album.flac").path)
                .copy(trackNumber = number, cueStartMs = number * 180_000L, cueEndMs = (number + 1) * 180_000L)

        assertThat(repository.lyricsFor(track(1, "First")).firstLine()).isNull()
        assertThat(repository.lyricsFor(track(2, "Who?")).firstLine()).isEqualTo("Only the second song")
    }

    @Test
    fun damagedLyricsTheUserChoseAreNeverSearchedForOnline() = runTest {
        val dao = FakeLyricsDao()
        dao.rows[133L] = LyricsEntity(133L, "[00:01.00]Anh v�n nh� em", isSynced = true, source = LyricsOrigin.MANUAL)
        val lrcLib = FakeLrcLib { listOf(lrcLibRecord("Mùa Thu", "Sài Gòn Echo")) }
        val song = lyricsSong("133", "Mùa Thu", "Sài Gòn Echo")

        val withoutCleanCopy = lyricsRepository(dao, lrcLib).lyricsFor(song, LyricsSourcePreference.API_FIRST)
        val withCleanTag = lyricsRepository(
            dao, lrcLib, tagFields = mapOf("LYRICS" to arrayOf("[00:01.00]Anh vẫn nhớ em"))
        ).lyricsFor(song, LyricsSourcePreference.API_FIRST)

        assertThat(withoutCleanCopy.firstLine()).isEqualTo("Anh v�n nh� em")
        assertThat(withCleanTag.firstLine()).isEqualTo("Anh vẫn nhớ em")
        assertThat(lrcLib.queries).isEmpty()
        assertThat(dao.rows.getValue(133L).source).isEqualTo(LyricsOrigin.MANUAL)
    }

    @Test
    fun aLrcFileWithDamagedBackingVocalsIsNotTakenAsTheCleanCopy() = runTest {
        val musicDir = Files.createTempDirectory("pixelplayer-music").toFile()
        File(musicDir, "Mua Thu.lrc").writeText("[00:01.00]Anh vẫn nhớ thân em\n[bg:(th�n em)]")
        val song = lyricsSong("134", "Mùa Thu", "Sài Gòn Echo", path = File(musicDir, "Mua Thu.flac").path)
        val repository = lyricsRepository(tagFields = mapOf("LYRICS" to arrayOf("[00:01.00]Anh v�n nh� th�n em")))

        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("Anh v�n nh� th�n em")
    }

    @Test
    fun containsReplacementCharacter_findsDamageInBackingVocalsUnderACleanLine() {
        val timedBacking = LyricsUtils.parseLyrics(
            "[00:01.00]<00:01.00>Anh <00:01.40>vẫn <00:01.80>nhớ\n[bg:<00:02.20>(v�n <00:02.60>nh�)]"
        )
        val untimedBacking = LyricsUtils.parseLyrics("[00:01.00]Anh vẫn nhớ\n[bg:(v�n nh�)]")

        assertThat(timedBacking.plain!!.single()).doesNotContain("�")
        assertThat(timedBacking.containsReplacementCharacter()).isTrue()
        assertThat(untimedBacking.containsReplacementCharacter()).isTrue()
    }

    @Test
    fun containsReplacementCharacter_findsDamageInTimedWordsAndTranslations() {
        val damagedWord = Lyrics(
            synced = listOf(
                SyncedLine(
                    time = 1_000,
                    line = "Anh vẫn nhớ",
                    words = listOf(SyncedWord(1_000, "Anh "), SyncedWord(1_400, "v�n"))
                )
            )
        )
        val damagedTranslation = LyricsUtils.parseLyrics("[00:01.00]Anh vẫn nhớ\n[00:01.00]I still rem�mber")

        assertThat(damagedWord.containsReplacementCharacter()).isTrue()
        assertThat(damagedTranslation.containsReplacementCharacter()).isTrue()
    }

    @Test
    fun containsReplacementCharacter_acceptsCleanLyricsWithBackingVocals() {
        val lyrics = LyricsUtils.parseLyrics(
            "[00:01.00]v1:<00:01.00>Anh <00:01.40>vẫn <00:01.80>nhớ\n[bg:<00:02.20>(vẫn <00:02.60>nhớ)]"
        )

        assertThat(lyrics.containsReplacementCharacter()).isFalse()
    }
}
