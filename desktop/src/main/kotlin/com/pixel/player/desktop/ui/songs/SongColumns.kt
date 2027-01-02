package com.pixel.player.desktop.ui.songs

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.UiSettings
import kotlin.math.roundToInt

/** Columns, row height and type of a song table for one width. A hidden column has no width. */
@Immutable
data class SongColumns(
    /** Left and right of the rows. */
    val inset: Dp,
    val row: Dp,
    val number: Dp,
    val title: Dp,
    val artist: Dp,
    val album: Dp,
    val year: Dp,
    val format: Dp,
    val favorite: Dp,
    val duration: Dp,
    val more: Dp,
    /** Zero leaves the cover out. */
    val art: Dp,
    val artGap: Dp,
    /** Kept free at the end of every text column. */
    val textEnd: Dp,
    val titleStyle: TextStyle,
    val playingTitleStyle: TextStyle,
    val textStyle: TextStyle,
    /** An album shows the track numbers of its files instead of places in the list. */
    val hasTrackNumbers: Boolean = false,
    val hasDividers: Boolean = false,
    /** Kept free in front of the numbers, for the grip of a row that can be moved. */
    val start: Dp = 0.dp,
) {
    val hasAlbum get() = album > 0.dp
    val hasYear get() = year > 0.dp
    val hasFormat get() = format > 0.dp
    val hasArt get() = art > 0.dp
    val hasGrip get() = start > 0.dp

    /** The left edge of each column and the end of the last, in pixels. */
    internal fun edges(density: Density): IntArray = with(density) {
        val widths = listOf(number, title, artist, album, year, format, favorite, duration, more)
        var end = start.toPx()
        IntArray(widths.size + 1) { index ->
            val edge = end.roundToInt()
            if (index < widths.size) end += widths[index].toPx()
            edge
        }
    }

    companion object {
        /**
         * The library table in a surface of [width], which for one frame can be too narrow for any column while
         * the window turns into the mini player. [settings] hides columns that would fit. [digits] is the
         * length of the last number.
         */
        fun songs(width: Dp, metrics: WindowMetrics, settings: UiSettings, digits: Int): SongColumns {
            val isNarrow = width <= 690.dp
            val isVeryNarrow = width <= 584.dp
            val inset = if (isVeryNarrow) 8.dp else if (metrics.isWide) 16.dp else 12.dp
            val number = maxOf(if (isNarrow) 32.dp else if (metrics.isWide) 48.dp else 40.dp, 16.dp + 8.dp * digits)
            val year = if (width <= 845.dp || !settings.showsYear) 0.dp else 64.dp
            val format = if (width <= 985.dp || !settings.showsFormat) 0.dp else 104.dp
            val favorite = if (isNarrow) 28.dp else 34.dp
            val duration = if (isNarrow) 41.dp else 47.dp
            val more = if (isNarrow) 25.dp else 30.dp
            val titleShare = if (isNarrow) 1.55f else 1.53f
            val albumShare = if (isVeryNarrow || !settings.showsAlbum) 0f else 1.16f
            val share = (width - inset * 2 - number - year - format - favorite - duration - more).coerceAtLeast(0.dp) /
                (titleShare + 1f + albumShare)
            val size = if (width <= 474.dp) 13.sp else if (isNarrow) 13.5.sp else 14.sp
            return SongColumns(
                inset = inset,
                row = if (metrics.isShort) 38.dp else if (metrics.isWide) 44.dp else 41.dp,
                number = number,
                title = share * titleShare,
                artist = share,
                album = share * albumShare,
                year = year,
                format = format,
                favorite = favorite,
                duration = duration,
                more = more,
                art = if (metrics.isWide) 32.dp else if (isVeryNarrow) 28.dp else 30.dp,
                artGap = if (isNarrow) 8.dp else 11.dp,
                textEnd = if (isNarrow) 10.dp else 14.dp,
                titleStyle = Type.RowTitle.copy(fontSize = size),
                playingTitleStyle = Type.RowTitlePlaying.copy(fontSize = size),
                textStyle = Type.RowText.copy(fontSize = size),
            )
        }

        /** A playlist: the library table with more air, and with [hasGrip] room for a grip. */
        fun playlist(width: Dp, metrics: WindowMetrics, settings: UiSettings, digits: Int, hasGrip: Boolean): SongColumns {
            val isNarrow = width < 860.dp
            val isVeryNarrow = width < 650.dp
            val library = songs(width, metrics, settings, digits)
            val inset = if (isNarrow) 9.dp else 18.dp
            val start = if (!hasGrip) 0.dp else if (isVeryNarrow) 18.dp else 23.dp
            val number = maxOf(if (isNarrow) 34.dp else 47.dp, 16.dp + 8.dp * digits)
            val more = if (isVeryNarrow) 26.dp else 38.dp
            val fixed = { columns: SongColumns -> columns.inset * 2 + columns.start + columns.number + columns.more }
            val changed = library.copy(inset = inset, start = start, number = number, more = more)
            val shares = library.title + library.artist + library.album
            val scale = if (shares > 0.dp) ((shares + fixed(library) - fixed(changed)) / shares).coerceAtLeast(0f) else 0f
            return changed.copy(
                row = if (metrics.isShort) 39.dp else 44.dp,
                title = library.title * scale,
                artist = library.artist * scale,
                album = library.album * scale,
                art = if (hasGrip) 32.dp else library.art,
            )
        }

        /** The songs of one album: no cover, album or year, since the header has them. */
        fun album(width: Dp, metrics: WindowMetrics): SongColumns {
            val isNarrow = width <= 690.dp
            val isSmall = width <= 670.dp
            val inset = if (width <= 584.dp) 8.dp else 12.dp
            val number = 64.dp
            val format = if (isNarrow) 0.dp else 140.dp
            val favorite = 34.dp
            val duration = 47.dp
            val more = 50.dp
            val share = (width - inset * 2 - number - format - favorite - duration - more).coerceAtLeast(0.dp) / 2.6f
            val titleSize = if (isSmall) 13.sp else 15.sp
            return SongColumns(
                inset = inset,
                row = if (metrics.isShort) 42.dp else 48.dp,
                number = number,
                title = share * 1.6f,
                artist = share,
                album = 0.dp,
                year = 0.dp,
                format = format,
                favorite = favorite,
                duration = duration,
                more = more,
                art = 0.dp,
                artGap = 0.dp,
                textEnd = if (isNarrow) 10.dp else 14.dp,
                titleStyle = Type.RowTitle.copy(fontSize = titleSize),
                playingTitleStyle = Type.RowTitlePlaying.copy(fontSize = titleSize),
                textStyle = Type.RowText.copy(fontSize = if (isNarrow) 13.5.sp else 14.sp),
                hasTrackNumbers = true,
                hasDividers = true,
            )
        }
    }
}
