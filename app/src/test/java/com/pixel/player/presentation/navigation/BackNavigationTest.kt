package com.pixel.player.presentation.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class BackNavigationTest {

    private val home = entry("home")
    private val settings = entry("settings")
    private val playback = entry("playback")
    private val stack = mutableListOf(home, settings, playback)
    private val navController = mockk<NavController> {
        every { currentBackStackEntry } answers { stack.lastOrNull() }
        every { previousBackStackEntry } answers { stack.getOrNull(stack.lastIndex - 1) }
        every { popBackStack() } answers { stack.removeAt(stack.lastIndex); true }
    }

    @Test
    fun `a double tap on a back button closes one screen`() {
        repeat(2) { navController.popBackStackFrom(playback) }

        assertThat(stack).containsExactly(home, settings).inOrder()
    }

    @Test
    fun `the start destination is never popped`() {
        stack.removeAt(stack.lastIndex)
        repeat(2) { navController.popBackStackFrom(settings) }
        assertThat(stack).containsExactly(home)

        var openedSidebar = 0
        navController.popBackStackFrom(home) { openedSidebar++ }

        assertThat(stack).containsExactly(home)
        assertThat(openedSidebar).isEqualTo(1)
    }

    private fun entry(entryId: String) = mockk<NavBackStackEntry> { every { id } returns entryId }
}
