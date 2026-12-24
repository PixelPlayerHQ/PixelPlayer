package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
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

        val result = repository.fetchFromRemote(lyricsSong("105", "Remote Track", "Remote Artist"))

        assertThat(result.isFailure).isTrue()
        assertThat(lrcLib.queries).isEmpty()
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun searchRemote_withoutANetwork_failsWithoutARequest() = runTest {
        val lrcLib = FakeLrcLib { listOf(lrcLibRecord("Remote Track", "Remote Artist")) }

        val result = lyricsRepository(lrcLib = lrcLib, isOnline = false)
            .searchRemote(lyricsSong("105", "Remote Track", "Remote Artist"))

        assertThat(result.exceptionOrNull()).isInstanceOf(LyricsException::class.java)
        assertThat(lrcLib.queries).isEmpty()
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

        val result = repository.fetchFromRemote(lyricsSong("101", "Actual Song", "Actual Artist"))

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

        assertThat(repository.fetchFromRemote(song).isFailure).isTrue()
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

        val (lyrics, _) = repository.fetchFromRemote(song).getOrThrow()

        assertThat(lyrics.areFromRemote).isTrue()
        assertThat(dao.rows[103L]?.source).isEqualTo(LyricsOrigin.PICKED)
    }

    @Test
    fun fetchFromRemote_acceptsRomanizedTitleMatchForNonLatinSong() = runTest {
        val repository = lyricsRepository(
            lrcLib = FakeLrcLib { listOf(lrcLibRecord("Nabi", "IU", duration = 200.0)) }
        )

        val result = repository.fetchFromRemote(lyricsSong("107", "나비", "IU", duration = 200_000L))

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

        val (lyrics, rawLyrics) = repository.fetchFromRemote(lyricsSong("106", "Word Song", "Word Artist")).getOrThrow()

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

        assertThat(repository.fetchFromRemote(song).isSuccess).isTrue()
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
            val fromPlainTitle = lyricsRepository(lrcLib = FakeLrcLib { listOf(lrcLibRecord("Imagine", "John Lennon")) })
                .lyricsFor(lyricsSong("202", title, "John Lennon"))
            val fromReleaseTitle = lyricsRepository(lrcLib = FakeLrcLib { listOf(lrcLibRecord(title, "John Lennon")) })
                .lyricsFor(lyricsSong("202", "Imagine", "John Lennon"))

            assertThat(listOf(title, fromPlainTitle != null, fromReleaseTitle != null))
                .isEqualTo(listOf(title, true, true))
        }
    }

    @Test
    fun qualifiersThatNameAnotherRecordingStayStrict() = runTest {
        val recordings = listOf(
            "Roxanne (Live)",
            "Roxanne (Live) [2003 Remaster]",
            "Roxanne (Radio Edit)",
            "Roxanne (Acoustic Version)",
            "Roxanne (Extended Version)",
            "Roxanne (Slowed)",
            "Roxanne (Taylor's Version)"
        )
        for (title in recordings) {
            val lyrics = lyricsRepository(lrcLib = FakeLrcLib { listOf(lrcLibRecord("Roxanne", "The Police")) })
                .lyricsFor(lyricsSong("203", title, "The Police"))

            assertThat(title to lyrics).isEqualTo(title to null)
        }
    }

    @Test
    fun aLiveRecordingIsAskedForByNameAndTheShortTitleOnlyWhenThatFails() = runTest {
        val song = lyricsSong("204", "Roxanne (Live)", "The Police")
        val known = FakeLrcLib { listOf(lrcLibRecord("Roxanne (Live)", "The Police")) }
        val listedDifferently = FakeLrcLib { query ->
            if (query.title == "Roxanne") listOf(lrcLibRecord("Roxanne - Live", "The Police")) else emptyList()
        }

        assertThat(lyricsRepository(lrcLib = known).lyricsFor(song)).isNotNull()
        assertThat(known.queries.map { it.title }).containsExactly("Roxanne (Live)")

        assertThat(lyricsRepository(lrcLib = listedDifferently).lyricsFor(song)).isNotNull()
        assertThat(listedDifferently.queries.first().title).isEqualTo("Roxanne (Live)")
    }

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
