package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.DragLabel
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.FloatingMotion
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.forward
import com.pixel.player.desktop.ui.components.fromStart
import com.pixel.player.desktop.ui.components.isMirrored
import com.pixel.player.desktop.ui.components.popupSurface
import com.pixel.player.desktop.ui.components.rememberFloating
import com.pixel.player.desktop.ui.components.veiled
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.ScreenHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The main window: sidebar and toolbar around the library surface, the side panel, the transport.
 * Each is a clipped layer, so that a hover in one repaints nothing of the others.
 */
@Composable
fun LibraryScreen(app: AppState) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val panel = app.settings.value.panel
    val contentWidth = metrics.contentWidth(isPanelOpen = panel != null)
    val well = rememberWell(metrics.sidebar, metrics.sidebar + contentWidth, isPanelOpen = panel != null)
    Box(Modifier.fillMaxSize()) {
        Sidebar(app, Modifier.size(metrics.sidebar, metrics.window.height - metrics.footer).clipToBounds())
        Toolbar(
            app,
            Modifier.offset(x = metrics.sidebar).size(metrics.window.width - metrics.sidebar - metrics.gap, metrics.toolbar).clipToBounds(),
        )
        // Its surface, which changes its width by itself: the content has the final one from the first frame on.
        Spacer(
            Modifier
                .offset(y = metrics.toolbar)
                .size(metrics.window.width, metrics.contentHeight)
                .drawBehind {
                    drawRoundRect(
                        palette[ColorRole.Surface],
                        Offset(fromStart(well.start.value.dp.toPx(), (well.end.value - well.start.value).dp.toPx()), 0f),
                        Size((well.end.value - well.start.value).dp.toPx(), size.height),
                        CornerRadius(metrics.corner.toPx()),
                    )
                },
        )
        Box(
            Modifier
                .offset(metrics.sidebar, metrics.toolbar)
                .size(contentWidth, metrics.contentHeight)
                .graphicsLayer {
                    clip = true
                    shape = WellShape(
                        metrics.corner,
                        start = (well.start.value - metrics.sidebar.value).coerceAtLeast(0f).dp,
                        end = (metrics.sidebar.value + contentWidth.value - well.end.value).coerceAtLeast(0f).dp,
                    )
                },
        ) {
            CompositionLocalProvider(LocalContentWidth provides contentWidth) { ScreenHost(app) }
        }
        SlidingPanel(
            app,
            panel,
            edge = { well.end.value.dp - (metrics.window.width - metrics.gap - metrics.panel) },
            Modifier
                .offset(metrics.window.width - metrics.gap - metrics.panel, metrics.toolbar)
                .size(metrics.panel, metrics.contentHeight),
        )
        TransportBar(
            app,
            Modifier.offset(y = metrics.window.height - metrics.footer).size(metrics.window.width, metrics.footer).clipToBounds(),
        )
        PlaybackError(app, Modifier.align(Alignment.BottomCenter).padding(bottom = metrics.footer + 16.dp))
        DragLabel(app.drag)
    }
}

/** Says for a moment which song could not be played. */
@Composable
private fun PlaybackError(app: AppState, modifier: Modifier) {
    val playback by app.player.state.collectAsState()
    var title by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playback.error) {
        title = playback.error
        delay(ERROR_MS)
        title = null
    }
    val floating = rememberFloating(title, FloatingMotion.Notice) ?: return
    val text = Strings.cannotPlay(floating.value)
    Box(modifier.then(floating.modifier()).widthIn(max = 480.dp).popupSurface().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Label(text, Type.Menu, ColorRole.Ink, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 3)
    }
}

private const val ERROR_MS = 6_000L

/** The left and the right edge of the library surface, in dp of the window, on their way to where the content is already. */
@Stable
private class Well(start: Dp, end: Dp) {
    val start = AnimatedFloat(start.value)
    val end = AnimatedFloat(end.value)
}

@Composable
private fun rememberWell(start: Dp, end: Dp, isPanelOpen: Boolean): Well {
    val metrics = LocalMetrics.current
    val well = remember { Well(start, end) }
    // The edges of a window that changes its size don't lag behind.
    val window = remember { arrayOf(metrics.window) }
    SideEffect {
        if (window[0] != metrics.window) {
            window[0] = metrics.window
            well.start.snapTo(start.value)
            well.end.snapTo(end.value)
        }
    }
    LaunchedEffect(well, start) { well.start.animateTo(start.value, Motion.move(165)) }
    LaunchedEffect(well, end) { well.end.animateTo(end.value, if (isPanelOpen) Motion.enter(185) else Motion.exit(145)) }
    return well
}

/** Rounded, without the strips at its [start] and its [end] that the surface doesn't reach yet. */
private class WellShape(private val corner: Dp, private val start: Dp, private val end: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = with(density) {
        val left = (if (layoutDirection.isMirrored) end else start).toPx()
        val right = (size.width - (if (layoutDirection.isMirrored) start else end).toPx()).coerceAtLeast(left)
        Outline.Rounded(RoundRect(left, 0f, right, size.height, CornerRadius(corner.toPx())))
    }

    override fun equals(other: Any?) = other is WellShape && corner == other.corner && start == other.start && end == other.end
    override fun hashCode() = (corner.hashCode() * 31 + start.hashCode()) * 31 + end.hashCode()
}

/** Fades and slides the panel, which begins at the [edge] of the surface beside it, from its own start on. */
@Composable
private fun SlidingPanel(app: AppState, tab: PanelTab?, edge: () -> Dp, modifier: Modifier) {
    val isOpen = tab != null
    val place = remember { AnimatedFloat(if (isOpen) 0f else 1f) }
    val light = remember { AnimatedFloat(if (isOpen) 1f else 0f) }
    var isShown by remember { mutableStateOf(isOpen) }
    if (isOpen) isShown = true
    LaunchedEffect(isOpen) {
        launch { place.animateTo(if (isOpen) 0f else 1f, if (isOpen) Motion.enter(185) else Motion.exit(145)) }
        light.animateTo(if (isOpen) 1f else 0f, Motion.fade(if (isOpen) 115 else 100))
        if (!isOpen) isShown = false
    }
    if (!isShown) return
    // While it closes, it still shows what it did.
    val last = remember { arrayOf(tab ?: PanelTab.Queue) }
    if (tab != null) last[0] = tab
    val forward = LocalLayoutDirection.current.forward
    val shell = ColorRole.Shell.producer()
    SidePanel(
        app,
        last[0],
        modifier.drawWithContent {
            val hidden = edge().toPx()
            if (hidden <= 0f) return@drawWithContent drawContent()
            val width = size.width - hidden + OPEN_FROM.toPx()
            val left = fromStart(hidden, width)
            clipRect(left, right = left + width) { this@drawWithContent.drawContent() }
        }.veiled(shell, sideways = OPEN_FROM) { light.value }.graphicsLayer {
            translationX = place.value * (if (isOpen) OPEN_FROM else CLOSE_TO).toPx() * forward
        },
    )
}

private val OPEN_FROM = 18.dp
private val CLOSE_TO = 14.dp
