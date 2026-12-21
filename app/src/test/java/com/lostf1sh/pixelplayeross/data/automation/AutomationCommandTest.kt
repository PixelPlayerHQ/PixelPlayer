package com.lostf1sh.pixelplayeross.data.automation

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutomationCommandTest {

    private fun parse(action: String, vararg extras: Pair<String, Any?>): AutomationCommand? {
        val map = mapOf(*extras)
        return AutomationCommand.parse(action) { map[it] }
    }

    @Test
    fun `numbers and flags sent as text are accepted`() {
        assertThat(parse(AutomationCommand.ACTION_SLEEP_TIMER, "minutes" to " 30 "))
            .isEqualTo(AutomationCommand.SleepTimer(30))
        assertThat(parse(AutomationCommand.ACTION_PLAY_ARTIST, "artist" to "Queen", "shuffle" to "TRUE"))
            .isEqualTo(AutomationCommand.PlayArtist("Queen", shuffle = true))
    }

    @Test
    fun `out of range or malformed values reject the command`() {
        assertThat(parse(AutomationCommand.ACTION_SLEEP_TIMER, "minutes" to 1441)).isNull()
        assertThat(parse(AutomationCommand.ACTION_SLEEP_TIMER, "minutes" to "-1")).isNull()
        assertThat(parse(AutomationCommand.ACTION_SLEEP_TIMER)).isNull()
        assertThat(parse(AutomationCommand.ACTION_PLAY_ARTIST, "artist" to "Queen", "shuffle" to "maybe")).isNull()
        assertThat(parse(AutomationCommand.ACTION_SMART_MIX, "prompt" to "chill", "length" to 0)).isNull()
        assertThat(parse(AutomationCommand.ACTION_SMART_MIX, "prompt" to "x".repeat(501))).isNull()
    }

    @Test
    fun `names are trimmed, cleaned of control characters and must not be blank`() {
        assertThat(parse(AutomationCommand.ACTION_PLAY_PLAYLIST, "playlist_name" to "  Morning\u0000run "))
            .isEqualTo(AutomationCommand.PlayPlaylist(id = null, name = "Morning run", shuffle = false))
        assertThat(parse(AutomationCommand.ACTION_PLAY_PLAYLIST, "playlist_name" to "   ")).isNull()
        assertThat(parse(AutomationCommand.ACTION_PLAY_ALBUM, "album" to "Abbey Road", "artist" to " ")).isNull()
    }

    @Test
    fun `unknown actions and wrong extra types are ignored`() {
        assertThat(parse("com.pixel.player.automation.DELETE_LIBRARY")).isNull()
        assertThat(parse(AutomationCommand.ACTION_PLAY_ARTIST, "artist" to 42)).isNull()
    }

    @Test
    fun `smart mix defaults its length`() {
        assertThat(parse(AutomationCommand.ACTION_SMART_MIX, "prompt" to "focus music"))
            .isEqualTo(AutomationCommand.SmartMix("focus music", AutomationCommand.DEFAULT_MIX_LENGTH))
    }
}
