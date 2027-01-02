package com.pixel.player.desktop.ui.lyrics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.Swap
import com.pixel.player.desktop.ui.components.SwapMotion
import com.pixel.player.desktop.ui.components.appearing
import com.pixel.player.desktop.ui.components.fadingColor

/** [background] is what lies under the lyrics: the lines fade into it at both ends. */
@Immutable
data class LyricsStyle(
    val fontSize: TextUnit,
    val inset: Dp,
    val linePadding: Dp,
    val background: ColorRole,
    /** With the button that follows the song below the lines. */
    val hasButton: Boolean,
    val search: LyricsSearchStyle,
) {
    /** From a line at rest to the current one. */
    internal val weights: List<TextStyle> = List(WEIGHT_STEPS + 1) { step ->
        Type.lyric(RESTING_WEIGHT + (CURRENT_WEIGHT - RESTING_WEIGHT) * step / WEIGHT_STEPS).copy(fontSize = fontSize)
    }

    companion object {
        internal const val WEIGHT_STEPS = 8
        private const val RESTING_WEIGHT = 560
        private const val CURRENT_WEIGHT = 780

        /** For the side panel. */
        val Panel = LyricsStyle(
            fontSize = 19.sp,
            inset = 20.dp,
            linePadding = 11.dp,
            background = ColorRole.Dock,
            hasButton = true,
            search = LyricsSearchStyle.Panel,
        )
    }
}

/** The lines of a song. With times they follow it, and a click on one goes there. A search for others takes their place. */
@Composable
fun LyricsView(app: AppState, lyrics: LyricsState, style: LyricsStyle, modifier: Modifier = Modifier) {
    val search = app.lyricsSearch?.takeIf { it.track.id == lyrics.track?.id }
    val body = when {
        search != null -> Body.Search
        lyrics.isSearching -> Body.Waiting
        lyrics.isLoading -> Body.Loading
        lyrics.isEmpty -> Body.Nothing
        else -> Body.Lines
    }
    Column(modifier) {
        Swap(Shown(body, lyrics, search), { _, _ -> SwapMotion.Results }, Modifier.weight(1f).fillMaxWidth(), ground = style.background) { shown ->
            when (shown.body) {
                Body.Search -> shown.search?.let { LyricsSearchView(app, it, style.search) }
                Body.Waiting -> Message(Strings.SearchingLyrics, style.background)
                Body.Loading -> Unit
                Body.Nothing -> NoLyrics(app, shown.lyrics.track, style.background)
                Body.Lines -> if (shown.lyrics.isSynced) SyncedLines(app, shown.lyrics, style) else PlainLines(shown.lyrics, style)
            }
        }
        if (style.hasButton && lyrics.isSynced && search == null) {
            FollowButton(lyrics, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 14.dp))
        }
    }
}

private enum class Body { Search, Waiting, Loading, Nothing, Lines }

/** What fades out keeps what it showed. */
private data class Shown(val body: Body, val lyrics: LyricsState, val search: LyricsSearch?)

@Composable
private fun Message(text: String, ground: ColorRole, actions: @Composable () -> Unit = {}) {
    val color = ColorRole.StageSub.producer()
    Column(
        Modifier.fillMaxSize().then(appearing(ground)).padding(horizontal = 16.dp),
        Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(Glyph.Lyrics, 30.dp, color)
        Label(text, Type.StageMessage, color, maxLines = 2)
        actions()
    }
}

/** Looking for some by hand is always possible. Without the search on its own, this is also where to switch that on. */
@Composable
private fun NoLyrics(app: AppState, track: Track?, ground: ColorRole) = Message(Strings.NoLyrics, ground) {
    if (track == null) return@Message
    PillButton(
        Strings.SearchOnline,
        { app.searchLyrics(track) },
        ColorRole.OnPrimary.producer(),
        glyph = Glyph.Search,
        fill = ColorRole.Primary.producer(),
    )
    if (!app.settings.value.searchesLyrics) PillButton(Strings.LyricsSettings, { app.go(Screen.Settings) }, ColorRole.StageText.producer())
}

/** Shows whether the lines follow the song and turns it on and off. */
@Composable
fun FollowButton(lyrics: LyricsState, modifier: Modifier = Modifier, height: Dp = 38.dp) {
    val isOn = lyrics.isFollowing
    PillButton(
        if (isOn) Strings.Synced else Strings.FollowLyrics,
        onClick = { lyrics.isFollowing = !isOn },
        color = fadingColor(if (isOn) ColorRole.OnTonal else ColorRole.Text),
        modifier = modifier,
        glyph = Glyph.Lyrics,
        fill = fadingColor(if (isOn) ColorRole.Tonal else ColorRole.Raised),
        height = height,
    )
}

@Composable
private fun SyncedLines(app: AppState, lyrics: LyricsState, style: LyricsStyle) {
    LaunchedEffect(lyrics, lyrics.isFollowing) { if (lyrics.isFollowing) lyrics.follow() }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .pointerInput(lyrics) {
                awaitPointerEventScope {
                    while (true) {
                        if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Scroll) lyrics.isFollowing = false
                    }
                }
            }
            .edgeFade(style.background, lyrics)
            .drawWithContent { if (lyrics.isPlaced) drawContent() },
        lyrics.list,
    ) {
        item(key = "above", contentType = "space") { Spacer(Modifier.fillParentMaxHeight(0.5f)) }
        itemsIndexed(lyrics.cues, key = { index, _ -> index }, contentType = { _, _ -> "line" }) { index, cue ->
            val isCurrent by remember(lyrics, index) { derivedStateOf { lyrics.active == index } }
            LyricLine(cue.line, isCurrent, style, Modifier.fillMaxWidth()) {
                app.clock.seekTo(cue.time.toLong())
                lyrics.isFollowing = true
            }
        }
        item(key = "below", contentType = "space") { Spacer(Modifier.fillParentMaxHeight(0.5f)) }
    }
}

@Composable
private fun PlainLines(lyrics: LyricsState, style: LyricsStyle) {
    LazyColumn(Modifier.fillMaxSize().edgeFade(style.background, lyrics), lyrics.list) {
        item(key = "above", contentType = "space") { Spacer(Modifier.fillParentMaxHeight(EDGE)) }
        itemsIndexed(lyrics.plain, key = { index, _ -> index }, contentType = { _, _ -> "line" }) { _, line ->
            LyricLine(line, isCurrent = false, style, Modifier.fillMaxWidth(), onClick = null)
        }
        item(key = "below", contentType = "space") { Spacer(Modifier.fillParentMaxHeight(EDGE)) }
    }
}

/**
 * The background laid over both ends, but never over the active line. On a flat background this looks
 * like a mask and needs no layer.
 */
@Composable
private fun Modifier.edgeFade(background: ColorRole, lyrics: LyricsState): Modifier {
    val palette = LocalPalette.current
    return drawWithCache {
        val color = palette[background]
        val clear = color.copy(alpha = 0f)
        val height = size.height * EDGE
        val top = Brush.verticalGradient(listOf(color, clear), 0f, height)
        val bottom = Brush.verticalGradient(listOf(clear, color), size.height - height, size.height)
        // As wide as the background of a line under the pointer.
        val outset = HoverOutset.toPx()
        val width = size.width + outset * 2
        val fade: DrawScope.() -> Unit = {
            drawRect(top, Offset(-outset, 0f), Size(width, height))
            drawRect(bottom, Offset(-outset, size.height - height), Size(width, height))
        }
        onDrawWithContent {
            drawContent()
            val light = lyrics.light.value
            if (light < 1f) drawRect(color, Offset(-outset, 0f), Size(width, size.height), alpha = 1f - light)
            val active = lyrics.activeItem()
            if (active == null) {
                fade()
            } else {
                clipRect(-outset, active.offset.toFloat(), width, (active.offset + active.size).toFloat(), ClipOp.Difference) { fade() }
            }
        }
    }
}

private const val EDGE = 0.17f
