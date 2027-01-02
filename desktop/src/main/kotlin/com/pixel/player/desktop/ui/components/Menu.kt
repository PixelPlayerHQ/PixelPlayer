package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import kotlin.math.roundToInt

sealed interface MenuEntry {
    /** A quiet line over the items that follow it. */
    class Title(val text: String) : MenuEntry

    /** A line between two groups of items. */
    data object Divider : MenuEntry

    /**
     * [isChecked] marks the current choice, null is for what is no choice. [hint] is a short fact at
     * the end, [detail] one below. [isSource] is for one of the places that music comes from, which
     * look like the destinations in the sidebar.
     */
    class Item(
        val text: String,
        val isChecked: Boolean? = null,
        val hint: String? = null,
        val detail: String? = null,
        val glyph: Glyph? = null,
        val isSource: Boolean = false,
        val onClick: () -> Unit,
    ) : MenuEntry
}

/** The one open menu of the window: dropdowns and context menus. */
@Stable
class Menus {
    internal var current: Menu? by mutableStateOf(null)
        private set

    val isOpen get() = current != null

    /** True while the open menu belongs to what [anchor] is on. */
    fun isOpenAt(anchor: Anchor) = current?.anchor?.let { !it.isEmpty && it == anchor.bounds } == true

    private var chosenAt = 0L

    /** For what an item opens as soon as it is chosen: where its menu belonged to. */
    internal fun takeOrigin(): Offset? {
        val isFresh = System.nanoTime() - chosenAt < FRESH_NANOS
        chosenAt = 0L
        return if (isFresh) lastAnchor.center else null
    }

    internal fun choose(item: MenuEntry.Item) {
        dismiss()
        chosenAt = System.nanoTime()
        item.onClick()
    }

    /** Where the last menu was opened, for what one of its items opens. */
    var lastAnchor: Rect = Rect.Zero
        private set

    /**
     * [anchor] in root coordinates. An empty rectangle at the pointer makes a context menu. The main
     * menu of the app is wider and ends where its button does.
     */
    fun open(anchor: Rect, entries: List<MenuEntry>, isMain: Boolean = false) {
        lastAnchor = anchor
        current = Menu(anchor, entries, isMain)
    }

    fun openAt(position: Offset, entries: List<MenuEntry>) = open(Rect(position, Size.Zero), entries)

    fun dismiss() {
        current = null
    }

    internal class Menu(val anchor: Rect, val entries: List<MenuEntry>, val isMain: Boolean)

    private companion object {
        const val FRESH_NANOS = 300_000_000L
    }
}

val LocalMenus = staticCompositionLocalOf { Menus() }

/** Remembers where something is, such as a button for the menu that it opens. */
class Anchor {
    private var coordinates: LayoutCoordinates? = null
    val bounds: Rect get() = coordinates?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
    val modifier: Modifier = Modifier.onPlaced { coordinates = it }

    fun toRoot(position: Offset): Offset = coordinates?.takeIf { it.isAttached }?.localToRoot(position) ?: position
}

@Composable
fun rememberAnchor(): Anchor = remember { Anchor() }

/** Draws the open menu over everything and closes it on a press outside and on Escape. */
@Composable
fun MenuHost(menus: Menus) {
    val floating = rememberFloating(menus.current, FloatingMotion.Menu) ?: return
    Box(
        if (floating.isLeaving) Modifier.fillMaxSize() else Modifier.fillMaxSize().pointerInput(menus) {
            awaitEachGesture {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.type == PointerEventType.Press && event.changes.none { it.isConsumed }) {
                    event.changes.forEach { it.consume() }
                    menus.dismiss()
                }
            }
        },
    ) {
        MenuSurface(floating, menus::choose, menus::dismiss)
    }
}

@Composable
private fun MenuSurface(floating: Floating<Menus.Menu>, onChoose: (MenuEntry.Item) -> Unit, onDismiss: () -> Unit) {
    val menu = floating.value
    val items = remember(menu) { menu.entries.filterIsInstance<MenuEntry.Item>() }
    val requesters = remember(menu) { List(items.size) { FocusRequester() } }
    val focused = remember(menu) { intArrayOf(0) }
    val hasChecks = remember(menu) { items.any { it.isChecked != null } }
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(menu) { requesters.firstOrNull()?.requestFocus() }
    Column(
        Modifier
            .layout { measurable, constraints ->
                val margin = 8.dp.roundToPx()
                val gap = 5.dp.roundToPx()
                val placeable = measurable.measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxHeight = constraints.maxHeight * 9 / 10),
                )
                val x = (if (layoutDirection.isMirrored != menu.isMain) menu.anchor.right.roundToInt() - placeable.width else menu.anchor.left.roundToInt())
                    .coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
                val below = menu.anchor.bottom.roundToInt() + gap
                val fitsBelow = below + placeable.height + margin <= constraints.maxHeight
                val y = if (fitsBelow) below else menu.anchor.top.roundToInt() - placeable.height - gap
                val place = IntOffset(x, y.coerceAtLeast(margin))
                floating.growFrom(menu.anchor.center, IntRect(place, IntSize(placeable.width, placeable.height)))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(place) }
            }
            .then(floating.modifier(isUnrolled = !menu.anchor.isEmpty))
            .onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionDown, Key.Tab -> 1
                    Key.DirectionUp -> -1
                    Key.Escape -> 0
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                if (step == 0) {
                    onDismiss()
                } else {
                    inputMode.requestInputMode(InputMode.Keyboard)
                    focused[0] = (focused[0] + step).mod(items.size)
                    requesters[focused[0]].requestFocus()
                }
                true
            }
            .popupSurface()
            .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } } }
            .padding(6.dp)
            .width(IntrinsicSize.Max)
            .widthIn(min = if (menu.isMain) MainWidth else if (hasChecks) CheckedWidth else 178.dp, max = if (hasChecks) CheckedWidth else 328.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        menu.entries.forEach { entry ->
            when (entry) {
                is MenuEntry.Title ->
                    Label(entry.text, Type.MenuHint, ColorRole.Muted, Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                MenuEntry.Divider -> MenuDivider()
                is MenuEntry.Item -> MenuRow(
                    entry,
                    onClick = { onChoose(entry) },
                    Modifier.focusRequester(requesters[items.indexOf(entry)]),
                )
            }
        }
    }
}

@Composable
private fun MenuDivider() {
    val palette = LocalPalette.current
    Spacer(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).height(1.dp)
            .drawBehind { drawRect(palette[ColorRole.Line]) },
    )
}

@Composable
private fun MenuRow(item: MenuEntry.Item, onClick: () -> Unit, modifier: Modifier) {
    val isCurrentSource = item.isSource && item.isChecked == true
    val ink = (if (isCurrentSource) ColorRole.OnTonal else ColorRole.Ink).producer()
    Row(
        modifier
            .fillMaxWidth()
            .control(
                onClick,
                ink,
                fill = if (isCurrentSource) ColorRole.Tonal.producer() else null,
                corners = MenuItemCorners,
                isSelected = item.isChecked,
                role = Role.Button,
                feedback = Feedback.Row,
            )
            .padding(horizontal = 12.dp, vertical = if (item.isSource) 10.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(if (item.isChecked != null || item.glyph != null) 12.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.glyph != null) Icon(item.glyph, if (item.isSource) 21.dp else 18.dp, ink)
        Column(Modifier.weight(1f)) {
            Label(item.text, if (item.isSource) Type.MenuSource else Type.Menu, ink, maxLines = if (item.isSource) 1 else 2)
            if (item.detail != null) {
                Label(
                    item.detail,
                    if (item.isSource) Type.SettingsDetail else Type.MenuHint,
                    if (isCurrentSource) ink else ColorRole.Muted.producer(),
                    Modifier.padding(top = if (item.isSource) 2.dp else 0.dp),
                )
            }
        }
        if (item.hint != null) Label(item.hint, Type.MenuHint, ColorRole.Muted)
        // The room for the check is there without one too, so that a choice moves no text.
        if (item.isChecked != null) {
            Box(Modifier.size(20.dp), Alignment.Center) { if (item.isChecked) Icon(Glyph.Check, if (item.isSource) 19.dp else 17.dp, ink) }
        }
    }
}

/** The arrow of a button that opens a menu. It is turned round while that is open. [anchor] is on the button. */
@Composable
fun MenuArrow(anchor: Anchor, size: Dp, color: ColorProducer) {
    val turn = animateFloatAsState(if (LocalMenus.current.isOpenAt(anchor)) 180f else 0f, Motion.move(130))
    Icon(Glyph.Down, size, color, Modifier.graphicsLayer { rotationZ = turn.value })
}

/** The surface of menus and dialogs: fill, line and two static shadows. */
@Composable
fun Modifier.popupSurface(corner: Dp = 16.dp): Modifier {
    val palette = LocalPalette.current
    val shape = remember(corner) { RoundedCornerShape(corner) }
    return this
        .dropShadow(shape, PopupShadow)
        .dropShadow(shape, PopupEdgeShadow)
        .drawBehind {
            val radius = CornerRadius(corner.toPx())
            drawRoundRect(palette[ColorRole.Popup], cornerRadius = radius)
            val line = 1.dp.toPx()
            drawRoundRect(
                palette[ColorRole.Line],
                Offset(line / 2, line / 2),
                Size(size.width - line, size.height - line),
                CornerRadius(radius.x - line / 2),
                Stroke(line),
            )
        }
}

private val MenuItemCorners = Corners(10.dp)

/** What a menu of 240 with choices leaves for them. */
private val CheckedWidth = 228.dp

/** The main menu is 280 with its edges. */
private val MainWidth = 268.dp
private val PopupShadow = Shadow(radius = 32.dp, color = Color.Black.copy(alpha = 0.2f), offset = DpOffset(0.dp, 10.dp))
private val PopupEdgeShadow = Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.07f), offset = DpOffset(0.dp, 1.dp))
