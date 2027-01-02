package com.pixel.player.desktop.ui.sleep

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.player.SleepTimer
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.timeOfDay
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Floating
import com.pixel.player.desktop.ui.components.FloatingMotion
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.TextInput
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.isMirrored
import com.pixel.player.desktop.ui.components.popupSurface
import com.pixel.player.desktop.ui.components.rememberFloating
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.ui.screens.SHADE_ALPHA
import com.pixel.player.desktop.ui.screens.producer
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the timer can be set to without typing. */
internal val SleepMinutes = listOf(15, 30, 45, 60)

private sealed interface Choice {
    @Immutable
    data class Minutes(val count: Int) : Choice
    data object EndOfSong : Choice
    data object Custom : Choice
}

/** The sleep timer over the button or the menu that opened it. A press outside and Escape close it. */
@Composable
fun SleepPopover(app: AppState) {
    val floating = rememberFloating(app.sleepAnchor, FloatingMotion.Popover) ?: return
    val playback by app.player.state.collectAsState()
    // What it shows stays as it is when the choice in it closes it.
    val timer = remember(floating) { arrayOf(playback.sleepTimer) }
    if (!floating.isLeaving) timer[0] = playback.sleepTimer
    Box(
        if (floating.isLeaving) Modifier.fillMaxSize() else Modifier.fillMaxSize().pointerInput(app) {
            awaitEachGesture {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.type == PointerEventType.Press && event.changes.none { it.isConsumed }) {
                    event.changes.forEach { it.consume() }
                    app.closeSleepTimer()
                }
            }
        },
    ) {
        Column(
            Modifier
                .above(floating)
                .then(floating.modifier())
                .popupSurface(26.dp)
                .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } } }
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .width(326.dp)
                .padding(start = 21.dp, end = 21.dp, top = 22.dp, bottom = 21.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { Content(app, timer[0]) }
    }
}

/** Ends where its anchor does, above it if there is room, and always inside the window. */
private fun Modifier.above(floating: Floating<Rect>) = layout { measurable, constraints ->
    val anchor = floating.value
    val margin = 8.dp.roundToPx()
    val gap = 7.dp.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val x = (if (layoutDirection.isMirrored) anchor.left.roundToInt() else anchor.right.roundToInt() - placeable.width).coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
    val over = anchor.top.roundToInt() - placeable.height - gap
    val y = if (over >= margin) over else anchor.bottom.roundToInt() + gap
    val place = IntOffset(x, y.coerceIn(margin, (constraints.maxHeight - placeable.height - margin).coerceAtLeast(margin)))
    floating.growFrom(anchor.center, IntRect(place, IntSize(placeable.width, placeable.height)))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(place) }
}

@Composable
private fun ColumnScope.Content(app: AppState, timer: SleepTimer?) {
    var choice: Choice by remember { mutableStateOf(if (timer == SleepTimer.EndOfSong) Choice.EndOfSong else Choice.Minutes(DEFAULT_MINUTES)) }
    val typed = rememberTextFieldState()
    val minutes = when (val chosen = choice) {
        is Choice.Minutes -> chosen.count
        Choice.Custom -> typed.text.toString().toIntOrNull()?.takeIf { it in 1..MAX_MINUTES }
        Choice.EndOfSong -> null
    }
    val start = {
        app.player.setSleepTimer(if (minutes == null) SleepTimer.EndOfSong else sleepIn(minutes))
        app.closeSleepTimer()
    }
    val canStart = minutes != null || choice == Choice.EndOfSong

    Sky()
    Label(Strings.SleepTimer, Type.DialogTitle.copy(fontSize = 24.sp), ColorRole.Ink, Modifier.padding(top = 9.dp).semantics { heading() })
    if (timer != null) Remaining(timer)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Row(Modifier.padding(top = if (timer != null) 13.dp else 20.dp, bottom = 10.dp), Arrangement.spacedBy(5.dp)) {
        for (count in SleepMinutes) {
            val isChosen = choice == Choice.Minutes(count)
            val color = fadingColor(if (isChosen) ColorRole.OnPrimary else ColorRole.Ink)
            Box(
                Modifier
                    .weight(1f)
                    .then(if (count == DEFAULT_MINUTES) Modifier.focusRequester(first) else Modifier)
                    .control(
                        { choice = Choice.Minutes(count) },
                        color,
                        fill = if (isChosen) ColorRole.Primary.producer() else ColorRole.Ink.producer(SHADE_ALPHA),
                        isSelected = isChosen,
                        role = Role.RadioButton,
                    )
                    .height(36.dp),
                Alignment.Center,
            ) { Label(Strings.minutes(count), if (isChosen) Type.TabSelected else Type.Tab, color) }
        }
    }
    ChoiceRow(Glyph.Songs, Strings.EndOfSong, choice == Choice.EndOfSong, { choice = Choice.EndOfSong }) {
        if (choice == Choice.EndOfSong) Icon(Glyph.Check, 18.dp, ColorRole.Primary.producer())
    }
    val field = remember { FocusRequester() }
    ChoiceRow(Glyph.Clock, Strings.CustomDuration, choice == Choice.Custom, { choice = Choice.Custom }) {
        if (choice == Choice.Custom) {
            LaunchedEffect(Unit) { field.requestFocus() }
            TextInput(
                typed,
                Strings.CustomMinutes,
                Modifier.width(62.dp),
                hint = "90",
                height = 30.dp,
                radius = 10.dp,
                padding = 10.dp,
                fill = ColorRole.Surface,
                focus = field,
                transformation = Digits,
                onEnter = { if (canStart) start() },
            )
            Label(Strings.MinutesUnit, Type.Body, ColorRole.Text)
        } else {
            Icon(Glyph.Forward, 18.dp, ColorRole.Muted.producer())
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 13.dp), Arrangement.spacedBy(8.dp)) {
        if (timer != null) {
            WideButton(Strings.CancelTimer, ColorRole.Ink, ColorRole.Ink.producer(SHADE_ALPHA), Modifier.weight(1f)) {
                app.player.setSleepTimer(null)
                app.closeSleepTimer()
            }
        }
        WideButton(Strings.StartTimer, ColorRole.OnPrimary, ColorRole.Primary.producer(), Modifier.weight(1f), canStart, start)
    }
}

/** A moon between two stars. */
@Composable
private fun Sky() {
    Box(Modifier.size(100.dp, 40.dp), Alignment.Center) {
        Icon(Glyph.Moon, 40.dp, ColorRole.Primary.producer())
        val star = ColorRole.Accent.producer()
        Icon(Glyph.Sparkle, 15.dp, star, Modifier.offset((-39).dp, 7.dp))
        Icon(Glyph.Sparkle, 11.dp, star, Modifier.offset(36.5.dp, (-7.5).dp))
    }
}

/** How long it still takes. Wakes up once a minute, and only while it is on screen. */
@Composable
private fun Remaining(timer: SleepTimer) {
    val text = when (timer) {
        SleepTimer.EndOfSong -> Strings.SleepsAtEndOfSong
        is SleepTimer.At -> {
            val leftMs by produceState(timer.timeMs - System.currentTimeMillis(), timer) {
                while (true) {
                    value = timer.timeMs - System.currentTimeMillis()
                    delay(value.coerceAtLeast(0) % MINUTE_MS + 1)
                }
            }
            val minutes = ((leftMs + MINUTE_MS - 1) / MINUTE_MS).coerceAtLeast(1)
            val end = remember(timer, appLanguage) { timeOfDay(timer.timeMs) }
            Strings.sleepsIn(minutes.toInt(), end)
        }
    }
    Label(text, Type.FormFigure, ColorRole.Text, Modifier.padding(top = 4.dp))
}

@Composable
private fun ChoiceRow(glyph: Glyph, text: String, isChosen: Boolean, onClick: () -> Unit, end: @Composable () -> Unit) {
    val ink = ColorRole.Ink.producer()
    Row(
        Modifier
            .fillMaxWidth()
            .control(onClick, ink, fill = if (isChosen) ColorRole.Ink.producer(SHADE_ALPHA) else null, isSelected = isChosen, role = Role.RadioButton, feedback = Feedback.Row)
            .height(40.dp)
            .padding(horizontal = 11.dp),
        Arrangement.spacedBy(11.dp),
        Alignment.CenterVertically,
    ) {
        Icon(glyph, 20.dp, ink)
        Label(text, Type.SettingsLabel, ink, Modifier.weight(1f))
        end()
    }
}

@Composable
private fun WideButton(
    text: String,
    color: ColorRole,
    fill: ColorProducer,
    modifier: Modifier,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    PillButton(text, onClick, color.producer(), modifier, fill = fill, height = 40.dp, isEnabled = isEnabled)
}

/** The timer that ends [minutes] from now. */
internal fun sleepIn(minutes: Int) = SleepTimer.At(System.currentTimeMillis() + minutes * MINUTE_MS)

private val Digits = InputTransformation {
    if (length > 3 || asCharSequence().any { it !in '0'..'9' }) revertAllChanges()
}

private const val DEFAULT_MINUTES = 30
private const val MAX_MINUTES = 720
private const val MINUTE_MS = 60_000L
