package com.pixel.player.desktop.ui.songs

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Dragged
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.SongSort
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Contact
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.ListScrollbar
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.RowState
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.dimmed
import com.pixel.player.desktop.ui.components.fromStart
import com.pixel.player.desktop.ui.components.glyph
import com.pixel.player.desktop.ui.components.heart
import com.pixel.player.desktop.ui.components.opensMenu
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.rememberEntrance
import com.pixel.player.desktop.ui.components.rememberListMotion
import com.pixel.player.desktop.ui.components.rowSurface
import com.pixel.player.desktop.ui.isCommandPressed

/**
 * A table of songs: fixed header, lazy rows, selection, keyboard lead, menus and drags.
 *
 * @param sort what the header marks, null when the order is fixed, as in an album.
 * @param empty takes the place of the rows when there are none.
 * @param titleEnd comes right behind the title of the songs in [SongTableState.copies].
 */
@Composable
fun SongTable(
    app: AppState,
    table: SongTableState,
    columns: SongColumns,
    sort: SongSort?,
    onSort: (SongColumn) -> Unit,
    modifier: Modifier = Modifier,
    empty: @Composable () -> Unit = {},
    titleEnd: (@Composable (Track) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val edges = remember(columns, density) { columns.edges(density) }
    Column(modifier.padding(horizontal = columns.inset)) {
        SongTableHeader(columns, edges, sort, onSort)
        Spacer(Modifier.height(5.dp))
        DropArea(app, table, Modifier.fillMaxSize()) {
            if (table.tracks.isEmpty()) {
                empty()
            } else {
                SongRows(app, table, columns, edges, titleEnd)
            }
        }
    }
    DisposableEffect(app, table) {
        app.table = table
        onDispose { if (app.table === table) app.table = null }
    }
}

@Composable
private fun SongRows(
    app: AppState,
    table: SongTableState,
    columns: SongColumns,
    edges: IntArray,
    titleEnd: (@Composable (Track) -> Unit)?,
) {
    val library by app.library.state.collectAsState()
    val playback by app.player.state.collectAsState()
    val playingId = playback.current?.id
    val files by app.library.servers.files.collectAsState()
    val servers by app.library.servers.state.collectAsState()
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    val rowLayout = remember(edges, columns) { rowPolicy(columns, edges) }
    val motion = rememberListMotion(table.list, remember(table.tracks) { table.ids })
    val entrance = rememberEntrance(isLoaded = true)
    val surface = ColorRole.Surface.producer()
    LaunchedEffect(table) { table.light() }
    LaunchedEffect(table, playingId) { table.playing.moveTo(playingId, Motion.fade(85)) }
    val dragged = (app.drag.dragged as? Dragged.Songs)?.takeIf { it.table === table }?.rows.orEmpty()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .then(motion.list(surface))
                .then(anchor.modifier)
                .semantics {
                    contentDescription = Strings.Songs
                    collectionInfo = CollectionInfo(table.tracks.size, 1)
                }
                .pointerInput(table) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            table.pointerY = when (event.type) {
                                PointerEventType.Exit -> SongTableState.OUTSIDE
                                else -> event.changes.first().position.y
                            }
                        }
                    }
                }
                .pointerInput(table) {
                    var lastClick = -1
                    var lastClickAt = 0L
                    awaitEachGesture {
                        val press = awaitPointerEvent()
                        val down = press.changes.first()
                        if (press.type != PointerEventType.Press || down.isConsumed) return@awaitEachGesture
                        val index = table.indexAt(down.position.y)
                        if (index < 0) {
                            app.selection.clear()
                            return@awaitEachGesture
                        }
                        if (press.opensMenu) {
                            down.consume()
                            if (!table.isSelected(index)) table.select(index, isRange = false, isToggle = false)
                            app.menus.openAt(anchor.toRoot(down.position), table.menuFor(index))
                            return@awaitEachGesture
                        }
                        if (!press.buttons.isPrimaryPressed) return@awaitEachGesture
                        down.consume()
                        val isRange = press.keyboardModifiers.isShiftPressed
                        val isToggle = press.keyboardModifiers.isCommandPressed
                        val isPlain = !isRange && !isToggle
                        // A press on a selected row may begin a drag of all of them, so the click decides.
                        val isLater = isPlain && table.isSelected(index)
                        if (!isLater) table.select(index, isRange, isToggle)
                        var isDragging = false
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                            if (!isDragging && (change.position - down.position).getDistance() > DRAG_SLOP.toPx()) {
                                isDragging = true
                                app.drag.start(Dragged.Songs(table.affectedBy(index), table, table.rowsAffectedBy(index)), anchor.toRoot(change.position))
                            }
                            if (isDragging) {
                                change.consume()
                                app.drag.moveTo(anchor.toRoot(change.position))
                            }
                            if (change.changedToUpIgnoreConsumed()) break
                            if (!change.pressed) break
                        }
                        if (isDragging) {
                            app.drag.drop()
                            return@awaitEachGesture
                        }
                        if (isLater) table.select(index, isRange = false, isToggle = false)
                        val isDouble = isPlain && index == lastClick &&
                            down.uptimeMillis - lastClickAt < viewConfiguration.doubleTapTimeoutMillis
                        if (isDouble) table.play(index)
                        lastClick = if (isDouble) -1 else index
                        lastClickAt = down.uptimeMillis
                    }
                },
            table.list,
            contentPadding = PaddingValues(bottom = EndSpace),
        ) {
            itemsIndexed(table.tracks, key = { index, _ -> table.rowAt(index)!! }, contentType = { _, _ -> 0 }) { index, track ->
                SongRow(
                    app, table, columns, rowLayout, palette, track, index,
                    row = table.rowAt(index)!!,
                    isPlaying = table.isPlaying(track, playingId),
                    isPaused = !playback.isPlaying,
                    isFavorite = track.id in library.favorites,
                    isDownloaded = track.id in files.downloaded,
                    isPlayable = remember(track, files, servers) { app.servers.isPlayable(track) },
                    titleEnd = if (track.id in table.copies) titleEnd else null,
                    modifier = motion.row(this).then(entrance.row(index, surface)).then(if (table.rowAt(index) in dragged) app.drag.source(surface) else Modifier),
                )
            }
        }
        ListScrollbar(table.list, Modifier.align(Alignment.CenterEnd).padding(bottom = EndSpace))
    }
}

private class SongRowState(
    private val app: AppState,
    private val table: SongTableState,
    private val palette: Palette,
    private val track: Track,
    private val id: Long,
    private val index: Int,
    private val isPlaying: Boolean,
) : RowState {
    override val hover get() = table.hover.of { it == index }
    override val selection get() = table.picked.of { id in it }
    val isSelected get() = id in app.selection
    override val isLead get() = app.selection.lead == id
    override val joinsAbove get() = table.isSelected(index - 1)
    override val joinsBelow get() = table.isSelected(index + 1)

    /** How much of the bars is there, and of the number in whose place they are. */
    val bars get() = table.playing.of { table.isPlaying(track, it) } * (1f - hover)
    val number = ColorProducer { palette[ColorRole.Muted].let { it.copy(alpha = it.alpha * (1f - hover - bars).coerceAtLeast(0f)) } }

    /** What only shows with the pointer on the row, or with the keyboard on itself: then there is no such light. */
    val quiet = ColorProducer { palette[ColorRole.Text].faded() }
    val more = ColorProducer { text().faded() }

    private fun Color.faded() = hover.let { if (it > 0f) copy(alpha = alpha * it) else this }

    val title = ColorProducer { palette[if (isPlaying) ColorRole.Primary else ColorRole.Ink] }
    val text = ColorProducer {
        palette[if (isSelected) ColorRole.Ink else if (isPlaying) ColorRole.Primary else ColorRole.Text]
    }
}

@Composable
private fun SongRow(
    app: AppState,
    table: SongTableState,
    columns: SongColumns,
    layout: MeasurePolicy,
    palette: Palette,
    track: Track,
    index: Int,
    row: Long,
    isPlaying: Boolean,
    isPaused: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    isPlayable: Boolean,
    titleEnd: (@Composable (Track) -> Unit)?,
    modifier: Modifier,
) {
    val state = remember(table, palette, track, row, index, isPlaying) {
        SongRowState(app, table, palette, track, row, index, isPlaying)
    }
    val heart = remember { Contact() }
    Layout(
        content = {
            Box(
                Modifier
                    .control(
                        onClick = { if (isPlaying) app.player.togglePlay() else table.play(index) },
                        foreground = state.text,
                        label = if (isPlaying && !isPaused) Strings.Pause else Strings.Play,
                        feedback = Feedback.None,
                    )
                    .drawWithContent {
                        val hover = state.hover
                        if (hover > 0f) {
                            with(if (isPlaying && !isPaused) Glyph.Pause else Glyph.Play) {
                                val side = 17.dp.toPx()
                                draw(palette[ColorRole.Ink].copy(alpha = hover), side, Offset((size.width - side) / 2, (size.height - side) / 2))
                            }
                        }
                        val bars = state.bars
                        if (bars > 0f) drawBars(palette[ColorRole.Primary].copy(alpha = bars))
                        if (hover + bars < 1f) drawContent()
                    },
                Alignment.Center,
            ) {
                val number = if (columns.hasTrackNumbers) track.trackNumber else index + 1
                Label(number.toString(), Type.RowFigure, state.number)
            }
            if (columns.hasArt) Cover(app.coverOf(track), columns.art, 6.dp, Modifier.size(columns.art))
            val titleStyle = if (isPlaying) columns.playingTitleStyle else columns.titleStyle
            if (titleEnd == null && !isDownloaded) {
                NameLabel(track.title, titleStyle, state.title)
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (columns.textEnd < 14.dp) 8.dp else 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NameLabel(track.title, titleStyle, state.title, Modifier.weight(1f, fill = false))
                    if (isDownloaded) Icon(Glyph.Saved, 16.dp, ColorRole.Primary.producer(), Modifier.semantics { contentDescription = Strings.Downloaded })
                    titleEnd?.invoke(track)
                }
            }
            NameLabel(Strings.artist(track), columns.textStyle, state.text)
            if (columns.hasAlbum) NameLabel(track.album, columns.textStyle, state.text)
            if (columns.hasYear) Label(Strings.year(track.year), Type.RowFigure, state.text)
            if (columns.hasFormat) Label(Strings.quality(track.format), Type.RowFormat, state.text)
            Box(
                Modifier
                    .size(28.dp)
                    .control(
                        onClick = { app.toggleFavorite(track.id) },
                        foreground = state.quiet,
                        label = if (isFavorite) Strings.RemoveFromFavorites else Strings.AddToFavorites,
                        isRevealed = { isFavorite || state.hover > 0f },
                        feedback = Feedback.Icon,
                        contact = heart,
                    )
                    .heart(isFavorite, 16.dp, state.quiet, palette.producer(ColorRole.Accent), heart),
            )
            Label(Strings.time(track.durationMs), Type.RowFigure, state.text)
            MoreButton(app, table, state, index)
        },
        modifier = modifier
            .fillMaxWidth()
            .height(columns.row)
            .semantics {
                selected = state.isSelected
                onClick(Strings.Play) {
                    table.play(index)
                    true
                }
            }
            .then(if (isPlayable) Modifier else Modifier.dimmed(true))
            .rowSurface(state, palette)
            .then(if (columns.hasGrip) Modifier.grip(columns, palette) else Modifier)
            .then(if (columns.hasDividers && index < table.tracks.lastIndex) Modifier.divider(palette) else Modifier),
        measurePolicy = layout,
    )
}

@Composable
private fun MoreButton(app: AppState, table: SongTableState, row: SongRowState, index: Int) {
    val anchor = rememberAnchor()
    Box(
        anchor.modifier
            .size(28.dp)
            .control(
                onClick = {
                    if (!table.isSelected(index)) table.select(index, isRange = false, isToggle = false)
                    app.menus.open(anchor.bounds, table.menuFor(index))
                },
                foreground = row.more,
                label = Strings.SongOptions,
                isRevealed = { row.hover > 0f },
                feedback = Feedback.Icon,
            )
            .glyph(Glyph.More, 17.dp, row.more),
    )
}

private fun Modifier.grip(columns: SongColumns, palette: Palette) = drawBehind {
    val side = 17.dp.toPx()
    val left = if (columns.start < 23.dp) 2.dp else 6.dp
    with(Glyph.Grip) { draw(palette[ColorRole.Muted], side, Offset(fromStart(left.toPx(), side), (this@drawBehind.size.height - side) / 2)) }
}

private fun Modifier.divider(palette: Palette) = drawBehind {
    val line = 1.dp.toPx()
    drawRect(palette[ColorRole.Ink], Offset(0f, size.height - line), Size(size.width, line), alpha = 0.08f)
}

/** Places the parts of a row in the order in which [SongRow] emits them. */
private fun rowPolicy(columns: SongColumns, edges: IntArray) = MeasurePolicy { measurables, constraints ->
    val height = constraints.maxHeight
    val textEnd = columns.textEnd.roundToPx()
    val timeEnd = 4.dp.roundToPx()
    val placeables = arrayOfNulls<Placeable>(measurables.size)
    val lefts = IntArray(measurables.size)
    var next = 0
    fun width(column: Int) = edges[column + 1] - edges[column]
    fun place(x: Int, childConstraints: Constraints): Placeable {
        val placeable = measurables[next].measure(childConstraints)
        placeables[next] = placeable
        lefts[next++] = x
        return placeable
    }
    fun text(column: Int, start: Int = 0) =
        place(edges[column] + start, Constraints(maxWidth = (width(column) - start - textEnd).coerceAtLeast(0)))
    fun centred(column: Int) {
        val placeable = place(0, Constraints())
        lefts[next - 1] = edges[column] + (width(column) - placeable.width) / 2
    }

    place(edges[NUMBER], Constraints.fixed(width(NUMBER), 30.dp.roundToPx()))
    var titleStart = 0
    if (columns.hasArt) {
        place(edges[TITLE], Constraints())
        titleStart = columns.art.roundToPx() + columns.artGap.roundToPx()
    }
    text(TITLE, titleStart)
    text(ARTIST)
    if (columns.hasAlbum) text(ALBUM)
    if (columns.hasYear) text(YEAR)
    if (columns.hasFormat) text(FORMAT)
    centred(FAVORITE)
    val time = place(0, Constraints())
    lefts[next - 1] = edges[DURATION + 1] - timeEnd - time.width
    centred(MORE)

    layout(constraints.maxWidth, height) {
        for (index in placeables.indices) {
            val placeable = placeables[index] ?: continue
            placeable.placeRelative(lefts[index], (height - placeable.height) / 2)
        }
    }
}

/** Four still bars in place of the number of the playing song. */
private fun DrawScope.drawBars(color: Color) {
    val width = 2.5.dp.toPx()
    val gap = 2.dp.toPx()
    var x = (size.width - width * BarHeights.size - gap * (BarHeights.size - 1)) / 2
    for (height in BarHeights) {
        val bar = height * density
        drawRoundRect(color, Offset(x, (size.height - bar) / 2), Size(width, bar), CornerRadius(width / 2))
        x += width + gap
    }
}

private val BarHeights = floatArrayOf(8f, 15f, 11f, 5f)
internal const val NUMBER = 0
internal const val TITLE = 1
internal const val ARTIST = 2
internal const val ALBUM = 3
internal const val YEAR = 4
internal const val FORMAT = 5
internal const val FAVORITE = 6
internal const val DURATION = 7
internal const val MORE = 8
private val DRAG_SLOP = 4.dp

/** After the last row. */
private val EndSpace = 9.dp
