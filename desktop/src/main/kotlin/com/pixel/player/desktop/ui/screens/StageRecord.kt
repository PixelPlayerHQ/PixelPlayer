package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.captionStart
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.CoverPlace
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.HeartButton
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.LeftToRight
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.PlacedCover
import com.pixel.player.desktop.ui.components.PlayingText
import com.pixel.player.desktop.ui.components.SeekBar
import com.pixel.player.desktop.ui.components.SeekBarSize
import com.pixel.player.desktop.ui.components.TimeLabel
import com.pixel.player.desktop.ui.components.ToggleIconButton
import com.pixel.player.desktop.ui.components.TransportGroup
import com.pixel.player.desktop.ui.components.TransportSizes
import com.pixel.player.desktop.ui.components.forward
import com.pixel.player.desktop.ui.components.lerp
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.rememberSongDirection
import com.pixel.player.desktop.ui.shell.QualityChip
import com.pixel.player.desktop.ui.shell.footerCover
import com.pixel.player.desktop.ui.shell.footerCoverRadius
import com.pixel.player.desktop.ui.songMenu
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The left half: the cover, which melts into the hero colour or lies on a cookie, and every control. */
@Composable
internal fun StageRecord(app: AppState, playback: PlayerState, sizes: StageSizes, door: StageDoor, modifier: Modifier) {
    val palette = LocalPalette.current
    val track = playback.current
    val side = with(LocalDensity.current) { maxOf(sizes.record, sizes.height * ART_HEIGHT).toPx().roundToInt() }
    val coverId = track?.let(app::coverOf)
    // There from the first frame on, as it comes out of the footer.
    val sleeves = remember(app) { SleeveFade(Sleeve(coverId, coverId?.let(app::knownRoundCover) == true)) }
    val start = footerCoverRadius(sizes.metrics.footerCover, sleeves.now.isRound)
    val direction = rememberSongDirection(playback)
    val forward = LocalLayoutDirection.current.forward
    val anchor = rememberAnchor()
    LaunchedEffect(coverId, track == null) { sleeves.show(app, coverId, side, direction) }
    Layout(
        content = {
            for (sleeve in listOfNotNull(sleeves.before, sleeves.now)) key(sleeve) {
                // Square ones reach both edges of their side, which they must not leave.
                val light = { sleeves.alphaOf(sleeve) }
                if (sleeve.isRound) {
                    val shift = Modifier.graphicsLayer { translationX = 12.dp.toPx() * sleeves.shiftOf(sleeve) * forward }
                    RoundSleeve(sleeve.coverId, sizes, door, light, shift.layoutId(Part.Round))
                } else {
                    SquareSleeve(sleeve.coverId, sizes, door, light, Modifier.layoutId(Part.Square))
                }
            }
            // At the end on a Mac, whose traffic lights are at the start.
            val side = if (Host.isMac) Modifier.padding(end = 22.dp) else Modifier.padding(start = captionStart(sizes.edge))
            Box(
                Modifier.layoutId(Part.Header).then(LocalWindowDrag.current).then(side),
                if (Host.isMac) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                PillButton(
                    Strings.Library,
                    app::restore,
                    ColorRole.StageText.producer(),
                    Modifier.arriving(door.header),
                    glyph = Glyph.Down,
                    fill = ColorRole.StageButton.producer(),
                )
            }
            Controls(app, playback, sizes, Modifier.arriving(door.words, door.rise), Modifier.layoutId(Part.Base).padding(horizontal = sizes.edge))
        },
        modifier = modifier.then(anchor.modifier).drawWithContent {
            if (door.room.value >= 1f) {
                drawRect(palette[ColorRole.Hero])
                drawContent()
            } else {
                clipPath(door.clip(size, anchor.bounds.topLeft, start.toPx())) {
                    drawRect(palette[ColorRole.Hero])
                    this@drawWithContent.drawContent()
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val headerHeight = sizes.header.roundToPx()
        val base = measurables.first { it.layoutId == Part.Base }.measure(Constraints(minWidth = width, maxWidth = width))
        val header = measurables.first { it.layoutId == Part.Header }.measure(Constraints.fixed(width, headerHeight))
        val baseTop = height - sizes.bottom.roundToPx() - base.height
        val clearance = (sizes.height * if (sizes.isShort) 0.02f else 0.04f).roundToPx()
        val roundHeight = (baseTop - clearance - headerHeight).coerceAtLeast(0)
        val sleevePlaceables = measurables.filter { it.layoutId == Part.Round || it.layoutId == Part.Square }.map {
            val isRound = it.layoutId == Part.Round
            it.measure(Constraints.fixed(width, if (isRound) roundHeight else (height * ART_HEIGHT).roundToInt())) to isRound
        }
        layout(width, height) {
            sleevePlaceables.forEach { (sleeve, isRound) -> sleeve.place(0, if (isRound) headerHeight else 0) }
            header.place(0, 0)
            base.place(0, baseTop)
        }
    }
}

private enum class Part { Square, Round, Header, Base }

@Immutable
private class Sleeve(val coverId: Long?, val isRound: Boolean)

/** Brings in the cover of a new song once it is decoded, over the one before. */
@Stable
private class SleeveFade(first: Sleeve) {
    var before: Sleeve? by mutableStateOf(null)
        private set
    var now: Sleeve by mutableStateOf(first)
        private set
    private val light = AnimatedFloat(1f)
    private val way = AnimatedFloat(1f)
    private var direction = 0

    suspend fun show(app: AppState, coverId: Long?, sidePx: Int, direction: Int) {
        val isRound = coverId != null && app.isRoundCover(coverId)
        if (now.coverId == coverId) {
            if (now.isRound != isRound) now = Sleeve(coverId, isRound)
            before = null
            light.snapTo(1f)
            way.snapTo(1f)
            return
        }
        // Only to have it in memory: the composable takes its own hold of it.
        if (coverId != null) app.covers.load(coverId, sidePx)?.let(app.covers::release)
        before = now
        this.direction = direction
        light.snapTo(0f)
        way.snapTo(0f)
        now = Sleeve(coverId, isRound)
        coroutineScope {
            launch { way.animateTo(1f, Motion.move(185)) }
            light.animateTo(1f, Motion.fade(165))
        }
        before = null
    }

    /** A square cover hides the one before, so that one only has to go when a round one comes. */
    fun alphaOf(sleeve: Sleeve): Float = when {
        sleeve === now -> light.value
        now.isRound -> 1f - light.value
        else -> 1f
    }

    /** From its place towards the end of a line, where the next one comes from, as a part of the whole way. */
    fun shiftOf(sleeve: Sleeve): Float = direction * if (sleeve === now) 1f - way.value else -way.value
}

/** Square and as large as its side, melting into the hero colour. */
@Composable
private fun SquareSleeve(coverId: Long?, sizes: StageSizes, door: StageDoor, light: () -> Float, modifier: Modifier) {
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    StageCover(
        coverId, sizes, door, isRound = false, anchor, light,
        modifier.drawWithCache {
            val hero = palette[ColorRole.Hero]
            val melt = Brush.verticalGradient(0.48f to hero.copy(alpha = 0f), 0.88f to hero)
            onDrawWithContent {
                drawContent()
                // Over the lower part of the picture, wherever that is.
                val picture = placeOf(door, size, anchor, sizes, isRound = false).bounds
                withTransform({
                    translate(picture.left, picture.top)
                    scale(picture.width / size.width, picture.height / size.height, Offset.Zero)
                }) { drawRect(melt, alpha = door.melt.value * light()) }
            }
        },
    )
}

/** Fills its element, or is on its way there from the footer. */
@Composable
private fun StageCover(coverId: Long?, sizes: StageSizes, door: StageDoor, isRound: Boolean, anchor: Anchor, light: () -> Float, modifier: Modifier) {
    PlacedCover(coverId, maxOf(sizes.record, sizes.height * ART_HEIGHT), sizes.metrics.footerCover, modifier.then(anchor.modifier), light) { size ->
        placeOf(door, size, anchor, sizes, isRound)
    }
}

private fun Density.placeOf(door: StageDoor, size: Size, anchor: Anchor, sizes: StageSizes, isRound: Boolean): CoverPlace {
    val end = CoverPlace(Rect(Offset.Zero, size), if (isRound) size.width / 2 else 0f)
    val from = door.from
    if (door.art.value >= 1f || from == null) return end
    val radius = footerCoverRadius(sizes.metrics.footerCover, isRound).toPx()
    return lerp(CoverPlace(from.translate(-anchor.bounds.topLeft), radius), end, door.art.value)
}

@Composable
private fun RoundSleeve(coverId: Long?, sizes: StageSizes, door: StageDoor, light: () -> Float, modifier: Modifier) {
    val palette = LocalPalette.current
    Layout(
        content = {
            Spacer(
                Modifier.drawWithCache {
                    val cookie = cookiePath(size.width)
                    onDrawBehind { drawPath(cookie, palette[ColorRole.StageAlt], alpha = door.cookie.value * light()) }
                },
            )
            StageCover(coverId, sizes, door, isRound = true, rememberAnchor(), light, Modifier)
        },
        modifier = modifier,
    ) { (cookie, photo), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        fun centred(ofHeight: Float, ofWidth: Float) = Constraints.fixed(0, 0).let {
            val side = min(height * ofHeight, width * ofWidth).roundToInt()
            Constraints.fixed(side, side)
        }
        val placeables = listOf(cookie.measure(centred(0.94f, 0.78f)), photo.measure(centred(0.82f, 0.68f)))
        layout(width, height) {
            placeables.forEach { it.place((width - it.width) / 2, (height - it.height) / 2) }
        }
    }
}

@Composable
private fun Controls(app: AppState, playback: PlayerState, sizes: StageSizes, row: Modifier, modifier: Modifier) {
    val track = playback.current
    Column(modifier) {
        // Each row by itself needs a much smaller texture for its opacity.
        Box(row) { Identity(app, track, playback, sizes) }
        LeftToRight {
            Column(row) { if (track != null) Progress(app, track, playback.isPlaying) else Spacer(Modifier.height(ProgressHeight)) }
            Transport(app, playback, sizes, row.padding(top = if (sizes.isShort) 20.dp else (sizes.height * 0.044f).coerceIn(25.dp, 57.dp)))
        }
    }
}

@Composable
private fun Progress(app: AppState, track: Track, isPlaying: Boolean) {
    val text = ColorRole.StageText.producer()
    val background = ColorRole.Hero.producer()
    SeekBar(app.clock, track.durationMs, isPlaying, text, background, Modifier.fillMaxWidth(), StageSeekBar)
    Box(Modifier.fillMaxWidth().padding(top = 5.dp)) {
        TimeLabel(app.clock, Type.LargeFigure, text, background, 72.dp, isEndAligned = false)
        // Taller than the line of the times and centred on it, without a say in its height.
        Box(Modifier.matchParentSize().wrapContentSize(unbounded = true)) {
            QualityChip(app, track, color = text, fill = ColorRole.Ink.producer(SHADE_ALPHA))
        }
        Label(Strings.time(track.durationMs), Type.LargeFigure, text, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun Identity(app: AppState, track: Track?, playback: PlayerState, sizes: StageSizes) {
    val text = ColorRole.StageText.producer()
    val action = if (sizes.isShort) 40.dp else 48.dp
    Row(
        Modifier.fillMaxWidth().padding(bottom = if (sizes.isShort) 12.dp else (sizes.height * 0.033f).coerceIn(20.dp, 46.dp)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = Type.SongTitle.copy(fontSize = (sizes.width.value * 0.028f).coerceIn(26f, 52f).sp)
        val artist = Type.FooterArtist.copy(fontSize = (sizes.width.value * 0.0163f).coerceIn(18f, 28f).sp)
        PlayingText(playback, app.clock, title, artist, text, text, Modifier.weight(1f), gap = 5.dp, isWaiting = app.isWaitingForSong)
        if (track == null) return@Row
        val library by app.library.state.collectAsState()
        val isFavorite = track.id in library.favorites
        val shade = ColorRole.Ink.producer(SHADE_ALPHA)
        HeartButton(
            isFavorite, { app.toggleFavorite(track.id) },
            size = DpSize(action, action), iconSize = 29.dp, quiet = ColorRole.StageText, saved = ColorRole.StageAccent, fill = shade,
        )
        val anchor = rememberAnchor()
        IconButton(
            Glyph.More,
            Strings.SongOptions,
            { app.menus.open(anchor.bounds, app.songMenu(listOf(track))) },
            anchor.modifier,
            DpSize(action, action),
            iconSize = 25.dp,
            color = text,
            fill = shade,
        )
    }
}

/** Shuffle, previous, play, next and repeat in the ratios 1 : 1.6 : 2.2 : 1.6 : 1. */
@Composable
private fun Transport(app: AppState, playback: PlayerState, sizes: StageSizes, modifier: Modifier) {
    val gap = 7.dp
    val unit = (sizes.record - sizes.edge * 2 - gap * 4) / 7.4f
    val icon = (sizes.width * 0.024f).coerceIn(26.dp, 38.dp)
    val isEmpty = playback.current == null
    val mode = DpSize(unit, sizes.transport)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
        ToggleIconButton(
            Glyph.Shuffle, Strings.Shuffle, playback.shuffle, { app.player.setShuffle(!playback.shuffle) },
            size = mode, iconSize = 24.dp, quiet = ColorRole.StageText, isEnabled = !isEmpty,
        )
        val transport = TransportSizes(
            skip = DpSize(unit * 1.6f, sizes.transport), play = DpSize(unit * 2.2f, sizes.transport),
            gap = gap, skipIcon = icon, playIcon = icon, pauseRadius = 22.dp, push = 12.dp,
        )
        TransportGroup(
            playback.isPlaying && !isEmpty, !isEmpty, transport,
            app.player::previous, app::togglePlay, app.player::next,
        )
        val repeat = playback.repeat
        ToggleIconButton(
            if (repeat == RepeatMode.One) Glyph.RepeatOne else Glyph.Repeat,
            Strings.repeat(repeat), repeat != RepeatMode.Off, app.player::cycleRepeat,
            size = mode, iconSize = 24.dp, quiet = ColorRole.StageText, isEnabled = !isEmpty,
        )
    }
}

/** The part of the window height that a square cover fills. */
private const val ART_HEIGHT = 0.69f
private val StageSeekBar = SeekBarSize(height = 26.dp, track = 5.dp, thumb = 15.dp, hoveredThumb = 18.dp, heldThumb = 20.dp, waveScale = 1.25f)

/** The bar and the line of times below it. */
private val ProgressHeight = StageSeekBar.height + 24.dp
