package com.pixel.player.data.automation

import android.os.BadParcelableException
import android.os.Bundle
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
        assertThat(parse(AutomationCommand.ACTION_PLAY_ARTIST, "artist" to listOf("Queen"))).isNull()
    }

    @Test
    fun `names that an automation app sent as a number or flag are accepted`() {
        assertThat(parse(AutomationCommand.ACTION_PLAY_ALBUM, "album" to 1989))
            .isEqualTo(AutomationCommand.PlayAlbum("1989", artist = null, shuffle = false))
        assertThat(parse(AutomationCommand.ACTION_PLAY_ARTIST, "artist" to true))
            .isEqualTo(AutomationCommand.PlayArtist("true", shuffle = false))
    }

    @Test
    fun `smart mix defaults its length`() {
        assertThat(parse(AutomationCommand.ACTION_SMART_MIX, "prompt" to "focus music"))
            .isEqualTo(AutomationCommand.SmartMix("focus music", AutomationCommand.DEFAULT_MIX_LENGTH))
    }

    @Test
    fun `poisoned parcelable extras return null instead of crashing`() {
        val poisonedBundle = mockk<Bundle>()
        @Suppress("DEPRECATION")
        every { poisonedBundle.get(any()) } throws BadParcelableException("Unknown parcelable")
        every { poisonedBundle.getString(any()) } throws BadParcelableException("Unknown parcelable")

        assertThat(AutomationCommand.fromIntent(AutomationCommand.ACTION_PLAY_PLAYLIST, poisonedBundle)).isNull()
        assertThat(AutomationCommand.fromBundle(poisonedBundle)).isNull()
    }

    @Test
    fun `unknown action returns null without reading extras bundle`() {
        val untouchedBundle = mockk<Bundle>()
        assertThat(AutomationCommand.fromIntent("com.evil.UNKNOWN", untouchedBundle)).isNull()
        @Suppress("DEPRECATION")
        verify(exactly = 0) { untouchedBundle.get(any()) }
    }
}
