package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One cover that two pages share: it flies from its place on the one to its place on the other, while
 * neither of them draws its own. Both pages mark theirs with [coverSpot].
 */
@Stable
class CoverFlight {
    internal val spots = mutableStateMapOf<Any, CoverSpotNode>()
    internal var flight: Flight? by mutableStateOf(null)
        private set

    /** Starts when the cover at [from] is on screen. False when there is nothing to fly. */
    fun start(from: Any, to: Any, trackId: Long?, isBack: Boolean): Boolean {
        val running = flight
        val spot = spots[from]
        if (trackId == null || Motion.isReduced) return false
        val start = when {
            // Turned round on its way: from where it is.
            running != null && running.trackId == trackId -> running.shown
            spot != null && spot.isVisible -> spot.place
            else -> null
        } ?: return false
        flight = Flight(from, to, trackId, isBack, start, spot?.sidePx ?: 0, if (running == null) spot?.visible else null)
        return true
    }

    fun isOnWayTo(key: Any): Boolean = flight?.to == key

    internal fun end(flight: Flight) {
        if (this.flight === flight) this.flight = null
    }

    internal fun hides(key: Any): Boolean = flight.let { it != null && (it.from == key || it.to == key) }
}

internal class Flight(
    val from: Any,
    val to: Any,
    val trackId: Long,
    val isBack: Boolean,
    val start: CoverPlace,
    /** What its picture was loaded for. */
    val sidePx: Int,
    /** The part of it that was visible, when it was cut off at the edge of a list. */
    val clip: Rect?,
) {
    /** In pixels of the window. */
    var shown: CoverPlace = start
    val way = AnimatedFloat(0f)
    val lift = AnimatedFloat(0f)
    val light = AnimatedFloat(1f)
}

val LocalCoverFlight = staticCompositionLocalOf { CoverFlight() }

/** Marks the cover that this draws as the one called [key]. [side] is what it was loaded for, and [radius] that of its corners now. */
fun Modifier.coverSpot(flight: CoverFlight, key: Any, side: Dp, radius: () -> Dp): Modifier = this then CoverSpotElement(flight, key, side, radius)

private data class CoverSpotElement(val flight: CoverFlight, val key: Any, val side: Dp, val radius: () -> Dp) : ModifierNodeElement<CoverSpotNode>() {
    override fun create() = CoverSpotNode(flight, key, side, radius)
    override fun update(node: CoverSpotNode) = node.update(key, side, radius)
    override fun InspectorInfo.inspectableProperties() {
        name = "coverSpot"
    }
}

internal class CoverSpotNode(private val flight: CoverFlight, private var key: Any, private var side: Dp, private var radius: () -> Dp) :
    Modifier.Node(),
    LayoutAwareModifierNode,
    DrawModifierNode {
    private var coordinates: LayoutCoordinates? = null

    /** The whole cover, also where a list cuts it off. */
    val place: CoverPlace?
        get() {
            val coordinates = coordinates?.takeIf { it.isAttached } ?: return null
            return CoverPlace(coordinates.boundsInWindow(clipBounds = false), with(requireDensity()) { radius().toPx() })
        }
    val visible: Rect? get() = coordinates?.takeIf { it.isAttached }?.boundsInWindow()
    val isVisible: Boolean get() = visible?.isEmpty == false

    val sidePx: Int get() = with(requireDensity()) { side.toPx().roundToInt() }

    fun update(key: Any, side: Dp, radius: () -> Dp) {
        this.side = side
        this.radius = radius
        if (this.key == key) return
        forget()
        this.key = key
        if (coordinates != null) flight.spots[key] = this
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        if (flight.spots[key] !== this) flight.spots[key] = this
    }

    override fun onDetach() {
        forget()
        coordinates = null
    }

    private fun forget() {
        if (flight.spots[key] === this) flight.spots -= key
    }

    override fun ContentDrawScope.draw() {
        if (!flight.hides(key)) drawContent()
    }
}

/** Draws the cover on its way, over the pages. */
@Composable
fun CoverFlightHost(host: CoverFlight, modifier: Modifier = Modifier) {
    val flight = host.flight ?: return
    val covers = LocalCovers.current
    val pictures = remember(flight.trackId) { FlightPictures(covers, covers.cached(flight.trackId, flight.sidePx)) }
    DisposableEffect(pictures) { onDispose(pictures::close) }
    var origin by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(flight, pictures) {
        coroutineScope {
            val target = withTimeoutOrNull(WAIT_MS) { snapshotFlow { host.spots[flight.to]?.takeIf { it.isVisible } }.first { it != null } }
            if (target == null) {
                flight.light.animateTo(0f, Motion.fade(80))
            } else {
                if (!flight.isBack) launch { pictures.load(flight.trackId, target.sidePx) }
                if (!flight.isBack) launch {
                    flight.lift.animateTo(1f, Motion.enter(35))
                    flight.lift.animateTo(0f, Motion.land)
                }
                flight.way.animateTo(1f, Motion.move(if (flight.isBack) 225 else 265))
            }
        }
        host.end(flight)
    }
    Spacer(
        modifier.fillMaxSize().onPlaced { origin = it.boundsInWindow(clipBounds = false) }.drawBehind {
            val from = origin ?: return@drawBehind
            val end = host.spots[flight.to]?.place ?: flight.start
            val now = lerp(flight.start, end, flight.way.value).let { it.copy(bounds = it.bounds.translate(0f, -LIFT.toPx() * flight.lift.value)) }
            flight.shown = now
            val here = now.copy(bounds = now.bounds.translate(-from.left, -from.top))
            val clip = flight.clip
            if (clip == null || flight.way.value >= 1f) {
                with(pictures) { draw(here, flight.light.value) }
            } else {
                // What a list cut off comes out from behind its edge on the way.
                val part = lerp(clip, end.bounds, flight.way.value).translate(-from.left, -from.top)
                val room = LIFT.toPx()
                clipRect(part.left, part.top - room, part.right, part.bottom + room) { with(pictures) { draw(here, flight.light.value) } }
            }
        },
    )
}

/** The picture in the size that was on screen, and the larger one as soon as it is there. */
@Stable
private class FlightPictures(private val covers: Covers, private val small: ImageBitmap?) {
    private var large: ImageBitmap? by mutableStateOf(null)
    private val sharp = AnimatedFloat(0f)
    private val smallBrush = CoverBrush()
    private val largeBrush = CoverBrush()
    private var isClosed = false

    suspend fun load(trackId: Long, sidePx: Int) {
        if (large != null) return
        val loaded = covers.load(trackId, sidePx) ?: return
        if (isClosed) return covers.release(loaded)
        large = loaded
        if (small == null) sharp.snapTo(1f) else sharp.animateTo(1f, Motion.fade(80))
    }

    fun DrawScope.draw(place: CoverPlace, alpha: Float) {
        val corner = CornerRadius(place.radius.coerceAtMost(place.bounds.minDimension / 2))
        if (sharp.value < 1f) smallBrush.of(small, place)?.let { drawRoundRect(it, place.bounds.topLeft, place.bounds.size, corner, alpha) }
        if (sharp.value > 0f) largeBrush.of(large, place)?.let { drawRoundRect(it, place.bounds.topLeft, place.bounds.size, corner, alpha * sharp.value) }
    }

    fun close() {
        isClosed = true
        smallBrush.close()
        largeBrush.close()
        small?.let(covers::release)
        large?.let(covers::release)
    }
}

/** For the page that it flies to, which may have to read its content first. */
private const val WAIT_MS = 120L
private val LIFT = 2.dp
