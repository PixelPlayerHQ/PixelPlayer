package com.pixel.player.data

import android.content.Context
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.model.Song
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DailyMixManagerTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `daily mix rotates between days when nothing has been played`() = runTest {
        val context = mockk<Context> { every { filesDir } returns tempDir }
        val dao = mockk<EngagementDao> { coEvery { getAllEngagements() } returns emptyList() }
        val manager = DailyMixManager(context, dao)
        // Distinct artists and genres so diversity caps do not decide the pick.
        val songs = (1..300).map { song(it) }

        val monday = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 3)).map { it.id }
        val mondayAgain = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 3)).map { it.id }
        val tuesday = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 4)).map { it.id }

        assertEquals(monday, mondayAgain)
        val overlap = monday.intersect(tuesday.toSet()).size
        assertTrue(overlap < monday.size / 2, "expected a mostly new mix, overlap=$overlap")
    }

    @Test
    fun `a library without genre tags does not fill the mixes with its most played artist`() = runTest {
        val songs = (1..40).flatMap { artist ->
            (1..25).map { track ->
                song(artist * 100 + track).copy(
                    artist = "Artist $artist",
                    artistId = artist.toLong(),
                    genre = null
                )
            }
        }
        val favoriteArtistPlays = songs.filter { it.artistId == 1L }.map { played(it.id, plays = 40) }
        val manager = manager(favoriteArtistPlays)

        val daily = manager.generateDailyMix(songs, calendar = monday)
        val yours = manager.generateYourMix(songs)

        assertEquals(30, daily.size)
        assertEquals(60, yours.size)
        assertTrue(daily.songsPerArtist().values.all { it <= 2 }, "daily: ${daily.songsPerArtist()}")
        assertTrue(yours.songsPerArtist().values.all { it <= 2 }, "yours: ${yours.songsPerArtist()}")
    }

    @Test
    fun `a recording on the phone and on the server is in a mix once, as the phone's file`() = runTest {
        val onPhone = (1..70).map { song(it).copy(duration = 180_400L + it * 1_000L) }
        val onServer = onPhone.map {
            it.copy(
                id = "-${it.id}",
                artistId = -it.artistId,
                contentUriString = "navidrome://account/${it.id}",
                duration = it.duration - 400L
            )
        }
        // The server's copies are the ones played, so they rank first.
        val manager = manager(onServer.map { played(it.id, plays = 10) })

        val daily = manager.generateDailyMix(onServer + onPhone, calendar = monday)
        val yours = manager.generateYourMix(onServer + onPhone)

        for (mix in listOf(daily, yours)) {
            assertEquals(mix.size, mix.map { it.title }.distinct().size)
            assertTrue(mix.none { it.contentUriString.startsWith("navidrome") })
        }
        assertEquals(30, daily.size)
        assertEquals(60, yours.size)
    }

    @Test
    fun `songs without tags are not taken for copies of each other`() = runTest {
        val songs = (1..12).map { song(it).copy(title = "Track 01", artist = "<unknown>", artistId = 0L, genre = null) }

        val mix = manager().generateDailyMix(songs, calendar = monday)

        assertEquals(songs.map { it.id }.toSet(), mix.map { it.id }.toSet())
    }

    @Test
    fun `regenerating the same day gives other songs`() = runTest {
        val songs = (1..300).map { song(it) }
        val manager = manager(songs.take(60).map { played(it.id, plays = 20) })
        val favorites = songs.take(120).map { it.id }.toSet()

        val daily = manager.generateDailyMix(songs, favorites, calendar = monday).ids()
        val newDaily = manager.generateDailyMix(songs, favorites, calendar = monday, replacedIds = daily).ids()
        val yours = manager.generateYourMix(songs, favorites).ids()
        val newYours = manager.generateYourMix(songs, favorites, replacedIds = yours).ids()

        assertEquals(30, newDaily.size)
        assertEquals(emptySet<String>(), daily intersect newDaily)
        assertEquals(60, newYours.size)
        assertEquals(emptySet<String>(), yours intersect newYours)
    }

    @Test
    fun `regenerating reuses songs only when the library has too few others`() = runTest {
        val songs = (1..40).map { song(it) }
        val manager = manager()

        val daily = manager.generateDailyMix(songs, calendar = monday).ids()
        val newDaily = manager.generateDailyMix(songs, calendar = monday, replacedIds = daily).ids()

        assertEquals(30, newDaily.size)
        assertTrue(newDaily.containsAll(songs.ids() - daily))
    }

    private val monday = day(2025, Calendar.MARCH, 3)

    private fun manager(engagements: List<SongEngagementEntity> = emptyList()) = DailyMixManager(
        mockk<Context> { every { filesDir } returns tempDir },
        mockk<EngagementDao> { coEvery { getAllEngagements() } returns engagements }
    )

    private fun played(songId: String, plays: Int) = SongEngagementEntity(
        songId = songId,
        playCount = plays,
        totalPlayDurationMs = plays * 180_000L,
        lastPlayedTimestamp = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(10) - TimeUnit.HOURS.toMillis(12)
    )

    private fun List<Song>.ids() = mapTo(HashSet()) { it.id }

    private fun List<Song>.songsPerArtist() = groupingBy { it.artist }.eachCount()

    private fun day(year: Int, month: Int, dayOfMonth: Int) =
        Calendar.getInstance().apply { set(year, month, dayOfMonth) }

    private fun song(index: Int) = Song(
        id = index.toString(),
        title = "Song $index",
        artist = "Artist $index",
        artistId = index.toLong(),
        album = "Album",
        albumId = 1L,
        path = "/music/$index.mp3",
        contentUriString = "content://media/external/audio/media/$index",
        albumArtUriString = null,
        duration = 180_000L,
        genre = "Genre $index",
        // Newest songs used to win every day through the novelty score alone.
        dateAdded = System.currentTimeMillis() - index * 86_400_000L,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )
}
