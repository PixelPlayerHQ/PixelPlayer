package com.pixel.player.data.model

import com.pixel.player.data.model.SongMenuItem.ADD_TO_PLAYLIST
import com.pixel.player.data.model.SongMenuItem.ADD_TO_QUEUE
import com.pixel.player.data.model.SongMenuItem.EXCLUDE_FROM_MIX
import com.pixel.player.data.model.SongMenuItem.LIKE
import com.pixel.player.data.model.SongMenuItem.PLAY_LAST
import com.pixel.player.data.model.SongMenuItem.PLAY_NEXT
import com.pixel.player.data.model.SongMenuItem.SET_AS_TONE
import com.pixel.player.data.model.SongMenuItem.SHARE
import com.pixel.player.data.model.SongMenuItem.SHARE_CARD
import com.pixel.player.data.model.SongMenuItem.START_RADIO
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SongMenuTest {

    private fun blocksOf(vararg items: SongMenuItem): List<Pair<SongMenuBlockStyle, List<SongMenuItem>>> =
        songMenuBlocks(items.toList()).map { it.style to it.items }

    @Test
    fun `nothing stored shows every action in the default order`() {
        assertEquals(SongMenuItem.entries, SongMenu.decode(null).visible)
        assertEquals(SongMenu.DEFAULT, SongMenu.decode(""))
    }

    @Test
    fun `the chosen actions and their order survive storing`() {
        val menu = SongMenu.of(listOf("play_last", "like", "add_to_queue"))

        assertEquals(listOf(PLAY_LAST, LIKE, ADD_TO_QUEUE), menu.visible)
        assertEquals(menu, SongMenu.decode(menu.encode()))
    }

    @Test
    fun `unknown and repeated actions are dropped`() {
        val everythingElseHidden = SongMenu.of(listOf("share")).encode().removePrefix("share")

        val menu = SongMenu.decode("share,teleport,share,!sing_along$everythingElseHidden")

        assertEquals(listOf(SHARE), menu.visible)
    }

    @Test
    fun `an action that did not exist yet shows up behind the one it follows by default`() {
        val stored = SongMenu.of(SongMenuItem.entries.reversed().map { it.storageKey }).encode()
            .split(",").filter { it != "play_last" }.joinToString(",")

        val visible = SongMenu.decode(stored).visible

        assertEquals(ADD_TO_QUEUE, visible[visible.indexOf(PLAY_LAST) - 1])
        assertEquals(SongMenuItem.entries.size, visible.size)
    }

    @Test
    fun `a new action shows up although those before it are hidden`() {
        val hidden = SongMenuItem.entries.filter { it != SET_AS_TONE && it != PLAY_LAST }
            .joinToString(",") { "!${it.storageKey}" }

        assertEquals(listOf(PLAY_LAST, SET_AS_TONE), SongMenu.decode("set_as_tone,$hidden").visible)
    }

    @Test
    fun `the default menu keeps its groups`() {
        assertEquals(
            listOf(
                SongMenuBlockStyle.HEADER to listOf(LIKE, SHARE),
                SongMenuBlockStyle.QUEUE to listOf(PLAY_NEXT, ADD_TO_QUEUE, PLAY_LAST),
                SongMenuBlockStyle.ROWS to listOf(ADD_TO_PLAYLIST, START_RADIO),
                SongMenuBlockStyle.ROWS to listOf(SHARE_CARD, SET_AS_TONE)
            ),
            blocksOf(
                LIKE, SHARE, PLAY_NEXT, ADD_TO_QUEUE, PLAY_LAST, ADD_TO_PLAYLIST, START_RADIO, SHARE_CARD, SET_AS_TONE
            )
        )
    }

    @Test
    fun `mixed groups become one list`() {
        assertEquals(
            listOf(
                SongMenuBlockStyle.HEADER to emptyList<SongMenuItem>(),
                SongMenuBlockStyle.ROWS to listOf(SET_AS_TONE, START_RADIO, SHARE_CARD, EXCLUDE_FROM_MIX)
            ),
            blocksOf(SET_AS_TONE, START_RADIO, SHARE_CARD, EXCLUDE_FROM_MIX)
        )
    }

    @Test
    fun `actions moved away from the header or from each other stay where they were put`() {
        assertEquals(
            listOf(
                SongMenuBlockStyle.HEADER to listOf(SHARE),
                SongMenuBlockStyle.QUEUE to listOf(PLAY_LAST),
                SongMenuBlockStyle.ROWS to listOf(ADD_TO_PLAYLIST, LIKE),
                SongMenuBlockStyle.QUEUE to listOf(PLAY_NEXT)
            ),
            blocksOf(SHARE, PLAY_LAST, ADD_TO_PLAYLIST, LIKE, PLAY_NEXT)
        )
    }
}
