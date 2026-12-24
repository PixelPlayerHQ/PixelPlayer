package com.pixel.player.ui.glancewidget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/*
 * What fits in a widget of a given size. The widgets draw from these, and PlayerInfoWidgets loads
 * the covers in the shapes named here before it updates them. Launchers report sizes of 0 at first,
 * so nothing here may come out at 0 or below.
 */

/** The box a cover fills. */
internal data class WidgetCoverShape(val width: Dp, val height: Dp, val cornerRadius: Dp)

private fun square(size: Dp, cornerRadius: Dp) = WidgetCoverShape(size, size, cornerRadius)

private fun pill(width: Dp, height: Dp) = WidgetCoverShape(width, height, min(width, height) / 2)

/** The covers a widget shows: the current song's, and those of the songs that follow. */
internal data class WidgetCoverShapes(val current: WidgetCoverShape?, val queue: WidgetCoverShape? = null)

private val MIN_SIDE = 16.dp

// Main widget

internal enum class PlayerWidgetLayout {
    /** One column: only the play button. */
    BUTTON,

    /** One column: the cover over one to three buttons. */
    COLUMN,

    /** The cover next to the play button. */
    COVER_ROW,

    /** Cover, title and buttons in one row. */
    TEXT_ROW,

    /** The cover over play, and previous and next below. */
    STACKED,

    /** Cover and title over the buttons. */
    MEDIUM,

    /** [MEDIUM] with a like button. */
    LARGE,

    /** [MEDIUM] with the next songs below. */
    QUEUE,
}

internal fun playerWidgetLayout(size: DpSize): PlayerWidgetLayout = when {
    size.width < 120.dp ->
        if (columnButtonCount(size.height) == 0) PlayerWidgetLayout.BUTTON else PlayerWidgetLayout.COLUMN
    size.width < 200.dp && size.height < 130.dp -> PlayerWidgetLayout.COVER_ROW
    size.width < 250.dp && size.height < 130.dp -> PlayerWidgetLayout.TEXT_ROW
    size.width < 250.dp -> PlayerWidgetLayout.STACKED
    size.height < 140.dp -> PlayerWidgetLayout.TEXT_ROW
    size.width < 300.dp || size.height < 180.dp -> PlayerWidgetLayout.MEDIUM
    size.height < 220.dp -> PlayerWidgetLayout.LARGE
    else -> PlayerWidgetLayout.QUEUE
}

internal val PLAYER_WIDGET_PADDING = 16.dp

internal val COLUMN_COVER_HEIGHT = 48.dp
internal val COLUMN_COVER_GAP = 14.dp
internal val COLUMN_BUTTON_GAP = 10.dp
private val COLUMN_MIN_BUTTON_HEIGHT = 32.dp

/** Buttons that fit under the cover of the one column widget: play, then next, then previous. */
internal fun columnButtonCount(height: Dp): Int {
    val forButtons = height - PLAYER_WIDGET_PADDING * 2 - COLUMN_COVER_HEIGHT - COLUMN_COVER_GAP
    return ((forButtons + COLUMN_BUTTON_GAP) / (COLUMN_MIN_BUTTON_HEIGHT + COLUMN_BUTTON_GAP))
        .toInt()
        .coerceIn(0, 3)
}

internal val COVER_ROW_GAP = 14.dp

/** Higher than this a single row only gets taller buttons, not more content. */
private val MAX_ROW_HEIGHT = 72.dp

internal fun widgetRowHeight(height: Dp): Dp = (height - PLAYER_WIDGET_PADDING * 2).coerceIn(MIN_SIDE, MAX_ROW_HEIGHT)

internal val ROW_BUTTON_WIDTH = 48.dp
internal val ROW_BUTTON_GAP = 10.dp
internal val ROW_COVER_GAP = 10.dp
internal val ROW_TEXT_GAP = 8.dp
private val ROW_MIN_TEXT_WIDTH = 64.dp
private val ROW_MIN_COVER = 36.dp

internal data class TextRowMetrics(val height: Dp, val cover: Dp, val showNext: Boolean)

/** The cover makes room for the title down to a point, then the next button does. */
internal fun textRowMetrics(size: DpSize): TextRowMetrics {
    val height = widgetRowHeight(size.height)
    val besidePlay = size.width - PLAYER_WIDGET_PADDING * 2 - ROW_COVER_GAP - ROW_MIN_TEXT_WIDTH - ROW_TEXT_GAP -
        ROW_BUTTON_WIDTH
    val besideBoth = besidePlay - ROW_BUTTON_GAP - ROW_BUTTON_WIDTH
    val showNext = besideBoth >= ROW_MIN_COVER
    val coverRoom = (if (showNext) besideBoth else besidePlay).coerceAtLeast(ROW_MIN_COVER)
    return TextRowMetrics(height = height, cover = min(height, coverRoom), showNext = showNext)
}

internal val STACKED_PADDING = 12.dp
internal val STACKED_GAP = 8.dp
private val STACKED_MAX_BUTTON_HEIGHT = 50.dp

internal data class StackedMetrics(val cover: WidgetCoverShape, val buttonHeight: Dp)

internal fun stackedMetrics(size: DpSize): StackedMetrics {
    val rows = size.height - STACKED_PADDING * 2 - STACKED_GAP * 2
    val buttonHeight = (rows / 3).coerceIn(MIN_SIDE, STACKED_MAX_BUTTON_HEIGHT)
    val coverWidth = (size.width - STACKED_PADDING * 2).coerceAtLeast(MIN_SIDE)
    val coverHeight = (rows - buttonHeight * 2).coerceAtLeast(MIN_SIDE)
    val radius = min(64.dp, min(coverWidth, coverHeight) / 2)
    return StackedMetrics(WidgetCoverShape(coverWidth, coverHeight, radius), buttonHeight)
}

internal val MEDIUM_GAP = 12.dp
private val MEDIUM_MIN_BUTTON_HEIGHT = 40.dp
private val MEDIUM_MAX_COVER = 80.dp

internal data class MediumMetrics(val cover: Dp, val textLines: Int)

internal fun mediumMetrics(size: DpSize): MediumMetrics {
    val cover = (size.height - PLAYER_WIDGET_PADDING * 2 - MEDIUM_GAP - MEDIUM_MIN_BUTTON_HEIGHT)
        .coerceIn(ROW_MIN_COVER, MEDIUM_MAX_COVER)
    return MediumMetrics(cover = cover, textLines = if (cover == MEDIUM_MAX_COVER) 2 else 1)
}

internal val LARGE_COVER = 64.dp

internal val QUEUE_DIVIDER_HEIGHT = 2.dp
internal val QUEUE_DIVIDER_GAP = 12.dp

/** Heights of the rows of [PlayerWidgetLayout.QUEUE]. */
internal data class QueueMetrics(
    val cover: Dp,
    val controlsGap: Dp,
    val controls: Dp,
    val queueCover: Dp,
    val titleLines: Int,
) {
    val height: Dp
        get() = PLAYER_WIDGET_PADDING * 2 + cover + controlsGap + controls +
            QUEUE_DIVIDER_HEIGHT + QUEUE_DIVIDER_GAP + queueCover
}

private val ROOMY_QUEUE =
    QueueMetrics(cover = 68.dp, controlsGap = 14.dp, controls = 56.dp, queueCover = 58.dp, titleLines = 2)
private val COMPACT_QUEUE =
    QueueMetrics(cover = 60.dp, controlsGap = 10.dp, controls = 48.dp, queueCover = 54.dp, titleLines = 1)

internal fun queueMetrics(size: DpSize): QueueMetrics =
    if (size.height >= ROOMY_QUEUE.height) ROOMY_QUEUE else COMPACT_QUEUE

internal fun playerWidgetCovers(size: DpSize): WidgetCoverShapes {
    val innerWidth = (size.width - PLAYER_WIDGET_PADDING * 2).coerceAtLeast(MIN_SIDE)
    return when (playerWidgetLayout(size)) {
        PlayerWidgetLayout.BUTTON -> WidgetCoverShapes(null)
        PlayerWidgetLayout.COLUMN -> WidgetCoverShapes(pill(innerWidth, COLUMN_COVER_HEIGHT))
        PlayerWidgetLayout.COVER_ROW -> {
            val beside = ((innerWidth - COVER_ROW_GAP) / 2).coerceAtLeast(MIN_SIDE)
            val side = min(widgetRowHeight(size.height), beside)
            WidgetCoverShapes(pill(side, side))
        }
        PlayerWidgetLayout.TEXT_ROW -> textRowMetrics(size).cover.let { WidgetCoverShapes(pill(it, it)) }
        PlayerWidgetLayout.STACKED -> WidgetCoverShapes(stackedMetrics(size).cover)
        PlayerWidgetLayout.MEDIUM -> WidgetCoverShapes(square(mediumMetrics(size).cover, 16.dp))
        PlayerWidgetLayout.LARGE -> WidgetCoverShapes(square(LARGE_COVER, 18.dp))
        PlayerWidgetLayout.QUEUE -> queueMetrics(size).let {
            WidgetCoverShapes(square(it.cover, 16.dp), queue = square(it.queueCover, 14.dp))
        }
    }
}

// Player bar

internal data class BarMetrics(val verticalPadding: Dp, val showPrevious: Boolean) {
    companion object {
        val PADDING = 16.dp
        val COVER = 44.dp
        val BUTTON = 40.dp
        val BUTTON_GAP = 6.dp
        val TEXT_GAP = 8.dp
        val MIN_TEXT_WIDTH = 48.dp
        val COVER_SHAPE = square(COVER, 16.dp)
    }
}

internal fun barMetrics(size: DpSize): BarMetrics {
    val besideAll = size.width - BarMetrics.PADDING * 2 - BarMetrics.COVER - BarMetrics.TEXT_GAP * 2 -
        BarMetrics.BUTTON * 3 - BarMetrics.BUTTON_GAP * 2
    return BarMetrics(
        verticalPadding = ((size.height - BarMetrics.COVER) / 2).coerceIn(0.dp, BarMetrics.PADDING),
        showPrevious = besideAll >= BarMetrics.MIN_TEXT_WIDTH,
    )
}

// Player controls

/** Cover and title over five buttons, or everything in one row where a wide widget is too low for two. */
internal data class ControlMetrics(
    val padding: Dp,
    val cover: Dp,
    val buttonHeight: Dp,
    val isSingleRow: Boolean,
    val titleLines: Int,
    val showArtist: Boolean,
) {
    val coverShape: WidgetCoverShape get() = square(cover, min(16.dp, cover / 3))
}

private val CONTROL_COVER = 80.dp
private val CONTROL_BUTTON_HEIGHT = 48.dp
private val CONTROL_LOW_BUTTON_HEIGHT = 40.dp
internal val CONTROL_LOW_GAP = 6.dp
private val CONTROL_SINGLE_ROW_WIDTH = 460.dp
private val CONTROL_ARTIST_MIN_HEIGHT = 36.dp

internal fun controlMetrics(size: DpSize): ControlMetrics {
    if (size.height >= 160.dp) {
        return ControlMetrics(16.dp, CONTROL_COVER, CONTROL_BUTTON_HEIGHT, false, titleLines = 2, showArtist = true)
    }
    if (size.width >= CONTROL_SINGLE_ROW_WIDTH) {
        val height = widgetRowHeight(size.height)
        return ControlMetrics(
            padding = 16.dp,
            cover = height,
            buttonHeight = min(height, CONTROL_BUTTON_HEIGHT),
            isSingleRow = true,
            titleLines = 1,
            showArtist = height >= CONTROL_ARTIST_MIN_HEIGHT,
        )
    }
    val padding = 12.dp
    val inner = size.height - padding * 2
    val buttonHeight = if (inner >= 94.dp) CONTROL_BUTTON_HEIGHT else CONTROL_LOW_BUTTON_HEIGHT
    val cover = (inner - buttonHeight - CONTROL_LOW_GAP).coerceIn(MIN_SIDE, CONTROL_COVER)
    return ControlMetrics(
        padding = padding,
        cover = cover,
        buttonHeight = buttonHeight,
        isSingleRow = false,
        titleLines = 1,
        showArtist = cover >= CONTROL_ARTIST_MIN_HEIGHT,
    )
}

// Square player

/** Side of the four cells of the square player. */
internal fun gridCellSize(size: DpSize): Dp =
    ((min(size.width, size.height) - 16.dp * 2 - GRID_GAP) / 2).coerceAtLeast(MIN_SIDE)

internal val GRID_GAP = 6.dp

internal fun gridCoverShape(size: DpSize): WidgetCoverShape = square(gridCellSize(size), 16.dp)

// Lyrics

internal val LYRICS_COVER_SHAPE = square(40.dp, 12.dp)

/** Too low for the song's row over both lines: they then stand beside the play button. */
internal fun isLyricsWidgetLow(size: DpSize): Boolean = size.height < 155.dp

internal fun showsLyricsCover(size: DpSize): Boolean = !isLyricsWidgetLow(size) || size.width >= 360.dp

// Pill

internal data class PillDimensions(val pillHeight: Dp, val circleSize: Dp, val showCover: Boolean) {
    val coverShape: WidgetCoverShape get() = pill(circleSize, circleSize)
}

/**
 * Clamps launcher-reported heights so degenerate/initial sizes never produce non-positive artwork
 * or button sizes. Where the title would not fit between the two circles, the cover goes.
 */
internal fun resolvePillDimensions(available: DpSize): PillDimensions {
    val pillHeight = available.height.coerceIn(MIN_PILL_HEIGHT, MAX_PILL_HEIGHT)
    val circleSize = (pillHeight - PILL_INSET * 2).coerceAtLeast(MIN_CIRCLE_SIZE)
    val titleWidth = available.width - PILL_INSET * 2 - circleSize * 2 - PILL_COVER_GAP - PILL_TEXT_GAP
    return PillDimensions(pillHeight, circleSize, showCover = titleWidth >= PILL_MIN_TITLE_WIDTH)
}

internal val PILL_INSET = 6.dp
internal val PILL_COVER_GAP = 10.dp
internal val PILL_TEXT_GAP = 8.dp
private val PILL_MIN_TITLE_WIDTH = 48.dp
private val MIN_PILL_HEIGHT = 36.dp
private val MAX_PILL_HEIGHT = 64.dp
private val MIN_CIRCLE_SIZE = 16.dp
