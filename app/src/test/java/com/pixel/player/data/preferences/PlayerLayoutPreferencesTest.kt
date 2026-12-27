package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlayerLayoutPreferencesTest {

    @Test
    fun `without a choice the player keeps its default layout`() {
        assertThat(PlayerLayoutPreferences.from(emptyPreferences()).layout).isEqualTo(PlayerLayout.DEFAULT)
    }

    @Test
    fun `an unknown layout falls back to the default and keeps the cover option`() {
        val preferences = PlayerLayoutPreferences.from(
            mutablePreferencesOf(
                stringPreferencesKey("player_layout") to "from_a_newer_version",
                booleanPreferencesKey("player_layout_square_cover") to true
            )
        )

        assertThat(preferences).isEqualTo(PlayerLayoutPreferences(PlayerLayout.DEFAULT, squareCover = true))
    }
}
