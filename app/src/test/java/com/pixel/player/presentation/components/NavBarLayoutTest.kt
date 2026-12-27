package com.pixel.player.presentation.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.NavBarStyle
import org.junit.jupiter.api.Test

class NavBarLayoutTest {

    private val expressive = NavBarLayout(style = NavBarStyle.EXPRESSIVE)

    private fun occupied(layout: NavBarLayout, rail: Boolean = false) =
        resolveNavBarOccupiedHeight(layout, systemNavBarInset = 24.dp, useNavigationRail = rail)

    @Test
    fun `the older styles keep their heights`() {
        for (style in listOf(NavBarStyle.DEFAULT, NavBarStyle.FULL_WIDTH)) {
            assertThat(occupied(NavBarLayout(style = style))).isEqualTo(114.dp)
            assertThat(occupied(NavBarLayout(style = style, compactMode = true))).isEqualTo(88.dp)
        }
        assertThat(resolveNavBarBottomGap(NavBarStyle.DEFAULT, 0.dp)).isEqualTo(0.dp)
    }

    @Test
    fun `compact mode does not change the expressive bar`() {
        assertThat(occupied(expressive)).isEqualTo(100.dp)
        assertThat(occupied(expressive.copy(compactMode = true))).isEqualTo(100.dp)
    }

    @Test
    fun `the expressive bar floats without a system inset too`() {
        assertThat(resolveNavBarBottomGap(NavBarStyle.EXPRESSIVE, 0.dp)).isGreaterThan(0.dp)
        assertThat(resolveNavBarBottomGap(NavBarStyle.EXPRESSIVE, 48.dp)).isEqualTo(48.dp)
    }

    @Test
    fun `an always collapsed bar shares its row with the mini player`() {
        val collapsed = expressive.copy(isAlwaysCollapsed = true)
        val pillAlone = occupied(collapsed)
        val withMiniPlayer = occupied(collapsed.copy(hasMiniPlayer = true)) + MiniPlayerHeight
        assertThat(pillAlone).isEqualTo(88.dp)
        assertThat(withMiniPlayer).isEqualTo(pillAlone)
    }

    @Test
    fun `the rail leaves the bottom free`() {
        assertThat(occupied(expressive, rail = true)).isEqualTo(0.dp)
    }

    @Test
    fun `a message ends up at the same place however much the page keeps free`() {
        val open = occupied(expressive)
        val always = occupied(expressive.copy(isAlwaysCollapsed = true, hasMiniPlayer = true))
        for (dock in listOf(0f, 0.5f, 1f)) {
            fun bottom(occupiedHeight: Dp) = occupiedHeight - resolveNavBarMessageDrop(
                occupiedHeight = occupiedHeight,
                openHeight = open,
                dockedDrop = ExpressiveNavBarMiniPlayerDrop,
                dockProgress = dock,
                navBarVisibility = 1f
            )
            assertThat(bottom(always).value).isWithin(0.01f).of(bottom(open).value)
        }
    }
}
