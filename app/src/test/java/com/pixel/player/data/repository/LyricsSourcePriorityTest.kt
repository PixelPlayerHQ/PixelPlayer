package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.rejects
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.LyricsSourcePreference.API_FIRST
import com.pixel.player.data.model.LyricsSourcePreference.EMBEDDED_FIRST
import com.pixel.player.data.model.LyricsSourcePreference.LOCAL_FIRST
import com.pixel.player.data.model.OfflineLyrics
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response

/** Which lyrics a song shows when it has several, and what an automatic source may overwrite. */
class LyricsSourcePriorityTest {

    private enum class Source(val line: String) {
        ONLINE("Online line"),
        EMBEDDED("Embedded line"),
        LRC("Lrc line")
    }

    private val orders = mapOf(
        API_FIRST to listOf(Source.ONLINE, Source.EMBEDDED, Source.LRC),
        EMBEDDED_FIRST to listOf(Source.EMBEDDED, Source.LRC, Source.ONLINE),
        LOCAL_FIRST to listOf(Source.LRC, Source.EMBEDDED, Source.ONLINE)
    )

    /** Every combination of sources a song can have, from none to all. */
    private val combinations = (0 until 8).map { bits ->
        Source.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet()
    }

    private inner class SongWith(sources: Set<Source>) {
        val folder: File = Files.createTempDirectory("pixelplayer-priority").toFile()
        val lrcFile = File(folder, "Song.lrc")
        val dao = FakeLyricsDao()
        val lrcLib = FakeLrcLib {
            if (Source.ONLINE in sources) listOf(lrcLibRecord("Song", "Artist", syncedLyrics = timed(Source.ONLINE.line)))
            else emptyList()
        }
        val tagFields: Map<String, Array<String>> =
            if (Source.EMBEDDED in sources) mapOf("LYRICS" to arrayOf(timed(Source.EMBEDDED.line))) else emptyMap()
        val song = lyricsSong(SONG_ID.toString(), "Song", "Artist", path = File(folder, "Song.flac").path)
        val offsets = mutableMapOf<String, Int>()

        init {
            if (Source.LRC in sources) lrcFile.writeText(timed(Source.LRC.line))
        }

        fun repository(
            sourcePreference: LyricsSourcePreference = EMBEDDED_FIRST,
            isOnline: Boolean = true,
            externalLyricsEnabled: Boolean = true
        ) = lyricsRepository(
            dao = dao,
            lrcLib = lrcLib,
            preferences = lyricsPreferences(externalLyricsEnabled, sourcePreference, offsets),
            isOnline = isOnline,
            tagFields = tagFields
        )

        fun save(line: String, origin: String?, fileModifiedAt: Long? = null) {
            dao.rows[SONG_ID] = LyricsEntity(SONG_ID, timed(line), true, origin, fileModifiedAt)
        }

        val savedOrigin: String? get() = dao.rows[SONG_ID]?.source
    }

    @Test
    fun `every order shows the highest ranked source the song has`() = runTest {
        for ((order, ranking) in orders) {
            for (sources in combinations) {
                val setup = SongWith(sources)
                val shown = setup.repository().lyricsFor(setup.song, order).firstLine()

                assertWithMessage("$order with $sources")
                    .that(shown)
                    .isEqualTo(ranking.firstOrNull { it in sources }?.line)
            }
        }
    }

    @Test
    fun `lyrics the user chose win in every order and stay saved`() = runTest {
        // A restored backup can leave the source out.
        for (origin in listOf(LyricsOrigin.PICKED, LyricsOrigin.MANUAL, null)) {
            for (order in orders.keys) {
                for (sources in combinations) {
                    val setup = SongWith(sources).apply { save("Chosen line", origin) }

                    val shown = setup.repository().lyricsFor(setup.song, order).firstLine()
                    setup.repository(order).scanAndAssignLocalLrcFiles(listOf(setup.song)) { _, _ -> }

                    val case = "$origin in $order with $sources"
                    assertWithMessage(case).that(shown).isEqualTo("Chosen line")
                    assertWithMessage(case).that(setup.dao.rows[SONG_ID]?.content).isEqualTo(timed("Chosen line"))
                    assertWithMessage(case).that(setup.lrcLib.queries).isEmpty()
                }
            }
        }
    }

    @Test
    fun `a saved online copy waits for its turn and then needs no request`() = runTest {
        for ((order, ranking) in orders) {
            for (sources in combinations) {
                val setup = SongWith(sources - Source.ONLINE).apply { save(Source.ONLINE.line, LyricsOrigin.REMOTE) }
                val expected = ranking.first { it == Source.ONLINE || it in sources }.line

                val case = "$order with a saved online copy and $sources"
                assertWithMessage(case).that(setup.repository().lyricsFor(setup.song, order).firstLine()).isEqualTo(expected)
                assertWithMessage(case).that(setup.repository(order).currentLyrics(setup.song).firstLine()).isEqualTo(expected)
                assertWithMessage(case).that(setup.lrcLib.queries).isEmpty()
            }
        }
    }

    @Test
    fun `a corrected lrc file shows without a reset`() = runTest {
        val setup = SongWith(setOf(Source.LRC)).apply { save("Old lrc line", LyricsOrigin.LOCAL_FILE, fileModifiedAt = 1L) }
        val repository = setup.repository()

        assertThat(repository.lyricsFor(setup.song).firstLine()).isEqualTo(Source.LRC.line)
        setup.lrcFile.writeText(timed("Corrected line"))
        assertThat(repository.lyricsFor(setup.song).firstLine()).isEqualTo("Corrected line")
    }

    @Test
    fun `lyrics read from a file outlive the file`() = runTest {
        val setup = SongWith(emptySet()).apply { save("Scanned line", LyricsOrigin.LOCAL_FILE, fileModifiedAt = 1L) }

        assertThat(setup.repository().lyricsFor(setup.song).firstLine()).isEqualTo("Scanned line")
    }

    @Test
    fun `lyrics picked during an automatic search are not replaced by its result`() = runTest {
        val dao = FakeLyricsDao()
        lateinit var repository: LyricsRepositoryImpl
        val lrcLib = FakeLrcLib {
            repository.savePickedLyrics(SONG_KEY, timed("Picked line"), replaced = null)
            listOf(lrcLibRecord("Song", "Artist"))
        }
        repository = lyricsRepository(dao, lrcLib)

        val shown = repository.lyricsFor(lyricsSong(SONG_ID.toString(), "Song", "Artist"))

        assertThat(shown.firstLine()).isEqualTo("Picked line")
        assertThat(dao.rows[SONG_ID]?.source).isEqualTo(LyricsOrigin.PICKED)
    }

    @Test
    fun `without a network local lyrics show and nothing is asked or remembered`() = runTest {
        val withFile = SongWith(setOf(Source.LRC))
        val withNothing = SongWith(emptySet())

        assertThat(withFile.repository(isOnline = false).lyricsFor(withFile.song, API_FIRST).firstLine())
            .isEqualTo(Source.LRC.line)
        assertThat(withNothing.repository(isOnline = false).lyricsFor(withNothing.song)).isNull()

        assertThat(withFile.lrcLib.queries + withNothing.lrcLib.queries).isEmpty()
        assertThat(withNothing.dao.lookups).isEmpty()
    }

    @Test
    fun `turning online lyrics off keeps the ones already found`() = runTest {
        val setup = SongWith(emptySet()).apply { save(Source.ONLINE.line, LyricsOrigin.REMOTE) }

        assertThat(setup.repository(externalLyricsEnabled = false).lyricsFor(setup.song).firstLine())
            .isEqualTo(Source.ONLINE.line)
    }

    // What automatic searches remember

    @Test
    fun `a song LRCLIB does not know is not asked for again until its tags change or a week passed`() = runTest {
        val setup = SongWith(emptySet())
        val repository = setup.repository()

        assertThat(repository.lyricsFor(setup.song)).isNull()
        val firstSearch = setup.lrcLib.queries.size
        assertThat(repository.lyricsFor(setup.song)).isNull()
        assertThat(firstSearch).isGreaterThan(0)
        assertThat(setup.lrcLib.queries).hasSize(firstSearch)

        repository.lyricsFor(setup.song.copy(title = "Corrected title"))
        assertThat(setup.lrcLib.queries.size).isGreaterThan(firstSearch)

        val lookup = setup.dao.lookups.getValue(SONG_ID)
        setup.dao.lookups[SONG_ID] = lookup.copy(missedAt = lookup.missedAt - TimeUnit.DAYS.toMillis(8))
        val beforeRetry = setup.lrcLib.queries.size
        repository.lyricsFor(setup.song.copy(title = "Corrected title"))
        assertThat(setup.lrcLib.queries.size).isGreaterThan(beforeRetry)
    }

    @Test
    fun `only LRCLIB not knowing a song is remembered, not a search that failed`() = runTest {
        fun http(status: Int) = HttpException(Response.error<Any>(status, "".toResponseBody(null)))
        val answers = mapOf(
            http(404) to true,
            http(403) to false,
            IllegalStateException("Not the answer of LRCLIB") to false
        )
        for ((answer, isRemembered) in answers) {
            val dao = FakeLyricsDao()
            val repository = lyricsRepository(dao, FakeLrcLib { throw answer })

            assertThat(repository.lyricsFor(lyricsSong(SONG_KEY, "Song", "Artist"))).isNull()

            assertWithMessage("$answer").that(dao.lookups.isNotEmpty()).isEqualTo(isRemembered)
        }
    }

    @Test
    fun `lyrics reset while another lookup runs stay away, whatever it finds`() = runTest {
        val wrong = timed("Wrong line")
        for (found in listOf(listOf(lrcLibRecord("Song", "Artist", syncedLyrics = wrong)), emptyList())) {
            val dao = FakeLyricsDao()
            lateinit var repository: LyricsRepositoryImpl
            val resetMeanwhile = async(start = CoroutineStart.LAZY) {
                dao.rows[SONG_ID] = LyricsEntity(SONG_ID, wrong, true, LyricsOrigin.REMOTE)
                repository.resetLyrics(SONG_KEY)
            }
            repository = lyricsRepository(dao, FakeLrcLib {
                resetMeanwhile.await()
                found
            })

            assertThat(repository.lyricsFor(lyricsSong(SONG_KEY, "Song", "Artist"))).isNull()
            assertThat(dao.rows).isEmpty()
            assertThat(dao.lookups[SONG_ID].rejects(wrong)).isTrue()
        }
    }

    // Songs outside the library

    @Test
    fun `an automatic search neither replaces a stream's pick nor brings back what was reset`() = runTest {
        lateinit var repository: LyricsRepositoryImpl
        val pickMeanwhile = async(start = CoroutineStart.LAZY) {
            repository.savePickedLyrics(STREAM_ID, timed("Picked line"), replaced = null)
        }
        repository = lyricsRepository(lrcLib = FakeLrcLib {
            pickMeanwhile.await()
            listOf(lrcLibRecord("Song", "Artist", syncedLyrics = timed("Found line")))
        })
        val stream = lyricsSong(STREAM_ID, "Song", "Artist")

        assertThat(repository.lyricsFor(stream).firstLine()).isEqualTo("Picked line")

        repository.resetLyrics(STREAM_ID)
        assertThat(repository.lyricsFor(stream).firstLine()).isEqualTo("Found line")

        repository.resetLyrics(STREAM_ID)
        assertThat(repository.lyricsFor(stream)).isNull()
    }

    @Test
    fun `reset online lyrics do not come back by themselves`() = runTest {
        val dao = FakeLyricsDao()
        val wrong = lrcLibRecord("Song", "Artist", syncedLyrics = timed("Wrong line"))
        val other = lrcLibRecord("Song", "Artist", duration = 182.0, syncedLyrics = timed("Other line"))
        val repository = lyricsRepository(dao, FakeLrcLib { listOf(wrong, other) })
        val song = lyricsSong(SONG_ID.toString(), "Song", "Artist")
        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("Wrong line")

        repository.resetLyrics(SONG_KEY)
        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("Other line")

        repository.resetLyrics(SONG_KEY)
        assertThat(repository.lyricsFor(song)).isNull()
        assertThat(repository.searchRemote(song).getOrThrow().second.map { it.lyrics.firstLine() })
            .containsExactly("Wrong line", "Other line")

        repository.savePickedLyrics(SONG_KEY, timed("Wrong line"), replaced = null)
        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("Wrong line")
        assertThat(dao.lookups).isEmpty()
    }

    @Test
    fun `a reset drops the copy a pick left in the file but not the user's own lyrics`() = runTest {
        val picked = SongWith(setOf(Source.EMBEDDED, Source.LRC))
        // Picking writes the text into the file's tag, which may change its line ends.
        picked.repository().savePickedLyrics(SONG_KEY, "${timed(Source.EMBEDDED.line)}\r\n", replaced = null)
        picked.repository().resetLyrics(SONG_KEY)
        assertThat(picked.repository().lyricsFor(picked.song).firstLine()).isEqualTo(Source.LRC.line)

        val imported = SongWith(setOf(Source.EMBEDDED))
        imported.repository().updateLyrics(SONG_KEY, timed(Source.EMBEDDED.line), replaced = null)
        imported.repository().resetLyrics(SONG_KEY)
        assertThat(imported.repository().lyricsFor(imported.song).firstLine()).isEqualTo(Source.EMBEDDED.line)
    }

    @Test
    fun `resetting everything forgets rejected lyrics and sync offsets`() = runTest {
        val setup = SongWith(setOf(Source.ONLINE)).apply { offsets["7"] = 400 }
        val repository = setup.repository()
        repository.lyricsFor(setup.song)
        repository.resetLyrics(SONG_KEY)
        assertThat(repository.lyricsFor(setup.song)).isNull()

        repository.resetAllLyrics()

        assertThat(setup.offsets).isEmpty()
        assertThat(repository.lyricsFor(setup.song).firstLine()).isEqualTo(Source.ONLINE.line)
    }

    // Sync offsets

    @Test
    fun `a sync offset goes with the timing it was set for`() = runTest {
        // Sidecar lyrics are shown without being saved, so the offset can't be judged by the database.
        val setup = SongWith(setOf(Source.LRC))
        val repository = setup.repository()

        setup.offsets[SONG_KEY] = 300
        repository.updateLyrics(SONG_KEY, timed("Corrected line"), repository.currentLyrics(setup.song))
        assertThat(setup.offsets[SONG_KEY]).isEqualTo(300)

        repository.savePickedLyrics(SONG_KEY, "[00:04.00]Another timing", repository.currentLyrics(setup.song))
        assertThat(setup.offsets[SONG_KEY]).isEqualTo(0)

        setup.offsets[SONG_KEY] = 300
        repository.resetLyrics(SONG_KEY)
        assertThat(setup.offsets[SONG_KEY]).isEqualTo(0)
    }

    // Library scan

    @Test
    fun `a scan saves a lyrics file only where it outranks what the song has`() = runTest {
        for ((order, ranking) in orders) {
            for (sources in combinations.filter { Source.LRC in it }) {
                val setup = SongWith(sources)
                if (Source.ONLINE in sources) setup.save(Source.ONLINE.line, LyricsOrigin.REMOTE)
                val scanned = setup.song.copy(lyrics = Source.EMBEDDED.line.takeIf { Source.EMBEDDED in sources })

                val count = setup.repository(order).scanAndAssignLocalLrcFiles(listOf(scanned)) { _, _ -> }

                val wins = ranking.first { it in sources } == Source.LRC
                assertWithMessage("$order with $sources").that(count).isEqualTo(if (wins) 1 else 0)
                assertWithMessage("$order with $sources").that(setup.savedOrigin == LyricsOrigin.LOCAL_FILE).isEqualTo(wins)
            }
        }
    }

    // A search the user starts

    @Test
    fun `an offline lookup only reports sources ranked above an online search`() = runTest {
        val setup = SongWith(setOf(Source.EMBEDDED, Source.LRC))
        val repository = setup.repository()

        val byOrder = orders.keys.associateWith { repository.findOfflineLyrics(setup.song, it) }

        assertThat(byOrder[API_FIRST]).isEqualTo(OfflineLyrics.Missing())
        assertThat((byOrder[EMBEDDED_FIRST] as OfflineLyrics.Found).origin).isEqualTo(OfflineLyrics.Origin.EMBEDDED)
        assertThat((byOrder[LOCAL_FIRST] as OfflineLyrics.Found).origin).isEqualTo(OfflineLyrics.Origin.LOCAL_FILE)
        assertThat(setup.lrcLib.queries).isEmpty()
    }

    @Test
    fun `the scanned tag stands in for a file that cannot be read`() = runTest {
        val dao = FakeLyricsDao().apply { scannedTags[SONG_ID] = timed(Source.EMBEDDED.line) }
        val lrcLib = FakeLrcLib { listOf(lrcLibRecord("Song", "Artist")) }

        val resolution = lyricsRepository(dao, lrcLib, tagFields = null).resolveLyrics(
            lyricsSong(SONG_ID.toString(), "Song", "Artist"), EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        assertThat((resolution as LyricsResolution.Found).lyrics.firstLine()).isEqualTo(Source.EMBEDDED.line)
        assertThat(lrcLib.queries).isEmpty()
    }

    private companion object {
        const val SONG_ID = 7L
        const val SONG_KEY = "7"
        const val STREAM_ID = "jellyfin_search_a1"

        fun timed(line: String) = "[00:01.00]$line\n[00:05.00]Second line"
    }
}
