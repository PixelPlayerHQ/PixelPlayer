package com.pixel.player.desktop.ui.lyrics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.lyrics.FoundLyrics
import com.pixel.player.desktop.lyrics.LyricsAnswer
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.TextInput
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.screens.SHADE_ALPHA
import com.pixel.player.desktop.ui.screens.producer
import kotlinx.coroutines.flow.drop

/** Sizes of the search, which takes the place of the lines. */
@Immutable
data class LyricsSearchStyle(
    val top: Dp,
    val inset: Dp,
    val heading: TextUnit,
    val field: Dp,
    val submit: Dp,
    val text: TextUnit,
    /** From the field to the number of results. */
    val gap: Dp,
    val row: Dp,
    val title: TextUnit,
    val isNarrow: Boolean,
) {
    companion object {
        /** For the side panel. */
        val Panel = LyricsSearchStyle(
            top = 4.dp, inset = 16.dp, heading = 19.sp, field = 42.dp, submit = 34.dp, text = 14.sp, gap = 14.dp, row = 60.dp, title = 14.sp,
            isNarrow = true,
        )
    }
}

/** Words to look for, what LRCLIB has for them, and the button that takes one of these. */
@Composable
internal fun LyricsSearchView(app: AppState, search: LyricsSearch, style: LyricsSearchStyle) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(search) { focus.requestFocus() }
    LaunchedEffect(search) { snapshotFlow { search.text.text.toString() }.drop(1).collect { search.cancel() } }
    Column(Modifier.fillMaxSize().padding(start = style.inset, end = style.inset, top = style.top, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = if (style.isNarrow) 10.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(
                Strings.SearchLyrics,
                Type.Section.copy(fontSize = style.heading),
                ColorRole.StageText,
                Modifier.weight(1f).semantics { heading() },
            )
            IconButton(
                Glyph.Close,
                Strings.Close,
                app::closeLyricsSearch,
                size = if (style.isNarrow) DpSize(32.dp, 32.dp) else DpSize(36.dp, 36.dp),
                iconSize = 18.dp,
                color = ColorRole.StageText.producer(),
                fill = ColorRole.StageButton.producer(),
            )
        }
        TextInput(
            search.text,
            Strings.SearchLyricsHint,
            Modifier.fillMaxWidth(),
            hint = Strings.SearchLyricsHint,
            height = style.field,
            padding = if (style.isNarrow) 16.dp else 21.dp,
            endPadding = (style.field - style.submit) / 2,
            fill = ColorRole.StageButton,
            focus = focus,
            style = Type.Body.copy(fontSize = style.text),
            onEnter = search::submit,
        ) {
            IconButton(
                Glyph.Search,
                Strings.Search,
                search::submit,
                size = DpSize(style.submit, style.submit),
                color = ColorRole.OnPrimary.producer(),
                fill = ColorRole.Primary.producer(),
            )
        }
        when (val answer = search.answer) {
            null -> if (search.isSearching) Status(Strings.SearchingLyrics, style)
            LyricsAnswer.Offline -> Failure(Strings.DeviceOffline, search, style)
            LyricsAnswer.NoAnswer -> Failure(Strings.LyricsNoAnswer, search, style)
            is LyricsAnswer.Found -> if (answer.lyrics.isEmpty()) Status(Strings.NoLyricsFound, style) else Results(app, search, answer.lyrics, style)
        }
    }
}

@Composable
private fun Status(text: String, style: LyricsSearchStyle) {
    Label(
        text,
        Type.Menu,
        ColorRole.StageSub,
        Modifier.padding(start = 4.dp, top = style.gap, bottom = if (style.isNarrow) 8.dp else 13.dp).semantics { liveRegion = LiveRegionMode.Polite },
        maxLines = 3,
    )
}

@Composable
private fun Failure(text: String, search: LyricsSearch, style: LyricsSearchStyle) {
    Status(text, style)
    PillButton(Strings.TryAgain, search::submit, ColorRole.StageText.producer(), glyph = Glyph.Reset, fill = ColorRole.StageButton.producer())
}

@Composable
private fun ColumnScope.Results(app: AppState, search: LyricsSearch, lyrics: List<FoundLyrics>, style: LyricsSearchStyle) {
    Status(Strings.lyricsResults(lyrics.size), style)
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        itemsIndexed(lyrics) { index, item ->
            val corners = Corners(
                topStart = if (index == 0) OUTER else INNER,
                topEnd = if (index == 0) OUTER else INNER,
                bottomEnd = if (index == lyrics.lastIndex) OUTER else INNER,
                bottomStart = if (index == lyrics.lastIndex) OUTER else INNER,
            )
            ResultRow(item, item === search.chosen, corners, style) { search.chosen = item }
        }
    }
    val chosen = search.chosen ?: return
    PillButton(
        Strings.UseLyrics,
        { app.useLyrics(search, chosen) },
        ColorRole.OnPrimary.producer(),
        Modifier.padding(top = if (style.isNarrow) 12.dp else 22.dp).align(Alignment.End).then(if (style.isNarrow) Modifier.fillMaxWidth() else Modifier),
        glyph = Glyph.Check,
        fill = ColorRole.Primary.producer(),
        height = 42.dp,
        padding = 20.dp,
        style = Type.Action.copy(fontSize = 15.sp),
    )
}

@Composable
private fun ResultRow(item: FoundLyrics, isChosen: Boolean, corners: Corners, style: LyricsSearchStyle, onClick: () -> Unit) {
    val ink = (if (isChosen) ColorRole.OnTonal else ColorRole.StageText).producer()
    val quiet = (if (isChosen) ColorRole.OnTonal else ColorRole.StageSub).producer()
    Row(
        Modifier
            .fillMaxWidth()
            .control(
                onClick,
                ink,
                fill = (if (isChosen) ColorRole.Tonal else ColorRole.StageButton).producer(),
                corners = corners,
                isSelected = isChosen,
                role = Role.RadioButton,
                feedback = Feedback.Row,
            )
            .heightIn(min = style.row)
            .padding(horizontal = if (style.isNarrow) 12.dp else 18.dp, vertical = 8.dp),
        Arrangement.spacedBy(if (style.isNarrow) 10.dp else 15.dp),
        Alignment.CenterVertically,
    ) {
        RadioMark(isChosen, if (isChosen) ColorRole.Primary.producer() else quiet)
        Column(Modifier.weight(1f), Arrangement.spacedBy(if (style.isNarrow) 1.dp else 3.dp)) {
            NameLabel(item.title, Type.QueueItem.copy(fontSize = style.title), ink)
            NameLabel(item.artist, Type.QueueArtist.copy(fontSize = if (style.isNarrow) 12.sp else 14.sp), quiet)
        }
        if (style.isNarrow) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(Strings.time(item.durationMs), Type.SmallTime, quiet)
                Label(Strings.lyricsKind(item.isSynced), Type.MenuHint, quiet)
            }
        } else {
            Box(
                Modifier.drawBehindPill(ColorRole.StageText.producer(SHADE_ALPHA)).height(26.dp).padding(horizontal = 10.dp),
                Alignment.Center,
            ) { Label(Strings.lyricsKind(item.isSynced), Type.Quality.copy(fontSize = 12.5.sp), ink) }
            Label(Strings.time(item.durationMs), Type.FormFigure, quiet, Modifier.padding(start = 8.dp))
        }
    }
}

private fun Modifier.drawBehindPill(color: ColorProducer) = drawBehind {
    drawRoundRect(color(), cornerRadius = CornerRadius(size.height / 2))
}

@Composable
private fun RadioMark(isChosen: Boolean, color: ColorProducer) {
    Spacer(
        Modifier.size(19.dp).drawBehind {
            val line = 2.dp.toPx()
            drawCircle(color(), size.minDimension / 2 - line / 2, style = Stroke(line))
            if (isChosen) drawCircle(color(), 4.5.dp.toPx())
        },
    )
}

private val OUTER = 20.dp
private val INNER = 7.dp
