package com.pixel.player.data.keepplaying

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import org.junit.jupiter.api.Test

class KeepPlayingPolicyTest {

    private fun state(
        itemCount: Int = 10,
        remaining: Int = 0,
        repeatMode: Int = Player.REPEAT_MODE_OFF,
        circular: Boolean = false,
        inTransition: Boolean = false,
        playWhenReady: Boolean = true,
    ) = KeepPlayingQueueState(itemCount, remaining, repeatMode, circular, inTransition, playWhenReady)

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id")

    @Test
    fun `adds songs while one of the last two songs plays`() {
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(remaining = 0))).isTrue()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(remaining = 1))).isTrue()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(remaining = 2))).isFalse()
    }

    @Test
    fun `a one-song queue gets songs right away`() {
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(itemCount = 1, remaining = 0))).isTrue()
    }

    @Test
    fun `nothing is added when off, paused, looping, mid-crossfade or empty`() {
        assertThat(KeepPlayingPolicy.shouldExtend(false, state())).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(playWhenReady = false))).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(repeatMode = Player.REPEAT_MODE_ONE))).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(repeatMode = Player.REPEAT_MODE_ALL))).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(circular = true))).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(inTransition = true))).isFalse()
        assertThat(KeepPlayingPolicy.shouldExtend(true, state(itemCount = 0))).isFalse()
    }

    @Test
    fun `queued and earlier added songs are skipped and each song is taken once`() {
        val picks = AppendableSongs(count = 3, excludedIds = setOf("queued", "addedBefore"))

        picks.offer(listOf(song("queued"), song("a"), song("a"), song("addedBefore")))
        picks.offer(listOf(song("a"), song("b"), song("c"), song("d")))

        assertThat(picks.toList().map { it.id }).containsExactly("a", "b", "c").inOrder()
        assertThat(picks.isFull).isTrue()
        assertThat(picks.accepts(song("d"))).isTrue()
        assertThat(picks.accepts(song("a"))).isFalse()
        assertThat(picks.accepts(song("queued"))).isFalse()
    }

    @Test
    fun `another copy of a queued or already picked recording is skipped`() {
        fun track(id: String, title: String, durationMs: Long = 200_000L) =
            song(id).copy(title = title, artist = "Queen", duration = durationMs)
        val picks = AppendableSongs(
            count = 5,
            excludedIds = setOf("album1"),
            playedSongs = listOf(track("album1", "Innuendo")),
        )

        assertThat(picks.accepts(track("deluxe1", "Innuendo", durationMs = 201_500L))).isFalse()
        picks.offer(
            listOf(
                track("deluxe1", "Innuendo", durationMs = 201_500L),
                track("live1", "Innuendo (Live)"),
                track("extended1", "Innuendo", durationMs = 320_000L),
                track("album2", "Headlong"),
                track("deluxe2", "Headlong"),
            )
        )

        assertThat(picks.toList().map { it.id }).containsExactly("live1", "extended1", "album2").inOrder()
    }

    @Test
    fun `recently played means within the last hours`() {
        val now = 100L * 60 * 60 * 1000
        val engagements = mapOf(
            "hourAgo" to SongEngagementStats(lastPlayedTimestamp = now - 60 * 60 * 1000),
            "dayAgo" to SongEngagementStats(lastPlayedTimestamp = now - 24 * 60 * 60 * 1000),
            "never" to SongEngagementStats(lastPlayedTimestamp = 0),
        )

        assertThat(KeepPlayingPolicy.recentlyPlayedIds(engagements, now)).containsExactly("hourAgo")
    }

    @Test
    fun `storage filter decides which sources may add songs`() {
        assertThat(KeepPlayingSource.LOCAL.isShownBy(StorageFilter.OFFLINE)).isTrue()
        assertThat(KeepPlayingSource.NAVIDROME.isShownBy(StorageFilter.OFFLINE)).isFalse()
        assertThat(KeepPlayingSource.LOCAL.isShownBy(StorageFilter.ONLINE)).isFalse()
        assertThat(KeepPlayingSource.JELLYFIN.isShownBy(StorageFilter.ONLINE)).isTrue()
        assertThat(KeepPlayingSource.NAVIDROME.isShownBy(StorageFilter.ALL)).isTrue()
    }

    @Test
    fun `source comes from the song's server id`() {
        assertThat(KeepPlayingSource.of(song("1").copy(navidromeId = "n1"))).isEqualTo(KeepPlayingSource.NAVIDROME)
        assertThat(KeepPlayingSource.of(song("2").copy(jellyfinId = "j1"))).isEqualTo(KeepPlayingSource.JELLYFIN)
        assertThat(KeepPlayingSource.of(song("3"))).isEqualTo(KeepPlayingSource.LOCAL)
    }

    @Test
    fun `upcomingAddedIndicesDescending respects shuffle order when clearing added songs`() {
        // Play order under shuffle: [3, 1, 0, 2]; currently at index 1.
        // Upcoming in shuffle order are indices 0 and 2 (NOT index 3 which already played).
        val shuffledOrder = listOf(3, 1, 0, 2)
        val timeline = object : Timeline() {
            override fun getWindowCount(): Int = shuffledOrder.size
            override fun getPeriodCount(): Int = shuffledOrder.size
            override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window = window
            override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period = period
            override fun getIndexOfPeriod(uid: Any): Int = C.INDEX_UNSET
            override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
                if (!shuffleModeEnabled) return super.getNextWindowIndex(windowIndex, repeatMode, false)
                val pos = shuffledOrder.indexOf(windowIndex)
                return if (pos < 0 || pos + 1 >= shuffledOrder.size) C.INDEX_UNSET else shuffledOrder[pos + 1]
            }
        }
        val addedIndices = setOf(0, 2, 3)

        val shuffledClear = upcomingAddedIndicesDescending(
            timeline = timeline,
            currentIndex = 1,
            shuffleModeEnabled = true,
            isAdded = { it in addedIndices }
        )
        val unshuffledClear = upcomingAddedIndicesDescending(
            timeline = timeline,
            currentIndex = 1,
            shuffleModeEnabled = false,
            isAdded = { it in addedIndices }
        )

        assertThat(shuffledClear).containsExactly(2, 0).inOrder()
        assertThat(unshuffledClear).containsExactly(3, 2).inOrder()
    }
}
