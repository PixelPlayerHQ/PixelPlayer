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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.FolderContent
import com.pixel.player.desktop.library.PlaylistEntry
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.isInFolder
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

/** The library as it lies on the disk. [path] is null for the music folders; the only one opens by itself. */
@Composable
fun FolderScreen(app: AppState, path: String?) {
    val library by app.library.state.collectAsState()
    val roots = remember(library.folders) { library.folders.filter { folder -> library.folders.none { it != folder && isInFolder(folder, it) } } }
    val shown = path ?: roots.singleOrNull()
    var content: FolderContent? by remember { mutableStateOf(null) }
    LaunchedEffect(shown, library.revision, library.folders) { content = app.library.folder(shown) }
    val loaded = content ?: return
    val name = if (shown == null) Strings.Folders else nameOf(shown)
    Column(Modifier.fillMaxSize()) {
        FolderHeading(app, crumbsOf(shown, roots), name, loaded)
        when {
            loaded.all.isEmpty() -> EmptyMessage(Strings.NoSongs)
            loaded.tracks.isEmpty() -> FolderGrid(app, loaded.folders, Modifier.weight(1f))
            else -> {
                if (loaded.folders.isNotEmpty()) FolderGrid(app, loaded.folders, Modifier.heightIn(max = tileHeight() * 2 + Gap + GridEnd))
                FolderSongs(app, name, loaded, hasFolders = loaded.folders.isNotEmpty(), Modifier.weight(1f))
            }
        }
    }
}

private class Crumb(val path: String?, val name: String)

/** The way down to [path], without itself. It begins at the music folder, or with several of them before it. */
private fun crumbsOf(path: String?, roots: List<String>): List<Crumb> {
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

private fun nameOf(path: String) = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

@Composable
private fun FolderHeading(app: AppState, crumbs: List<Crumb>, name: String, content: FolderContent) {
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
        Row(Modifier.weight(1f), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            val size = if (isNarrow) 16.sp else 20.sp
            val hidden = crumbs.dropLast(MAX_CRUMBS)
            if (hidden.isNotEmpty()) {
                HiddenCrumbs(app, hidden)
                Icon(Glyph.Forward, 17.dp, ColorRole.Muted.producer())
            }
            crumbs.takeLast(MAX_CRUMBS).forEach {
                CrumbLink(it, size = size.value, onClick = { app.go(Screen.Folder(it.path)) })
                Icon(Glyph.Forward, 17.dp, ColorRole.Muted.producer())
            }
            NameLabel(
                name,
                Type.Section.copy(fontSize = if (isNarrow) 25.sp else 34.sp),
                ColorRole.Ink.producer(),
                Modifier.weight(1f).semantics { heading() },
            )
        }
        // With songs of its own, the buttons are beside those.
        if (content.tracks.isEmpty() && content.all.isNotEmpty()) {
            PlayAllButton { app.play(content.all, 0, name) }
            ShuffleButton { app.playShuffled(content.all, name) }
        }
        val add = { app.addFolder() }
        if (isNarrow) {
            IconButton(Glyph.Add, Strings.AddFolder, add, size = DpSize(38.dp, 38.dp), iconSize = 18.dp, fill = ColorRole.Raised.producer())
        } else {
            PillButton(Strings.AddFolder, add, ColorRole.Text.producer(), glyph = Glyph.Add, fill = ColorRole.Raised.producer())
        }
    }
}

@Composable
private fun CrumbLink(crumb: Crumb, size: Float, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val color = ColorRole.Primary.producer()
    NameLabel(
        crumb.name,
        Type.Button.copy(fontSize = size.sp, textDecoration = if (isHovered) TextDecoration.Underline else TextDecoration.None),
        color,
        Modifier.widthIn(max = 180.dp).hoverable(interactions).control(onClick, color, hasSurface = false),
    )
}

/** Three dots in place of the first folders of a long way, with a menu of them. */
@Composable
private fun HiddenCrumbs(app: AppState, crumbs: List<Crumb>) {
    val anchor = rememberAnchor()
    IconButton(
        Glyph.More,
        Strings.ParentFolders,
        { app.menus.open(anchor.bounds, crumbs.map { MenuEntry.Item(it.name) { app.go(Screen.Folder(it.path)) } }) },
        anchor.modifier,
        color = ColorRole.Primary.producer(),
    )
}

/** In one row they share its width. More of them go on below. */
@Composable
private fun FolderGrid(app: AppState, folders: List<FolderContent.Folder>, modifier: Modifier) {
    val width = LocalContentWidth.current
    val isNarrow = width < 650.dp
    val inset = if (width < 860.dp) 18.dp else 28.dp
    val gap = if (isNarrow) 6.dp else Gap
    val smallest = if (isNarrow) 95.dp else 115.dp
    val fitting = ((width - inset * 2 + gap) / (smallest + gap)).toInt().coerceAtLeast(1)
    val columns = if (folders.size <= fitting) folders.size else ((width - inset * 2 + gap) / (COMFORTABLE + gap)).toInt().coerceAtLeast(1)
    val height = tileHeight()
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = inset, end = inset, bottom = GridEnd),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        itemsIndexed(folders, key = { _, folder -> folder.path }, contentType = { _, _ -> 0 }) { place, folder ->
            FolderTile(app, folder, height, isAccent = place % 2 == 1)
        }
    }
}

@Composable
private fun tileHeight(): Dp = (LocalMetrics.current.window.height * 0.2f).coerceIn(132.dp, 204.dp)

@Composable
private fun FolderTile(app: AppState, folder: FolderContent.Folder, height: Dp, isAccent: Boolean) {
    val palette = LocalPalette.current
    val ink = ColorRole.Ink.producer()
    Column(
        Modifier
            .fillMaxWidth()
            .height(height)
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
        FolderPicture(folder.coverTrackIds, isAccent, Modifier.padding(top = 13.dp, bottom = 12.dp))
        NameLabel(folder.name, Type.Action.copy(fontSize = if (LocalContentWidth.current < 650.dp) 14.sp else 16.sp), ink)
        Label(Strings.songs(folder.trackCount), Type.MenuHint.copy(fontSize = 13.sp), ColorRole.Muted, Modifier.padding(top = 3.dp))
    }
}

/** The songs that lie in the folder itself, in the order of their file names. */
@Composable
private fun FolderSongs(app: AppState, name: String, content: FolderContent, hasFolders: Boolean, modifier: Modifier) {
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
        Row(
            Modifier.fillMaxWidth().height(63.dp).padding(horizontal = if (width < 860.dp) 20.dp else 28.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Label(Strings.Songs, Type.Section.copy(fontSize = 26.sp), ColorRole.Ink, Modifier.semantics { heading() })
                Label(Strings.songs(tracks.size), Type.Summary, ColorRole.Muted, Modifier.padding(top = 7.dp))
            }
            PlayAllButton { app.play(tracks, 0, name) }
            ShuffleButton { app.playShuffled(tracks, name) }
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

private const val MAX_CRUMBS = 2
private val COMFORTABLE = 150.dp
private val Gap = 12.dp
private val GridEnd = 15.dp
private val TileCorners = Corners(18.dp)
