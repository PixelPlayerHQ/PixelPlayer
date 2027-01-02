package com.pixel.player.data.preferences

import com.pixel.player.data.preferences.HomeSection.CONTINUE_LISTENING
import com.pixel.player.data.preferences.HomeSection.DAILY_MIX
import com.pixel.player.data.preferences.HomeSection.JUMP_BACK_IN
import com.pixel.player.data.preferences.HomeSection.LISTENING_STATS
import com.pixel.player.data.preferences.HomeSection.PINNED
import com.pixel.player.data.preferences.HomeSection.RECAP
import com.pixel.player.data.preferences.HomeSection.RECENTLY_ADDED
import com.pixel.player.data.preferences.HomeSection.RECENTLY_PLAYED
import com.pixel.player.data.preferences.HomeSection.SMART_MIX
import com.pixel.player.data.preferences.HomeSection.STATIONS
import com.pixel.player.data.preferences.HomeSection.YOUR_MIX
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeSectionsTest {

    @Test
    fun `nothing stored gives the default Home`() {
        assertEquals(
            listOf(
                YOUR_MIX, STATIONS, RECAP, CONTINUE_LISTENING, PINNED, DAILY_MIX, JUMP_BACK_IN,
                SMART_MIX, RECENTLY_PLAYED, RECENTLY_ADDED, LISTENING_STATS
            ),
            HomeSections.decode(null).arranged(wide = false)
        )
    }

    @Test
    fun `order and hidden sections survive storing`() {
        val sections = HomeSections()
            .withOrder(HomeSections.DEFAULT_ORDER.reversed().map { it.storageKey })
            .withVisibility(DAILY_MIX, visible = false)
            .withVisibility(YOUR_MIX, visible = false)

        val decoded = HomeSections.decode(sections.encode())

        assertEquals(sections, decoded)
        assertEquals(HomeSections.DEFAULT_ORDER.reversed(), decoded.order)
        assertFalse(decoded.shows(DAILY_MIX))
    }

    @Test
    fun `unknown and repeated entries are dropped`() {
        val decoded = HomeSections.decode("recap,!podcasts,your_mix,,!recap,concerts")

        assertEquals(listOf(RECAP), decoded.order.take(1))
        assertEquals(HomeSection.entries.toSet(), decoded.order.toSet())
        assertEquals(HomeSection.entries.size, decoded.order.size)
        assertTrue(decoded.hidden.isEmpty())
    }

    @Test
    fun `missing sections are visible behind the section they follow by default`() {
        val decoded = HomeSections.decode(
            "listening_stats,recently_added,!recently_played,jump_back_in,daily_mix,continue_listening,recap"
        )

        assertEquals(
            listOf(
                YOUR_MIX, STATIONS, LISTENING_STATS, RECENTLY_ADDED, RECENTLY_PLAYED, JUMP_BACK_IN,
                SMART_MIX, DAILY_MIX, CONTINUE_LISTENING, PINNED, RECAP
            ),
            decoded.order
        )
        assertEquals(setOf(RECENTLY_PLAYED), decoded.hidden)
    }

    @Test
    fun `an unreadable value gives the default order with everything visible`() {
        assertEquals(HomeSections.DEFAULT, HomeSections.decode(""))
        assertEquals(HomeSections.DEFAULT, HomeSections.decode("[1;2]"))
    }

    @Test
    fun `wide windows keep their own default order with the stats beside Daily Mix`() {
        assertEquals(
            listOf(
                YOUR_MIX, STATIONS, RECAP, CONTINUE_LISTENING, PINNED, RECENTLY_PLAYED, DAILY_MIX,
                JUMP_BACK_IN, SMART_MIX, RECENTLY_ADDED
            ),
            HomeSections().arranged(wide = true)
        )
    }

    @Test
    fun `hiding half of the wide row leaves the other half in its place`() {
        val withoutDailyMix = HomeSections().withVisibility(DAILY_MIX, visible = false).arranged(wide = true)
        val withoutStats = HomeSections().withVisibility(LISTENING_STATS, visible = false).arranged(wide = true)

        assertEquals(6, withoutDailyMix.indexOf(LISTENING_STATS))
        assertEquals(6, withoutStats.indexOf(DAILY_MIX))
        assertFalse(DAILY_MIX in withoutDailyMix)
        assertFalse(LISTENING_STATS in withoutStats)
    }

    @Test
    fun `wide windows follow a changed order, with the row where its first half is`() {
        val statsFirst = HomeSections.decode(
            "listening_stats,recap,your_mix,daily_mix,continue_listening,jump_back_in,smart_mix,recently_added,recently_played"
        )

        assertEquals(
            listOf(
                DAILY_MIX, RECAP, YOUR_MIX, STATIONS, CONTINUE_LISTENING, PINNED, JUMP_BACK_IN,
                SMART_MIX, RECENTLY_ADDED, RECENTLY_PLAYED
            ),
            statsFirst.arranged(wide = true)
        )
    }

    @Test
    fun `pins can lead both layouts and keep their place while hidden`() {
        val first = HomeSections().withOrder(listOf("pinned") + HomeSections.DEFAULT_ORDER.map { it.storageKey })
        val hidden = HomeSections.decode(first.withVisibility(PINNED, visible = false).encode())

        for (wide in listOf(false, true)) {
            assertFalse(PINNED in hidden.arranged(wide))
            assertEquals(PINNED, hidden.withVisibility(PINNED, visible = true).arranged(wide).first())
        }
    }

    @Test
    fun `nothing is arranged only once the last section is off`() {
        val allButOne = HomeSection.entries.drop(1).fold(HomeSections()) { sections, section ->
            sections.withVisibility(section, visible = false)
        }

        assertEquals(listOf(YOUR_MIX), allButOne.arranged(wide = false))
        assertTrue(allButOne.withVisibility(YOUR_MIX, visible = false).arranged(wide = false).isEmpty())
    }
}
