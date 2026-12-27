package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.ExpressiveNavBarPreferences
import com.pixel.player.data.preferences.NavBarStyle
import org.junit.jupiter.api.Test

class NavBarCollapseStateTest {

    private fun state(mode: NavBarCollapseMode) =
        NavBarCollapseState(mode, collapseAfterPx = 50f, expandAfterPx = 30f)

    private fun NavBarCollapseState.drag(vararg deltas: Float) = deltas.forEach { onScroll(it, isFling = false) }

    @Test
    fun `scrolling down collapses the bar only after some distance`() {
        val state = state(NavBarCollapseMode.OnScroll)
        state.drag(-20f, -20f)
        assertThat(state.isCollapsed).isFalse()
        state.drag(-20f)
        assertThat(state.isCollapsed).isTrue()
    }

    @Test
    fun `a change of direction starts the distance again`() {
        val state = state(NavBarCollapseMode.OnScroll)
        state.drag(-40f, 5f, -40f)
        assertThat(state.isCollapsed).isFalse()
    }

    @Test
    fun `scrolling up opens the bar however far the page was scrolled down`() {
        val state = state(NavBarCollapseMode.OnScroll)
        state.drag(-5000f, 20f)
        assertThat(state.isCollapsed).isTrue()
        state.drag(15f)
        assertThat(state.isCollapsed).isFalse()
    }

    @Test
    fun `a fling that still runs does not undo a tap on the pill`() {
        val state = state(NavBarCollapseMode.OnScroll)
        state.drag(-60f)
        state.expand()
        state.onScroll(-500f, isFling = true)
        assertThat(state.isCollapsed).isFalse()

        state.drag(-60f)
        assertThat(state.isCollapsed).isTrue()
    }

    @Test
    fun `another tab opens the bar and coming back to the same one keeps it`() {
        val state = state(NavBarCollapseMode.OnScroll)
        state.onTabShown("home")
        state.drag(-60f)
        state.onTabShown("home")
        assertThat(state.isCollapsed).isTrue()
        state.onTabShown("library")
        assertThat(state.isCollapsed).isFalse()
    }

    @Test
    fun `an always collapsed bar opens for a tap until the next scroll either way`() {
        val state = state(NavBarCollapseMode.Always)
        state.drag(100f)
        assertThat(state.isCollapsed).isTrue()

        state.expand()
        assertThat(state.isCollapsed).isFalse()
        state.drag(100f)
        assertThat(state.isCollapsed).isTrue()

        state.expand()
        state.drag(-100f)
        assertThat(state.isCollapsed).isTrue()
    }

    @Test
    fun `an always collapsed bar collapses again once a tab is picked`() {
        val state = state(NavBarCollapseMode.Always)
        state.expand()
        state.onTabPicked()
        assertThat(state.isCollapsed).isTrue()
    }

    @Test
    fun `without collapsing the bar ignores scrolling`() {
        val state = state(NavBarCollapseMode.Never)
        state.drag(-1000f)
        assertThat(state.isCollapsed).isFalse()
    }

    @Test
    fun `only the expressive style collapses and always wins over scrolling`() {
        val both = ExpressiveNavBarPreferences(collapseOnScroll = true, alwaysCollapsed = true)
        assertThat(NavBarCollapseMode.of(NavBarStyle.EXPRESSIVE, both)).isEqualTo(NavBarCollapseMode.Always)
        assertThat(NavBarCollapseMode.of(NavBarStyle.DEFAULT, both)).isEqualTo(NavBarCollapseMode.Never)
        assertThat(NavBarCollapseMode.of(NavBarStyle.FULL_WIDTH, both)).isEqualTo(NavBarCollapseMode.Never)
    }
}
