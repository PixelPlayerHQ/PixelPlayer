package com.pixel.player.desktop.ui.songs

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.SongSort
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor

/** The names of the columns. Without a [sort] they are plain text, and an album is in the order of its numbers. */
@Composable
internal fun SongTableHeader(columns: SongColumns, edges: IntArray, sort: SongSort?, onSort: (SongColumn) -> Unit) {
    val palette = LocalPalette.current
    Layout(
        content = {
            val cell: @Composable (SongColumn, String, String, Glyph?) -> Unit = { column, text, name, glyph ->
                val isSorted = when {
                    sort != null -> sort.column == column && !sort.isDefault
                    else -> columns.hasTrackNumbers && column == SongColumn.Added
                }
                HeaderCell(column, text, name, glyph, sort, isSorted, onSort)
            }
            cell(SongColumn.Added, Strings.Number, Strings.DateAdded, null)
            cell(SongColumn.Title, Strings.Title, Strings.Title, null)
            cell(SongColumn.Artist, Strings.Artist, Strings.Artist, null)
            if (columns.hasAlbum) cell(SongColumn.Album, Strings.Album, Strings.Album, null)
            if (columns.hasYear) cell(SongColumn.Year, Strings.Year, Strings.Year, null)
            if (columns.hasFormat) cell(SongColumn.Format, Strings.Format, Strings.Format, null)
            cell(SongColumn.Favorite, "", Strings.Favorites, Glyph.Heart)
            cell(SongColumn.Duration, "", Strings.Duration, Glyph.Clock)
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .semantics { heading() }
            .drawBehind {
                val line = 1.dp.toPx()
                drawRect(palette[ColorRole.Line], Offset(0f, size.height - line), Size(size.width, line), alpha = 0.72f)
            },
    ) { measurables, constraints ->
        val shown = buildList {
            add(NUMBER)
            add(TITLE)
            add(ARTIST)
            if (columns.hasAlbum) add(ALBUM)
            if (columns.hasYear) add(YEAR)
            if (columns.hasFormat) add(FORMAT)
            add(FAVORITE)
            add(DURATION)
        }
        val cellHeight = 29.dp.roundToPx()
        val cells = measurables.mapIndexed { index, measurable ->
            val column = shown[index]
            measurable.measure(Constraints.fixed(edges[column + 1] - edges[column], cellHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val y = (constraints.maxHeight - 1.dp.roundToPx() - cellHeight) / 2
            cells.forEachIndexed { index, cell -> cell.place(edges[shown[index]], y) }
        }
    }
}

@Composable
private fun HeaderCell(
    column: SongColumn,
    text: String,
    name: String,
    glyph: Glyph?,
    sort: SongSort?,
    isSorted: Boolean,
    onSort: (SongColumn) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val color = fadingColor(if (isSorted || isHovered) ColorRole.Primary else ColorRole.Muted)
    val arrangement = when (column) {
        SongColumn.Added, SongColumn.Favorite -> Arrangement.Center
        SongColumn.Duration -> Arrangement.End
        else -> Arrangement.Start
    }
    Row(
        Modifier
            .fillMaxSize()
            .then(
                if (sort == null) {
                    Modifier
                } else {
                    Modifier.hoverable(interactions).control(
                        { onSort(column) }, color, Strings.sortBy(name),
                        corners = HeaderCorners, isSelected = isSorted, feedback = Feedback.None,
                    )
                },
            )
            .padding(end = if (column == SongColumn.Duration) 4.dp else 0.dp),
        horizontalArrangement = arrangement,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Icon(glyph, 16.dp, color) else Label(text, Type.ColumnHeader, color)
        if (sort != null && isSorted && column != SongColumn.Favorite && column != SongColumn.Added) {
            Spacer(Modifier.size(if (glyph != null) 1.dp else 4.dp))
            val turn = animateFloatAsState(if (sort.isDescending) 0f else 180f, Motion.move(125))
            Icon(Glyph.Arrow, 14.dp, color, Modifier.graphicsLayer { rotationZ = turn.value })
        }
    }
}

private val HeaderCorners = Corners(6.dp)
