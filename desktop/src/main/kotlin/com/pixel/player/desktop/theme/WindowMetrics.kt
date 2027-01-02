package com.pixel.player.desktop.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/** The regions of the window for its size: the geometry table of the design. */
@Immutable
data class WindowMetrics(
    val window: DpSize,
    val sidebar: Dp,
    val panel: Dp,
    val gap: Dp,
    val corner: Dp,
    val toolbar: Dp,
    val footer: Dp,
    val isCollapsed: Boolean,
) {
    val isWide get() = window.width >= 1500.dp
    /** Up to 1130 wide. Also true when [isNarrow]. */
    val isMedium get() = window.width <= 1130.dp
    val isNarrow get() = window.width <= 975.dp
    val isShort get() = window.height <= 750.dp
    val isVeryShort get() = window.height <= 645.dp

    val contentHeight get() = window.height - toolbar - footer

    /** The library surface. It gives up this width for the panel. */
    fun contentWidth(isPanelOpen: Boolean): Dp =
        if (isPanelOpen) window.width - sidebar - panel - gap * 2 else window.width - sidebar - gap

    companion object {
        val MinWindow = DpSize(900.dp, 600.dp)
        val DefaultWindow = DpSize(1280.dp, 820.dp)
        val MiniWindow = DpSize(408.dp, 148.dp)
        /** Kept free for the traffic lights of a Mac in every mode. */
        val TrafficLights = DpSize(78.dp, 52.dp)
        val FirstRunHeader = 72.dp

        fun of(window: DpSize, isSidebarCollapsed: Boolean): WindowMetrics {
            val width = window.width
            val isShort = window.height <= 750.dp
            val isWide = width >= 1500.dp
            return WindowMetrics(
                window = window,
                sidebar = when {
                    isSidebarCollapsed -> 80.dp
                    width <= 975.dp -> 165.dp
                    width <= 1130.dp -> 181.dp
                    else -> (width * 0.166f).coerceIn(200.dp, 244.dp)
                },
                panel = when {
                    width <= 975.dp -> 232.dp
                    width <= 1130.dp -> 255.dp
                    else -> (width * 0.24f).coerceIn(282.dp, 368.dp)
                },
                gap = when {
                    width <= 975.dp -> 8.dp
                    width <= 1130.dp -> 10.dp
                    isWide -> 16.dp
                    else -> 12.dp
                },
                corner = when {
                    width <= 1130.dp -> 21.dp
                    isWide -> 28.dp
                    else -> 24.dp
                },
                toolbar = when {
                    isShort -> 54.dp
                    width <= 975.dp -> 56.dp
                    isWide -> 70.dp
                    else -> 62.dp
                },
                footer = when {
                    isShort -> 86.dp
                    width <= 975.dp -> 88.dp
                    isWide -> 114.dp
                    else -> 102.dp
                },
                isCollapsed = isSidebarCollapsed,
            )
        }
    }
}

val LocalMetrics = staticCompositionLocalOf<WindowMetrics> { error("No window metrics") }
