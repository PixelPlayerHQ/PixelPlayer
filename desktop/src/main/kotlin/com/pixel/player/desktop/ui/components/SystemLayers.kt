package com.pixel.player.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import com.pixel.player.desktop.ui.PlaybackClock
import dev.nucleusframework.core.runtime.NativeLibraryLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/**
 * The window of a screen, for the few things in it that move as long as a song plays.
 *
 * A window that draws with Metal holds memory of the graphics driver from its first frame until a
 * second after its last one, however little it draws: 140 MB on an M5 Max, and 100 MB more after
 * every upload of a picture. So while nothing but the song moves on, the window draws nothing at all: the window server
 * moves these layers, as it does in every app made with AppKit.
 */
@Stable
class SystemLayers(
    internal val view: Long,
    /** For what has to be done after the composable that asks for it is gone. */
    internal val scope: CoroutineScope,
    /** Something of the window may lie over this place, and layers are always on top. Observed. */
    internal val isCovered: (Rect) -> Boolean,
) {
    /** The titles on screen that don't fit. */
    internal val titles = mutableStateListOf<TitleState>()
}

/** Null where there is no window of the system, as in previews. Everything is drawn by Compose then. */
val LocalSystemLayers = staticCompositionLocalOf<SystemLayers?> { null }

/** What an element looks like while it is steady. Another look gives it back to Compose until that is steady too. */
internal interface Look

/** An element on a plain [background]. */
internal data class SteadyLook(val background: Color, val color: Color, val content: Any) : Look

/** One element that Compose and the window server draw in turns. */
@Stable
internal class Handover {
    /**
     * True while the window server draws it. The element must not observe the song then, but draw
     * where it is now whenever something else makes it draw: it may be what is seen next.
     */
    var isOver by mutableStateOf(false)
        internal set
    internal var place by mutableStateOf<Rect?>(null)
        private set

    /**
     * For the element, below the layer that it draws into. What the window server shows reaches
     * [outset] pixels further on the left and on the right.
     */
    fun modifier(outset: Int): Modifier = HandoverElement(this, outset)

    /** True when that is another place than before. */
    fun moveTo(next: Rect): Boolean {
        if (next == place) return false
        place = next
        return true
    }
}

private data class HandoverElement(val handover: Handover, val outset: Int) : ModifierNodeElement<HandoverNode>() {
    override fun create() = HandoverNode(handover, outset)
    override fun update(node: HandoverNode) {
        node.handover = handover
        node.outset = outset
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "handover"
    }
}

private class HandoverNode(var handover: Handover, var outset: Int) : Modifier.Node(), LayoutAwareModifierNode, DrawModifierNode {
    override fun onPlaced(coordinates: LayoutCoordinates) {
        val element = Rect(coordinates.positionInWindow(), coordinates.size.toSize())
        val hasMoved = handover.moveTo(Rect(element.left - outset, element.top, element.right + outset, element.bottom))
        // The frame that moves it has to show it as it is now, and not as it was when the layer took over.
        if (hasMoved && handover.isOver) invalidateDraw()
    }

    override fun ContentDrawScope.draw() = drawContent()
}

/**
 * Gives an element to the window server once its [look] and place did not change for [settleMs], and
 * takes it back when they do. [look] is null while Compose has to draw it, and is observed.
 *
 * [present] fills the layer over the element. What Compose drew last stays below it, so it has to
 * cover all of that, or the element draws nothing while it is over. It may go on for as long as the
 * layer is shown. [isClocked] is for an element that follows the song when Compose draws it.
 */
@Composable
internal fun <L : Look> rememberHandover(
    clock: PlaybackClock,
    look: () -> L?,
    settleMs: Long = SETTLE_MS,
    isClocked: Boolean = true,
    present: suspend LayerScope.(L) -> Unit,
): Handover {
    val handover = remember(clock) { Handover() }
    if (isClocked && !handover.isOver) {
        DisposableEffect(clock) {
            clock.addWatcher()
            onDispose(clock::removeWatcher)
        }
    }
    val layers = LocalSystemLayers.current ?: return handover
    val density = LocalDensity.current
    val currentLook by rememberUpdatedState(look)
    val currentPresent by rememberUpdatedState(present)
    LaunchedEffect(handover, layers, density) {
        val layer = SystemLayer(layers, density, clock, handover)
        try {
            snapshotFlow {
                val place = handover.place
                if (place == null || layers.isCovered(place)) null else currentLook()?.let { it to place }
            }.collectLatest { steady ->
                layer.giveBack()
                val (look, place) = steady ?: return@collectLatest
                delay(settleMs)
                layer.take(place) { currentPresent(look) }
            }
        } finally {
            layer.close()
        }
    }
    return handover
}

/** Draws the pictures of one layer and moves them. All numbers are pixels of the layer. */
internal class LayerScope(private val root: Long, density: Density, val size: Size) : Density by density {
    private val children = ArrayList<Long>()

    /** The layer with this number in the order of its first use, below the later ones. */
    fun child(index: Int, parent: Int? = null, clips: Boolean = false): Long {
        if (index == children.size) children += LayerBridge.add(parent?.let(children::get) ?: root, clips)
        return children[index]
    }

    fun image(layer: Long, width: Int, height: Int, cap: Int = 0, draw: DrawScope.() -> Unit) {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat()), draw)
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        val pixels = checkNotNull(bitmap.asSkiaBitmap().readPixels(info, width * 4))
        bitmap.asSkiaBitmap().close()
        LayerBridge.setImage(layer, pixels, width, height, cap)
    }

    /** What lies behind the element: its whole area in [color], with [draw] on it. */
    fun base(color: Color, draw: DrawScope.() -> Unit) = image(root, size.width.toInt(), size.height.toInt()) {
        drawRect(color)
        draw()
    }
}

private class SystemLayer(
    private val layers: SystemLayers,
    private val density: Density,
    private val clock: PlaybackClock,
    private val handover: Handover,
) {
    private var root = 0L
    private var shownAt: Rect? = null

    suspend fun take(place: Rect, present: suspend LayerScope.() -> Unit) = coroutineScope {
        // All of it in one change: a layer that appears by itself is faded in with everything around it.
        LayerBridge.update {
            root = LayerBridge.attach(layers.view, density.density)
            if (root == 0L) return@coroutineScope
            val scope = LayerScope(root, density, place.size)
            // Undispatched: it comes back here as soon as it waits for something, with its pictures in place.
            launch(start = CoroutineStart.UNDISPATCHED) { scope.present() }
            LayerBridge.show(root, place.left, place.top, place.width, place.height)
        }
        shownAt = place
        handover.isOver = true
        awaitCancellation()
    }

    /** Lets Compose draw again below the layer and then takes that away, so that nothing is ever missing. */
    suspend fun giveBack() {
        if (!handover.isOver) return
        withContext(NonCancellable) {
            clock.catchUp()
            handover.isOver = false
            // The next frame draws what changed. After a rest it can still be on its way to the screen
            // when the one after it begins, so that one has to pass too.
            // An element that moved was drawn anew by the frame that moved it.
            repeat(if (handover.place == shownAt) 3 else 1) { withFrameNanos {} }
            remove()
        }
    }

    fun close() {
        clock.catchUp()
        handover.isOver = false
        if (root == 0L) return
        val gone = root
        root = 0L
        // When the frame that no longer has the element is on the screen.
        layers.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withFrameNanos {}
            } finally {
                LayerBridge.remove(gone)
            }
        }
    }

    private fun remove() {
        if (root == 0L) return
        LayerBridge.remove(root)
        root = 0L
    }
}

/** The functions of native/src/macos/layers.mm. Only on the main thread. */
internal object LayerBridge {
    init {
        check(NativeLibraryLoader.load("pixelplayer_engine", LayerBridge::class.java))
    }

    /** Everything in [block] becomes visible at once. */
    inline fun update(block: () -> Unit) {
        begin()
        try {
            block()
        } finally {
            commit()
        }
    }

    @JvmStatic external fun begin()
    @JvmStatic external fun commit()
    @JvmStatic external fun attach(view: Long, scale: Float): Long
    @JvmStatic external fun remove(root: Long)
    @JvmStatic external fun show(root: Long, x: Float, y: Float, width: Float, height: Float)
    @JvmStatic external fun add(parent: Long, clips: Boolean): Long
    @JvmStatic external fun setImage(layer: Long, pixels: ByteArray, width: Int, height: Int, cap: Int)
    @JvmStatic external fun place(
        layer: Long, x: Float, y: Float, width: Float, height: Float, toX: Float, toWidth: Float,
        seconds: Double, elapsed: Double, repeats: Boolean,
    )
    @JvmStatic external fun fadeEdges(
        layer: Long, edge: Float, fromRight: Boolean, times: FloatArray, alphas: FloatArray, seconds: Double,
    )
}

private const val SETTLE_MS = 500L
