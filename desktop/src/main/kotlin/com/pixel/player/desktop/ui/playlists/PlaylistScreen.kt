package com.pixel.player.desktop.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.library.PlaylistEntry
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.FittingRow
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.screens.EmptyMessage
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.SHADE_ALPHA
import com.pixel.player.desktop.ui.screens.ScreenHeading
import com.pixel.player.desktop.ui.screens.cookiePath
import com.pixel.player.desktop.ui.screens.producer
import com.pixel.player.desktop.ui.screens.wash
import com.pixel.player.desktop.ui.songs.DropArea
import com.pixel.player.desktop.ui.songs.OwnOrder
import com.pixel.player.desktop.ui.songs.SongColumns
import com.pixel.player.desktop.ui.songs.SongTable
import com.pixel.player.desktop.ui.songs.SongTableState

/** One playlist: rows can be dragged to another place, and songs from the queue dropped between them. */
@Composable
fun PlaylistScreen(app: AppState, id: Long) {
    val state by app.library.playlists.state.collectAsState()
    val playlist = state.all.firstOrNull { it.id == id } ?: return EmptyMessage(Strings.PlaylistGone)
    var entries: List<PlaylistEntry>? by remember { mutableStateOf(null) }
    LaunchedEffect(id, state.revision) { entries = app.library.playlists.entries(id) }
    val loaded = entries ?: return
    val order = remember(app, id) {
        object : OwnOrder {
            override fun move(rows: Set<Long>, before: Long?) = app.playlists.move(id, rows, before)
            override fun insert(tracks: List<Track>, before: Long?) = app.playlists.add(id, tracks, before)
            override fun remove(rows: Set<Long>) = app.playlists.remove(id, rows)
        }
    }
    ListPage(
        app, playlist.name, Strings.Playlist, Glyph.Queue, loaded, playlist.coverTrackIds,
        // The next refresh would undo what is changed here.
        order = order.takeUnless { playlist.isFromServer },
        menu = { app.playlists.menuOf(playlist) },
        onAddSongs = { app.playlists.pickSongs(playlist) }.takeUnless { playlist.isFromServer },
    )
}

/** A list that makes itself. What is played while it is open doesn't change it, so that no row moves away under the pointer. */
@Composable
fun SmartListScreen(app: AppState, list: SmartList) {
    val library by app.library.state.collectAsState()
    var entries: List<PlaylistEntry>? by remember { mutableStateOf(null) }
    LaunchedEffect(list, library.revision) {
        entries = app.library.playlists.tracks(list).map { PlaylistEntry(it.id, it) }
    }
    val loaded = entries ?: return
    val covers = remember(loaded) { loaded.map { it.track }.filter { it.hasCover }.distinctBy { it.albumId }.take(Playlist.MAX_COVERS).map { it.id } }
    ListPage(
        app, Strings.smartList(list), Strings.SmartMix, list.glyph, loaded, covers,
        order = null,
        menu = { app.playlists.menuOf(list) },
        onAddSongs = null,
    )
}

@Composable
private fun ListPage(
    app: AppState,
    name: String,
    kind: String,
    glyph: Glyph,
    entries: List<PlaylistEntry>,
    coverIds: List<Long>,
    order: OwnOrder?,
    menu: () -> List<MenuEntry>,
    onAddSongs: (() -> Unit)?,
) {
    val library by app.library.state.collectAsState()
    var sort by rememberListSort()
    // Only this order changes with a heart.
    val favorites = if (sort.column == SongColumn.Favorite) library.favorites else null
    val sorted = remember(entries, sort, favorites) { entries.sortedFor(sort, library.favorites) }
    val tracks = remember(sorted) { sorted.map { it.track } }
    val places = remember(sorted) { sorted.map { it.id } }
    val list = rememberLazyListState()
    val canMove = order != null && sort.isDefault
    val table = remember(app, list, order, canMove) { SongTableState(app, list, tracks, name, places = places, order = order, canMove = canMove) }
    SideEffect { table.update(tracks, name, places) }
    Column(Modifier.fillMaxSize()) {
        if (entries.isNotEmpty()) {
            ListHero(app, name, kind, glyph, tracks, coverIds, menu, onAddSongs)
        } else {
            ScreenHeading(name, Strings.songs(0)) { if (onAddSongs != null) ListMenuButton(app, menu, ColorRole.Text, ColorRole.Raised) }
        }
        if (entries.isEmpty()) {
            // The place where the rows would be takes songs from the queue.
            DropArea(app, table, Modifier.weight(1f).fillMaxWidth()) { EmptyList(app, onAddSongs) }
            return@Column
        }
        val metrics = LocalMetrics.current
        val settings = app.settings.value
        val width = LocalContentWidth.current
        val digits = entries.size.toString().length
        val columns = remember(width, metrics, digits, canMove, settings.showsAlbum, settings.showsYear, settings.showsFormat) {
            SongColumns.playlist(width, metrics, settings, digits, hasGrip = canMove)
        }
        SongTable(
            app, table, columns, sort,
            onSort = {
                sort = sort.next(it)
                list.requestScrollToItem(0)
            },
            Modifier.padding(top = 12.dp).weight(1f),
        )
    }
}

@Composable
private fun ListHero(
    app: AppState,
    name: String,
    kind: String,
    glyph: Glyph,
    tracks: List<Track>,
    coverIds: List<Long>,
    menu: () -> List<MenuEntry>,
    onAddSongs: (() -> Unit)?,
) {
    val metrics = LocalMetrics.current
    val width = LocalContentWidth.current
    val isNarrow = width < 860.dp
    val isVeryNarrow = width < 650.dp
    val side = if (isVeryNarrow) width * 0.27f else minOf(width * 0.2f, metrics.window.height * 0.25f).coerceIn(160.dp, 284.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .wash(degrees = 112.0, end = 0.92f)
            .padding(
                horizontal = if (isNarrow) 21.dp else (width * 0.034f).coerceIn(24.dp, 48.dp),
                vertical = if (metrics.isShort) 18.dp else if (isNarrow) 21.dp else (width * 0.03f).coerceIn(22.dp, 44.dp),
            ),
        Arrangement.spacedBy(if (isNarrow) 19.dp else (width * 0.032f).coerceIn(22.dp, 46.dp)),
        Alignment.CenterVertically,
    ) {
        Collage(coverIds, side)
        Column(Modifier.weight(1f)) {
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(glyph, 18.dp, ColorRole.StageAlt.producer())
                Label(kind, Type.Action, ColorRole.StageAlt)
            }
            NameLabel(
                name,
                Type.AlbumHeading.copy(fontSize = if (isVeryNarrow) 29.sp else (width.value * 0.051f).coerceIn(35f, 68f).sp),
                ColorRole.StageText.producer(),
                Modifier.padding(top = 7.dp, bottom = 10.dp).semantics { heading() },
            )
            Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Label(Strings.songs(tracks.size), HeroFacts, ColorRole.StageSub)
                Label("·", FactsDot, ColorRole.StageSub)
                Label(Strings.length(remember(tracks) { tracks.sumOf { it.durationMs } }), HeroFacts, ColorRole.StageSub)
            }
            FittingRow(
                steps = 2,
                Modifier.padding(top = if (metrics.isShort) 14.dp else if (isNarrow) 16.dp else 25.dp),
                Arrangement.spacedBy(7.dp),
            ) { shrunk ->
                val padding = if (isNarrow) 12.dp else 17.dp
                PillButton(
                    Strings.PlayAll, { app.play(tracks, 0, name) }, ColorRole.OnPrimary.producer(),
                    glyph = Glyph.Play, fill = ColorRole.Primary.producer(), padding = padding,
                )
                ShrinkingButton(Strings.Shuffle, Glyph.Shuffle, isVeryNarrow || shrunk > 1, ColorRole.OnAccent, ColorRole.Accent.producer(), padding) {
                    app.playShuffled(tracks, name)
                }
                if (onAddSongs != null) {
                    val isSmall = isVeryNarrow || shrunk > 0
                    ShrinkingButton(
                        Strings.AddSongs, Glyph.Add, isSmall, ColorRole.StageText, ColorRole.Ink.producer(SHADE_ALPHA), padding,
                        Modifier.padding(start = if (isSmall) 0.dp else 5.dp), onAddSongs,
                    )
                }
                ListMenuButton(app, menu, ColorRole.StageText, ColorRole.StageButton)
            }
        }
    }
}

/** A button that gives up its word where there is no room for it. */
@Composable
private fun ShrinkingButton(
    text: String,
    glyph: Glyph,
    isSmall: Boolean,
    color: ColorRole,
    fill: ColorProducer,
    padding: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (isSmall) {
        IconButton(glyph, text, onClick, modifier, DpSize(38.dp, 38.dp), iconSize = 18.dp, color = color.producer(), fill = fill)
    } else {
        PillButton(text, onClick, color.producer(), modifier, glyph = glyph, fill = fill, padding = padding)
    }
}

@Composable
private fun ListMenuButton(app: AppState, menu: () -> List<MenuEntry>, color: ColorRole, fill: ColorRole) {
    val anchor = rememberAnchor()
    IconButton(
        Glyph.More, Strings.PlaylistOptions, { app.menus.open(anchor.bounds, menu()) }, anchor.modifier, DpSize(38.dp, 38.dp),
        color = color.producer(), fill = fill.producer(),
    )
}

/** What a list without songs is for. */
@Composable
private fun EmptyList(app: AppState, onAddSongs: (() -> Unit)?) {
    val isSmart = onAddSongs == null
    Column(
        Modifier.fillMaxSize().padding(bottom = (LocalMetrics.current.window.height * 0.09f).coerceIn(38.dp, 100.dp)).padding(horizontal = 16.dp),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        EmptyListPicture(app)
        Label(if (isSmart) Strings.NoSongsYet else Strings.EmptyPlaylist, EmptyListTitle, ColorRole.Ink)
        Label(if (isSmart) Strings.EmptyMixHint else Strings.EmptyPlaylistHint, EmptyListNote, ColorRole.Text, Modifier.padding(top = 10.dp, bottom = 24.dp), maxLines = 2)
        PillButton(
            if (isSmart) Strings.BrowseSongs else Strings.AddSongs,
            onAddSongs ?: { app.go(Screen.Songs) },
            ColorRole.OnPrimary.producer(),
            glyph = if (isSmart) Glyph.Songs else Glyph.Add,
            fill = ColorRole.Primary.producer(),
        )
    }
}

/** Two covers of the library behind a cookie with a note. */
@Composable
private fun EmptyListPicture(app: AppState) {
    val palette = LocalPalette.current
    val covers = remember(app.albums) { app.albums.orEmpty().mapNotNull { it.coverTrackId }.take(2) }
    Box(Modifier.padding(bottom = 21.dp).size(220.dp, 150.dp)) {
        Cover(covers.getOrNull(0), 92.dp, 19.dp, Modifier.offset(19.dp, 35.dp).rotate(-18f).size(92.dp))
        Cover(covers.getOrNull(1), 92.dp, 19.dp, Modifier.offset(104.dp, 17.dp).rotate(17f).size(92.dp))
        Spacer(
            Modifier.offset(64.dp, 51.dp).rotate(-8f).size(98.dp).drawWithCache {
                val cookie = cookiePath(size.width)
                val note = 55.dp.toPx()
                onDrawBehind {
                    drawPath(cookie, palette[ColorRole.Primary])
                    with(Glyph.Songs) { draw(palette[ColorRole.OnPrimary], note, Offset((size.width - note) / 2, (size.height - note) / 2)) }
                }
            },
        )
        Icon(Glyph.Sparkle, 25.dp, ColorRole.Accent.producer(), Modifier.offset(48.dp, 0.dp))
        Icon(Glyph.Sparkle, 14.dp, ColorRole.Primary.producer(), Modifier.offset(185.dp, 116.dp))
    }
}

private val HeroFacts = Type.Summary.copy(fontSize = 14.sp)
private val FactsDot = Type.Action.copy(fontSize = 18.sp, lineHeight = 18.sp)
private val EmptyListTitle = Type.UpNext.copy(fontSize = 26.sp)
private val EmptyListNote = Type.Body.copy(fontSize = 15.sp, textAlign = TextAlign.Center)
