package com.pixel.player.presentation.screens

import com.pixel.player.data.stats.StatsTimeRange
import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StatsTimelineIndexTest {

    // A Sunday, the 30th.
    private val now = LocalDateTime.of(2026, 8, 30, 23, 59)

    @Test
    fun `each range points at the bar of the current moment`() {
        assertEquals(5, currentTimelineIndex(StatsTimeRange.DAY, 6, now))
        assertEquals(6, currentTimelineIndex(StatsTimeRange.WEEK, 7, now))
        // The fourth week takes the days after the 28th too.
        assertEquals(3, currentTimelineIndex(StatsTimeRange.MONTH, 4, now))
        assertEquals(7, currentTimelineIndex(StatsTimeRange.YEAR, 12, now))
        assertEquals(2, currentTimelineIndex(StatsTimeRange.ALL, 3, now))
    }

    @Test
    fun `an empty chart has no negative position`() {
        assertEquals(0, currentTimelineIndex(StatsTimeRange.ALL, 0, now))
    }
}
