package com.pixel.player.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.LinuxHost
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.screens.headerHeight
import dev.nucleusframework.window.DecoratedWindowScope
import dev.nucleusframework.window.WindowControls
import dev.nucleusframework.window.utils.linux.rememberLinuxButtonLayout

/**
 * How far the buttons of the window reach into the header, from either edge. Windows has them on the
 * right, a Linux desktop wherever its settings say, and with a frame of the system there are none.
 * The traffic lights of a Mac have their own place in the sidebar and are not meant here.
 */
@Immutable
data class Captions(val left: Dp = 0.dp, val right: Dp = 0.dp)

val LocalCaptions = compositionLocalOf { Captions() }

/** Where the content of a header may begin and end, beside the buttons of the window or at its [usual] margin. */
@Composable
internal fun captionStart(usual: Dp): Dp = LocalCaptions.current.run { if (LocalLayoutDirection.current == LayoutDirection.Ltr) left else right }.clear(usual)

@Composable
internal fun captionEnd(usual: Dp): Dp = LocalCaptions.current.run { if (LocalLayoutDirection.current == LayoutDirection.Ltr) right else left }.clear(usual)

private fun Dp.clear(usual: Dp) = if (this > 0.dp) maxOf(usual, this + 12.dp) else usual

/** The buttons of the window over the header of what [app] shows, drawn as the system has them. */
@Composable
internal fun DecoratedWindowScope.CaptionButtons(app: AppState, metrics: WindowMetrics, hasMusic: Boolean, onPlaced: (Captions) -> Unit) {
    val isLinux = Host.current === LinuxHost
    val isOnRight = !isLinux || rememberLinuxButtonLayout().controlsOnRight
    val header = when {
        app.mode == WindowMode.Mini -> if (isLinux) 36.dp else 32.dp
        !hasMusic -> WindowMetrics.FirstRunHeader
        app.mode == WindowMode.NowPlaying -> headerHeight(metrics)
        else -> metrics.toolbar
    }
    val density = LocalDensity.current
    DisposableEffect(Unit) { onDispose { onPlaced(Captions()) } }
    Box(Modifier.fillMaxWidth().height(header)) {
        WindowControls(
            Modifier
                .align(if (isOnRight) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
                .height(if (isLinux) header else minOf(header, CAPTION_HEIGHT))
                .onSizeChanged {
                    val width = with(density) { it.width.toDp() }
                    onPlaced(if (isOnRight) Captions(right = width) else Captions(left = width))
                },
        )
    }
}

private val CAPTION_HEIGHT = 48.dp
