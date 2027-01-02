package com.pixel.player.presentation.screens

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.data.preferences.HomeSections
import org.junit.jupiter.api.Test

class HomeEmptyTest {

    @Test
    fun `hidden sections from before there were stations leave Home empty, not blank`() {
        val stored = HomeSection.entries.filter { it != HomeSection.STATIONS }.joinToString(",") { "!" + it.storageKey }
        val arrangement = HomeSections.decode(stored).arranged(wide = false)

        assertThat(arrangement).containsExactly(HomeSection.STATIONS)
        assertThat(isHomeEmpty(arrangement, rows = emptyList())).isTrue()
        assertThat(isHomeEmpty(arrangement, rows = arrangement)).isFalse()
    }

    @Test
    fun `a section that is still loading does not count as empty`() {
        assertThat(isHomeEmpty(listOf(HomeSection.STATIONS, HomeSection.DAILY_MIX), rows = emptyList())).isFalse()
    }
}
