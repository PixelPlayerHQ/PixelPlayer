package com.lostf1sh.pixelplayeross.data.stats

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.MixExclusions
import com.lostf1sh.pixelplayeross.data.preferences.MixPreferences
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.SongPlaybackSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class RecapMixRepositoryTest {

    private fun song(id: String, artist: String = "Artist $id") = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = 1L,
        album = "Album $id",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )

    @Test
    fun `mixFor loads only played song ids and never materializes getAllSongsOnce`() = runTest {
        val period = RecapPeriod.Month(2026, 11)
        val statsRepo = mockk<PlaybackStatsRepository>()
        val musicRepo = mockk<MusicRepository>()
        val playlistRepo = mockk<PlaylistPreferencesRepository>(relaxed = true)
        val mixPreferences = mockk<MixPreferences> {
            coEvery { mixExclusions() } returns MixExclusions()
        }
        val songA = song("10", "Aurora")
        val songB = song("20", "Blue")
        val summary = PlaybackStatsSummary(
            range = StatsTimeRange.MONTH,
            startTimestamp = 0L,
            endTimestamp = 1_000L,
            totalDurationMs = 300_000L,
            totalPlayCount = 2,
            uniqueSongs = 2,
            averageDailyDurationMs = 300_000L,
            songs = listOf(
                SongPlaybackSummary("10", songA.title, songA.artist, null, 200_000L, 1),
                SongPlaybackSummary("20", songB.title, songB.artist, null, 100_000L, 1),
            ),
            topSongs = emptyList(),
            timeline = emptyList(),
            topGenres = emptyList(),
            topArtists = emptyList(),
            topAlbums = emptyList(),
            activeDays = 1,
            longestStreakDays = 1,
            totalSessions = 1,
            averageSessionDurationMs = 300_000L,
            longestSessionDurationMs = 300_000L,
            averageSessionsPerDay = 1.0,
            dayListeningDistribution = null,
            peakTimeline = null,
            peakDayLabel = null,
            peakDayDurationMs = 0L,
        )
        val recap = ListeningRecap(
            period = period,
            isComplete = true,
            summary = summary,
            daysInRange = 30,
            uniqueArtists = 2,
            uniqueAlbums = 2,
            monthlyDurationsMs = emptyList(),
            hourlyDurationsMs = List(24) { 0L },
            personality = ListeningPersonality.EVENING,
            favoriteDayOfWeek = null,
            biggestDay = null,
            biggestDayDurationMs = 0L,
            firstSong = null,
            topDecade = null,
            topDecadeShare = 0f,
        )

        coEvery { statsRepo.loadRecapSongIds(period, any()) } returns linkedSetOf("10", "20")
        coEvery { musicRepo.getSongsByIdsOnce(linkedSetOf("10", "20")) } returns listOf(songA, songB)
        coEvery { statsRepo.loadRecap(period, listOf(songA, songB), any()) } returns recap

        val repository = RecapMixRepository(statsRepo, musicRepo, playlistRepo, mixPreferences)
        val mix = repository.mixFor(period)

        assertThat(mix.map { it.id }).containsExactly("10", "20").inOrder()
        coVerify(exactly = 1) { statsRepo.loadRecapSongIds(period, any()) }
        coVerify(exactly = 1) { musicRepo.getSongsByIdsOnce(linkedSetOf("10", "20")) }
        coVerify(exactly = 0) { musicRepo.getAllSongsOnce() }
    }
}
