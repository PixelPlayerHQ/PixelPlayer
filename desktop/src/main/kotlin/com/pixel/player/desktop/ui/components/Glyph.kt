package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion

/**
 * The icons of the design, on a grid of 24 units. Each path is parsed once, when it is first drawn.
 * One that [isDirected] follows the direction of reading, as an arrow back or the lines of a list do. What plays doesn't.
 */
enum class Glyph(private val data: String, private val isFilled: Boolean = false, private val isDirected: Boolean = false) {
    Logo(
        "M4.3 5.2Q5.3-.3 10 2.1L20 7.6Q24.8 10.7 20.1 14.8L9.7 22Q3.3 25.1 3 18.1Q2.6 12 4.3 5.2ZM11.2 6.5a5.75 5.75 0 1 0 5.8 5.75q0-2-1.1-3.3l-1.6 1.3a3.7 3.7 0 1 1-4-1.55v3.42a1.9 1.9 0 1 0 2.05.11V4.4l-1.15-.63Z",
        isFilled = true,
    ),
    Sidebar("M9 4v16M5.5 4h13A2.5 2.5 0 0 1 21 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 17.5v-11A2.5 2.5 0 0 1 5.5 4Z", isDirected = true),
    Back("m14.5 6-6 6 6 6", isDirected = true),
    Forward("m9.5 6 6 6-6 6", isDirected = true),
    Down("m6.5 9.5 5.5 5.5 5.5-5.5"),
    Up("m6.5 14.5 5.5-5.5 5.5 5.5"),
    Arrow("M12 4v16m-6-6 6 6 6-6"),
    Close("m6 6 12 12M6 18 18 6"),
    Add("M5 12h14M12 5v14"),
    Check("m4 12 5.3 5.3L20 6.6"),
    Search("M17.5 10.5a7 7 0 1 1-14 0 7 7 0 1 1 14 0ZM16 16l4.7 4.7"),
    Songs("M10 4.5Q10 3 11.5 3h6q1.5 0 1.5 1.5v2Q19 8 17.5 8H13v8.7a4.6 4.6 0 1 1-3-4.3Z", isFilled = true),
    Albums("M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0ZM6.6 10Q7.3 7.7 10 6.6"),
    Artists("M15.5 8a3.5 3.5 0 1 1-7 0 3.5 3.5 0 0 1 7 0ZM5 19.3C5 12.4 19 12.4 19 19.3Q19 20.5 17.8 20.5H6.2Q5 20.5 5 19.3Z"),
    Folders("M3 6.5A2 2 0 0 1 5 4.5h5L12.4 7H19a2 2 0 0 1 2 2v8.5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2ZM3 9h17"),
    AddSong("M3 5h13M3 10h10M3 15h6m8-4v10m-5-5h10", isDirected = true),
    Appearance("M12 21a9 9 0 1 1 9-9q0 3-3 3h-3q-2 0-1.5 2l.6 1q1 3-2.1 3ZM7 12h.2M9 8h.2M13 7h.2m3.8 3h.2"),
    Sun("M16.5 12a4.5 4.5 0 1 1-9 0 4.5 4.5 0 1 1 9 0ZM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"),
    Moon("M20.5 14.1A8.8 8.8 0 0 1 10 3.5a8.7 8.7 0 1 0 10.5 10.6ZM17 3v6m-3-3h6"),
    Edit("M4 16 16.5 3.5q1-1 2 0l2 2q1 1 0 2L8 20l-5 1Zm10-10 4 4"),
    Trash("M4 6h16M9 6V3h6v3m-9 0 1 13q0 2 2 2h6q2 0 2-2l1-13m-8 4v7m4-7v7"),
    Minus("M5 12h14"),
    Trend("M3 18V9m6 9V4m6 14v-6m6 6V7"),
    Fresh("M11 3H5q-2 0-2 2v14q0 2 2 2h14q2 0 2-2v-6M18 2v8m-4-4h8M7 12h6m-6 4h9"),
    Recent("M3 11a9 9 0 1 1 2 7m-2-7V5m0 6h5m4-4v5l3 2"),
    Sparkle("M12 1C14 9 15 10 23 12 15 14 14 15 12 23 10 15 9 14 1 12 9 10 10 9 12 1Z", isFilled = true),
    Heart("M12 20.5C10.5 19.3 3 14 3 9a5 5 0 0 1 9-3 5 5 0 0 1 9 3c0 5-7.5 10.3-9 11.5Z"),
    HeartFilled(
        "M12 21q-.5 0-1-.4C8.5 18.7 2 13.9 2 8.8a5.65 5.65 0 0 1 10-3.6 5.65 5.65 0 0 1 10 3.6c0 5.1-6.5 9.9-9 11.8q-.5.4-1 .4Z",
        isFilled = true,
    ),
    Computer("M4.5 17V6.5q0-2 2-2h11q2 0 2 2V17M2 19h20M5 16.5h14"),
    Settings(
        "M10.2 2.7h3.6l.65 2.53 2.27 1.32 2.52-.67 1.8 3.15L19.2 11v2.2l1.84 1.88-1.8 3.14-2.52-.68-2.27 1.32-.65 2.54h-3.6l-.65-2.54-2.27-1.32-2.52.68-1.8-3.14L4.8 13.2V11L2.96 9.03l1.8-3.15 2.52.67 2.27-1.32ZM15.3 12a3.3 3.3 0 1 1-6.6 0 3.3 3.3 0 1 1 6.6 0Z",
    ),
    Equalizer("M5 4v8m0 5v3M12 4v2m0 5v9m7-16v10m0 5v1M3 12h4v4H3zM10 6h4v4h-4zM17 14h4v4h-4z"),
    Adjust("M4 7h8m5 0h3M4 17h3m5 0h8M16.5 7a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0ZM12.5 17a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Z"),
    Mini("M5 4.5h14a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2ZM12 12h6v4.5h-6Z"),
    Expand("M14 4h6v6m0-6-6.5 6.5M10 20H4v-6m0 6 6.5-6.5"),
    Queue("M3 5h14M3 10h11M3 15h7M19 9v8.5a2.6 2.6 0 1 1-2.6-2.6H19M19 9h2.8", isDirected = true),
    Lyrics("M12 4H5a2 2 0 0 0-2 2v14l4-3h9a2 2 0 0 0 2-2v-1M7 8h4m-4 4h2m9-9v6a2 2 0 1 1-2-2h2m0-4h3"),
    Pause("M6 5.7a1.9 1.9 0 0 1 3.8 0v12.6a1.9 1.9 0 0 1-3.8 0ZM14.2 5.7a1.9 1.9 0 0 1 3.8 0v12.6a1.9 1.9 0 0 1-3.8 0Z", isFilled = true),
    Play("M6 5.7q0-3.4 3-1.8l10.4 6.3q3 1.8 0 3.6L9 20.1q-3 1.6-3-1.8Z", isFilled = true),
    Previous(
        "M4.5 5.6a1.4 1.4 0 0 1 2.8 0v12.8a1.4 1.4 0 0 1-2.8 0ZM19 6.3q0-2.7-2.4-1.2L9.2 10.6q-1.9 1.4 0 2.8l7.4 5.5Q19 20.4 19 17.7Z",
        isFilled = true,
    ),
    Next(
        "M16.7 5.6a1.4 1.4 0 0 1 2.8 0v12.8a1.4 1.4 0 0 1-2.8 0ZM5 6.3q0-2.7 2.4-1.2l7.4 5.5q1.9 1.4 0 2.8l-7.4 5.5Q5 20.4 5 17.7Z",
        isFilled = true,
    ),
    Shuffle(
        "M4 5h1.2C11 5 13 19 18.8 19H21m-3.5-3.5L21 19l-3.5 3M4 19h1.2q2.5 0 4.7-3.7M14 8.5C15.6 6 17.1 5 18.8 5H21m-3.5-3L21 5l-3.5 3.5",
    ),
    Repeat("M4 12V8a3 3 0 0 1 3-3h12m-3-3 3 3-3 3m4 4v4a3 3 0 0 1-3 3H5m3-3-3 3 3 3"),
    RepeatOne("M4 12V8a3 3 0 0 1 3-3h12m-3-3 3 3-3 3m4 4v4a3 3 0 0 1-3 3H5m3-3-3 3 3 3M11 10.6l1.4-.8v4.4"),
    More(
        "M6.6 12a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0Zm7.2 0a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0Zm7.2 0a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0Z",
        isFilled = true,
    ),
    Clock("M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 7v5l3.5 2"),
    Volume("M3 9h4l5-4v14l-5-4H3ZM15.5 9q2.5 3 0 6m3-9q5 6 0 12", isDirected = true),
    Mute("M3 9h4l5-4v14l-5-4H3ZM16.5 9.5l5 5m0-5-5 5", isDirected = true),
    Grip("M5 9.5h14M5 14.5h14"),
    Bars("M3 10v4m4.5-8v12M12 3v18m4.5-14v10m4.5-7v4"),
    Sort("M3 6h18M3 12h12M3 18h6", isDirected = true),
    Reset("M4.3 9a8 8 0 1 1 .5 7M4 4v5h5"),
    Info("M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 11v5m0-9v.2"),
    Grid("M4 4h6v6H4ZM14 4h6v6h-6ZM4 14h6v6H4ZM14 14h6v6h-6Z"),
    Server("M5 3.5h14A2 2 0 0 1 21 5.5v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2Zm0 10h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2ZM7 7h.2M7 17h.2"),
    Download("M12 4v11m-4-4 4 4 4-4M4 15v3q0 2 2 2h12q2 0 2-2v-3"),
    Saved("M12 1.7a10.3 10.3 0 1 0 0 20.6 10.3 10.3 0 1 0 0-20.6ZM11 6h2v7l3-3 1.5 1.5L12 17l-5.5-5.5L8 10l3 3Z", isFilled = true),
    Eye("M2 12Q12-3 22 12 12 27 2 12Zm13 0a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z"),
    EyeOff("M3 3l18 18M9 5.7Q16 4 22 12l-2 2.5M5 8.5 2 12q7 10 15 5M10 10q-2 5 4 4"),
    Tick("M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM8 12l3 3 5-6");

    internal val path: Path by lazy(LazyThreadSafetyMode.NONE) {
        PathParser().parsePathString(data).toPath().apply { fillType = PathFillType.EvenOdd }
    }

    /** Draws into the square of [size] pixels at [topLeft]. */
    fun DrawScope.draw(color: Color, size: Float, topLeft: Offset = Offset.Zero) {
        val scale = size / GRID
        val isMirrored = isDirected && layoutDirection.isMirrored
        withTransform({
            translate(if (isMirrored) topLeft.x + size else topLeft.x, topLeft.y)
            scale(if (isMirrored) -scale else scale, scale, Offset.Zero)
        }) {
            drawPath(path, color, style = if (isFilled) Fill else Outline)
        }
    }

    private companion object {
        const val GRID = 24f
        val Outline = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
}

/** Draws [glyph] in the middle of this element, without an element of its own. */
fun Modifier.glyph(glyph: Glyph, size: Dp, color: ColorProducer): Modifier = drawBehind {
    val side = size.toPx()
    with(glyph) { draw(color(), side, Offset((this@drawBehind.size.width - side) / 2, (this@drawBehind.size.height - side) / 2)) }
}

/** An [Icon] that dissolves into another one. */
@Composable
fun FadingIcon(glyph: Glyph, size: Dp, color: ColorProducer, modifier: Modifier = Modifier) {
    val fade = remember { GlyphFade(glyph) }
    LaunchedEffect(glyph) { fade.to(glyph) }
    Spacer(
        modifier.size(size).drawBehind {
            val side = this.size.width
            val fraction = fade.fraction.value
            val tint = color()
            if (fraction < 1f) with(fade.before) { draw(tint.copy(alpha = tint.alpha * (1f - fraction)), side) }
            with(fade.now) { draw(tint.copy(alpha = tint.alpha * fraction), side) }
        },
    )
}

private class GlyphFade(glyph: Glyph) {
    var before = glyph
        private set
    var now = glyph
        private set
    val fraction = AnimatedFloat(1f)

    suspend fun to(glyph: Glyph) {
        if (glyph == now) return
        before = now
        now = glyph
        fraction.snapTo(0f)
        fraction.animateTo(1f, Motion.fade(85))
    }
}

/** Decorative: the control around it carries the name for accessibility. */
@Composable
fun Icon(glyph: Glyph, size: Dp, color: ColorProducer, modifier: Modifier = Modifier) {
    Spacer(modifier.size(size).drawBehind { with(glyph) { draw(color(), this@drawBehind.size.width) } })
}
