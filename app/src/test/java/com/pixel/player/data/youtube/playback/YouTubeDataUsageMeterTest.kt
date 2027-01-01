package com.pixel.player.data.youtube.playback

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeDataUsage
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeDataUsageMeterTest {

    @Test
    fun `what was streamed is saved once every few seconds, by network`() = runTest {
        val preferences = mockk<YouTubeMusicPreferences>(relaxed = true)
        val meter = YouTubeDataUsageMeter(preferences, this)

        repeat(100) { meter.add(10, isMetered = false) }
        meter.add(7, isMetered = true)
        advanceTimeBy(YouTubeDataUsageMeter.WRITE_INTERVAL_MS - 1)
        coVerify(exactly = 0) { preferences.addUsage(any(), any()) }

        advanceUntilIdle()
        coVerify(exactly = 1) { preferences.addUsage(1_000L, 7L) }

        meter.add(5, isMetered = false)
        advanceUntilIdle()
        coVerify(exactly = 1) { preferences.addUsage(5L, 0L) }
        coVerify(exactly = 2) { preferences.addUsage(any(), any()) }
    }

    @Test
    fun `bytes that could not be saved are saved with the next ones`() = runTest {
        val preferences = mockk<YouTubeMusicPreferences> {
            coEvery { addUsage(any(), any()) } throws IOException("disk full") andThen Unit
        }
        val meter = YouTubeDataUsageMeter(preferences, this)

        meter.add(10, isMetered = false)
        advanceUntilIdle()
        meter.add(1, isMetered = false)
        advanceUntilIdle()

        coVerify(exactly = 1) { preferences.addUsage(11L, 0L) }
    }

    @Test
    fun `the usage adds up within a month and starts over in the next`(@TempDir directory: File) = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(directory, "settings.preferences_pb") }
        val preferences = YouTubeMusicPreferences(store)
        assertThat(preferences.monthlyUsage.first()).isEqualTo(YouTubeDataUsage(0L, 0L))

        preferences.addUsage(100L, 10L)
        preferences.addUsage(1L, 2L)
        assertThat(preferences.monthlyUsage.first()).isEqualTo(YouTubeDataUsage(101L, 12L))

        store.edit { it[stringPreferencesKey("youtube_music_usage_month")] = "2020-01" }
        assertThat(preferences.monthlyUsage.first()).isEqualTo(YouTubeDataUsage(0L, 0L))
        preferences.addUsage(5L, 0L)
        assertThat(preferences.monthlyUsage.first()).isEqualTo(YouTubeDataUsage(5L, 0L))
    }
}
