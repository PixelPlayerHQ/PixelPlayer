package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackEventDaoTest {

    private lateinit var database: PixelPlayerDatabase
    private lateinit var dao: PlaybackEventDao

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.playbackEventDao()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun lastPlaysReachPastTheNewest500PlaysAndListEachSongOnce() = runTest {
        // One old play, then one song on repeat 600 times.
        dao.insertAll(listOf(play("old", 1_000L)) + (1..600).map { play("repeated", 10_000L + it) })

        assertThat(dao.observeLastPlays(0L).first())
            .containsExactly(PlaybackHistoryRow("repeated", 10_600L), PlaybackHistoryRow("old", 1_000L))
            .inOrder()
        assertThat(dao.observeLastPlays(5_000L).first().map { it.songId }).containsExactly("repeated")
    }

    @Test
    fun aPlayFromWhenTheClockWasAheadDoesNotHideTheRealLastPlay() = runTest {
        val now = System.currentTimeMillis()
        dao.insertAll(
            listOf(play("a", now + 86_400_000L), play("a", now - 60_000L), play("future", now + 86_400_000L))
        )

        assertThat(dao.observeLastPlays(0L).first()).containsExactly(PlaybackHistoryRow("a", now - 60_000L))
    }

    @Test
    fun overlappingPlaysIncludeTheOneCarriedInAndLeaveOutThoseThatOnlyTouch() = runTest {
        dao.insertAll(listOf(play("ends at start", 1_000L), play("carried in", 1_200L), play("starts at end", 2_500L)))

        assertThat(dao.getOverlapping(1_000L, 2_000L).map { it.songId }).containsExactly("carried in")
    }

    private fun play(songId: String, endedAt: Long) = PlaybackEventEntity(
        songId = songId,
        timestamp = endedAt,
        durationMs = 500L,
        startTimestamp = endedAt - 500L,
        endTimestamp = endedAt
    )
}
