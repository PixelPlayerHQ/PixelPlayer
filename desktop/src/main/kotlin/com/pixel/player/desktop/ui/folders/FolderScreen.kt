package com.pixel.player.desktop.ui.folders

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.FolderContent
import com.pixel.player.desktop.library.PlaylistEntry
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.isInFolder
import com.pixel.player.desktop.server.ServerPath
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.FittingRow
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.playlists.next
import com.pixel.player.desktop.ui.playlists.rememberListSort
import com.pixel.player.desktop.ui.playlists.sortedFor
import com.pixel.player.desktop.ui.screens.EmptyMessage
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.PlayAllButton
import com.pixel.player.desktop.ui.screens.ShuffleButton
import com.pixel.player.desktop.ui.songs.SongColumns
import com.pixel.player.desktop.ui.songs.SongTable
import com.pixel.player.desktop.ui.songs.SongTableState

/** The library as it lies on the disk or the server. [path] is null for the music folders; the only one opens by itself. */
@Composable
fun FolderScreen(app: AppState, path: String?) {
    val library by app.library.state.collectAsState()
    val server = app.library.servers.state.collectAsState().value[library.source]?.server
    val serverRoot = server?.let { ServerPath.of(it.id, "").trimEnd('/') }
    val roots = remember(library.folders, serverRoot) { if (serverRoot != null) listOf(serverRoot) else library.folders.filter { folder -> library.folders.none { it != folder && isInFolder(folder, it) } } }
    val shown = path ?: roots.singleOrNull()
    var content: FolderContent? by remember { mutableStateOf(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(shown, library.revision, library.folders, attempt) {
        var next = app.library.folder(shown)
        // A server may keep everything deep down, where the folders above say nothing.
        while (serverRoot != null && path == null && next.tracks.isEmpty() && next.folders.size == 1) {
            next = app.library.folder(next.folders.single().path)
        }
        content = next
    }
    val loaded = content ?: return
    fun nameOf(folder: String) = if (folder == serverRoot) server.name else folder.trimEnd('/').substringAfterLast('/').ifEmpty { folder }
    val name = if (shown == null) Strings.Folders else nameOf(shown)
    Column(Modifier.fillMaxSize()) {
        FolderHeading(app, isLocal = server == null, crumbsOf(shown, roots, ::nameOf), name, loaded)
        when {
            !loaded.isReachable -> EmptyMessage(Strings.FolderAway, Strings.FolderAwayHint, Strings.Reconnect) {
                attempt++
                app.library.rescan()
            }
            loaded.all.isEmpty() -> EmptyMessage(Strings.EmptyFolder)
            loaded.tracks.isEmpty() -> FolderGrid(app, loaded.folders, Modifier.weight(1f))
            else -> {
                if (loaded.folders.isNotEmpty()) FolderRow(app, loaded.folders)
                FolderSongs(app, name, loaded, Modifier.weight(1f))
            }
        }
    }
}

private class Crumb(val path: String?, val name: String)

/** The way down to [path], without itself. It begins at the music folder, or with several of them before it. */
private fun crumbsOf(path: String?, roots: List<String>, nameOf: (String) -> String): List<Crumb> {
    if (path == null) return emptyList()
    val root = roots.firstOrNull { isInFolder(path, it) } ?: return emptyList()
    return buildList {
        if (roots.size > 1) add(Crumb(null, Strings.Folders))
        var next: String = root
        while (next != path) {
            add(Crumb(next, nameOf(next)))
            next = path.indexOf('/', next.trimEnd('/').length + 1).let { if (it < 0) path else path.take(it) }
        }
    }
}

@Composable
private fun FolderHeading(app: AppState, isLocal: Boolean, crumbs: List<Crumb>, name: String, content: FolderContent) {
    val isNarrow = LocalContentWidth.current < 650.dp
    val side = if (LocalContentWidth.current < 860.dp) 20.dp else 30.dp
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (LocalMetrics.current.isShort) 68.dp else if (isNarrow) 65.dp else 88.dp)
            .padding(horizontal = side),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Breadcrumb(app, crumbs, name, isNarrow, Modifier.weight(1f))
        // With songs of its own, the buttons are beside those.
        if (content.isReachable && content.tracks.isEmpty() && content.all.isNotEmpty()) {
            PlayAllButton { app.play(content.all, 0, name) }
            ShuffleButton { app.playShuffled(content.all, name) }
        }
        if (!isLocal) return@Row
        val add = { app.addFolder() }
        if (isNarrow) {
            IconButton(Glyph.Add, Strings.AddFolder, add, size = DpSize(38.dp, 38.dp), iconSize = 18.dp, fill = ColorRole.Raised.producer())
        } else {
            PillButton(Strings.AddFolder, add, ColorRole.Text.producer(), glyph = Glyph.Add, fill = ColorRole.Raised.producer())
        }
    }
}

/** The parents of a folder and its name. Those that don't fit go into a menu, from the outermost on, before the name is cut. */
@Composable
private fun Breadcrumb(app: AppState, crumbs: List<Crumb>, name: String, isNarrow: Boolean, modifier: Modifier) {
    val anchor = rememberAnchor()
    val hidden = remember { intArrayOf(0) }
    Layout(
        content = {
            Row(Modifier, Arrangement.spacedBy(CrumbGap), Alignment.CenterVertically) {
                IconButton(
                    Glyph.More,
                    Strings.ParentFolders,
                    {
                        val entries = crumbs.take(hidden[0]).map { MenuEntry.Item(it.name, glyph = Glyph.Folders) { app.go(Screen.Folder(it.path)) } }
                        app.menus.open(anchor.bounds, entries)
                    },
                    anchor.modifier,
                    color = ColorRole.Primary.producer(),
                )
                Icon(Glyph.Forward, 17.dp, ColorRole.Muted.producer())
            }
            crumbs.forEach { crumb ->
                Row(Modifier, Arrangement.spacedBy(CrumbGap), Alignment.CenterVertically) {
                    CrumbLink(crumb, if (isNarrow) 16.sp else 20.sp) { app.go(Screen.Folder(crumb.path)) }
                    Icon(Glyph.Forward, 17.dp, ColorRole.Muted.producer())
                }
            }
            NameLabel(
                name,
                Type.Section.copy(fontSize = if (isNarrow) 25.sp else 34.sp),
                ColorRole.Ink.producer(),
                Modifier.semantics { heading() },
            )
        },
        modifier,
    ) { measurables, constraints ->
        val gap = CrumbGap.roundToPx()
        val loose = Constraints()
        val links = List(crumbs.size) { measurables[it + 1].measure(loose) }
        var room = constraints.maxWidth - measurables.last().maxIntrinsicWidth(Constraints.Infinity)
        var first = 0
        val placed = ArrayList<Placeable>()
        if (links.sumOf { it.width + gap } > room) {
            val menu = measurables.first().measure(loose)
            placed += menu
            room -= menu.width + gap
            first = links.size
            while (first > 1 && links[first - 1].width + gap <= room) room -= links[--first].width + gap
        }
        hidden[0] = first
        placed += links.drop(first)
        val before = placed.sumOf { it.width + gap }
        placed += measurables.last().measure(Constraints(maxWidth = (constraints.maxWidth - before).coerceAtLeast(0)))
        val height = placed.maxOf { it.height }
        layout(constraints.maxWidth, height) {
            var x = 0
            placed.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}

@Composable
private fun CrumbLink(crumb: Crumb, size: TextUnit, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val color = ColorRole.Primary.producer()
    NameLabel(
        crumb.name,
        Type.Button.copy(fontSize = size, textDecoration = if (isHovered) TextDecoration.Underline else TextDecoration.None),
        color,
        Modifier.widthIn(max = 220.dp).hoverable(interactions).control(onClick, color, corners = CrumbCorners, feedback = Feedback.None),
    )
}

/** Distances of the folders for the width of the surface. */
@Immutable
private class TileStyle(val inset: Dp, val gap: Dp, val smallest: Dp, val height: Dp)

@Composable
private fun tileStyle(): TileStyle {
    val width = LocalContentWidth.current
    val isNarrow = width < 650.dp
    return TileStyle(
        inset = if (width < 860.dp) 18.dp else 28.dp,
        gap = if (isNarrow) 6.dp else 12.dp,
        smallest = if (isNarrow) 95.dp else 115.dp,
        height = (LocalMetrics.current.window.height * 0.2f).coerceIn(132.dp, 204.dp),
    )
}

/** Above songs: one row that shares the width, or scrolls once the folders would get too narrow. */
@Composable
private fun FolderRow(app: AppState, folders: List<FolderContent.Folder>) {
    val style = tileStyle()
    val share = (LocalContentWidth.current - style.inset * 2 + style.gap) / folders.size - style.gap
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = style.inset, end = style.inset, bottom = GridEnd),
        horizontalArrangement = Arrangement.spacedBy(style.gap),
    ) {
        itemsIndexed(folders, key = { _, folder -> folder.path }, contentType = { _, _ -> 0 }) { place, folder ->
            FolderTile(app, folder, isAccent = place % 2 == 1, Modifier.size(share.coerceAtLeast(style.smallest), style.height))
        }
    }
}

/** With the whole surface for them. A single row of them looks like the one above songs. */
@Composable
private fun FolderGrid(app: AppState, folders: List<FolderContent.Folder>, modifier: Modifier) {
    val style = tileStyle()
    val room = LocalContentWidth.current - style.inset * 2 + style.gap
    fun fitting(tile: Dp) = (room / (tile + style.gap)).toInt().coerceAtLeast(1)
    val columns = if (folders.size <= fitting(style.smallest)) folders.size else fitting(ComfortableTile)
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = style.inset, end = style.inset, bottom = GridEnd),
        horizontalArrangement = Arrangement.spacedBy(style.gap),
        verticalArrangement = Arrangement.spacedBy(style.gap),
    ) {
        gridItemsIndexed(folders, key = { _, folder -> folder.path }, contentType = { _, _ -> 0 }) { place, folder ->
            FolderTile(app, folder, isAccent = place % 2 == 1, Modifier.fillMaxWidth().height(style.height))
        }
    }
}

@Composable
private fun FolderTile(app: AppState, folder: FolderContent.Folder, isAccent: Boolean, modifier: Modifier) {
    val palette = LocalPalette.current
    val ink = ColorRole.Ink.producer()
    Column(
        modifier
            .control(
                onClick = { app.go(Screen.Folder(folder.path)) },
                ink,
                fill = remember(palette) { wellColor(palette) },
                corners = TileCorners,
                onContextMenu = { app.menus.openAt(it, app.playlists.menuOf(folder.name, TrackFilter.InFolder(folder.path))) },
            )
            .padding(horizontal = 6.dp),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        FolderPicture(folder.coverTrackIds, isAccent, Modifier.padding(top = 13.dp, bottom = 11.dp))
        NameLabel(folder.name, Type.Action.copy(fontSize = if (LocalContentWidth.current < 650.dp) 14.sp else 16.sp), ink)
        Label(if (folder.trackCount > 0) Strings.songs(folder.trackCount) else Strings.folders(folder.folderCount), Type.MenuHint.copy(fontSize = 13.sp), ColorRole.Muted, Modifier.padding(top = 4.dp))
    }
}

/** The songs that lie in the folder itself, in the order of their file names. */
@Composable
private fun FolderSongs(app: AppState, name: String, content: FolderContent, modifier: Modifier) {
    val library by app.library.state.collectAsState()
    var sort by rememberListSort()
    val favorites = if (sort.column == SongColumn.Favorite) library.favorites else null
    val tracks = remember(content, sort, favorites) {
        content.tracks.map { PlaylistEntry(it.id, it) }.sortedFor(sort, library.favorites).map { it.track }
    }
    val list = rememberLazyListState()
    val table = remember(app, list) { SongTableState(app, list, tracks, name) }
    SideEffect { table.update(tracks, name) }
    val metrics = LocalMetrics.current
    val settings = app.settings.value
    val width = LocalContentWidth.current
    Column(modifier) {
        FittingRow(
            steps = 2,
            Modifier.fillMaxWidth().height(63.dp).padding(horizontal = if (width < 860.dp) 20.dp else 28.dp),
            Arrangement.spacedBy(8.dp),
        ) { shrunk ->
            Row(Modifier.weight(1f), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Label(Strings.Songs, Type.Section.copy(fontSize = 26.sp), ColorRole.Ink, Modifier.semantics { heading() })
                Label(Strings.songs(tracks.size), Type.Summary, ColorRole.Muted, Modifier.padding(top = 7.dp))
            }
            PlayAllButton(isSmall = shrunk > 1) { app.play(tracks, 0, name) }
            ShuffleButton(isSmall = shrunk > 0) { app.playShuffled(tracks, name) }
        }
        val digits = tracks.size.toString().length
        val columns = remember(width, metrics, digits, settings.showsAlbum, settings.showsYear, settings.showsFormat) {
            SongColumns.songs(width, metrics, settings, digits)
        }
        SongTable(
            app, table, columns, sort,
            onSort = {
                sort = sort.next(it)
                list.requestScrollToItem(0)
            },
            Modifier.weight(1f),
        )
    }
}

private val ComfortableTile = 150.dp
private val GridEnd = 15.dp
private val CrumbGap = 11.dp
private val CrumbCorners = Corners(6.dp)
private val TileCorners = Corners(18.dp)
