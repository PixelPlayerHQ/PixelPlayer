package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.captionStart
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.FittingRow
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuArrow
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.playlists.playlistPlace
import com.pixel.player.desktop.ui.playlists.sidebarPlaylists
import kotlinx.coroutines.flow.first

private class Destination(val screen: Screen, val glyph: Glyph, private val name: () -> String) {
    val text get() = name()
}

private val Destinations = listOf(
    Destination(Screen.Songs, Glyph.Songs) { Strings.Songs },
    Destination(Screen.Albums, Glyph.Albums) { Strings.Albums },
    Destination(Screen.Artists, Glyph.Artists) { Strings.Artists },
    Destination(Screen.Folder(null), Glyph.Folders) { Strings.Folders },
    Destination(Screen.Favorites, Glyph.Heart) { Strings.Favorites },
)

/** The entry of the sidebar that [screen] belongs to. */
private fun rootOf(screen: Screen): Screen = when (screen) {
    is Screen.Album -> Screen.Albums
    is Screen.Artist -> Screen.Artists
    is Screen.Folder -> Screen.Folder(null)
    Screen.About, is Screen.LicenseText -> Screen.Settings
    else -> screen
}

/** Navigation at the left edge. Collapsed, it keeps the icons and their names as tooltips. */
@Composable
fun Sidebar(app: AppState, modifier: Modifier = Modifier) {
    val metrics = LocalMetrics.current
    val isCollapsed = metrics.isCollapsed
    val active = if (app.query.isNotBlank()) null else rootOf(app.navigator.current.screen)
    CompositionLocalProvider(LocalWords provides rememberWords(isCollapsed)) {
        Column(modifier) {
            if (!Host.isMac) {
                Brand(app)
            } else {
                WindowRow(app)
                if (isCollapsed) {
                    Spacer(Modifier.height(40.dp))
                } else {
                    Wordmark()
                }
            }
            val playlists by app.library.playlists.state.collectAsState()
            val list = rememberLazyListState()
            val place = playlistPlace(active, playlists.all)
            LaunchedEffect(list, place, metrics.contentHeight) {
                if (place != null) list.reveal(place + Destinations.size + if (isCollapsed) 0 else 1)
            }
            val pill = rememberSidebarPill(list, active?.let(::entryKey))
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = if (isCollapsed) 0.dp else if (metrics.isMedium) 10.dp else 13.dp)
                    .then(pill),
                list,
                contentPadding = PaddingValues(top = if (metrics.isShort) 2.dp else 8.dp, bottom = if (metrics.isShort) 2.dp else 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!isCollapsed) item(key = "library", contentType = "heading") { LibraryHeading() }
                items(Destinations, key = { entryKey(it.screen) }, contentType = { "destination" }) {
                    NavigationItem(it, isActive = it.screen == active, onClick = { app.go(it.screen) })
                    if (!metrics.isShort) Spacer(Modifier.height(2.dp))
                }
                sidebarPlaylists(app, playlists.all, active)
            }
            SourceRow(app)
        }
    }
}

/** Scrolls as far as it takes to show all of the item at [index], as a new playlist may be below the edge. */
private suspend fun LazyListState.reveal(index: Int) {
    val layout = snapshotFlow { layoutInfo }.first { it.totalItemsCount > index && it.visibleItemsInfo.isNotEmpty() }
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
    val end = layout.viewportEndOffset - layout.afterContentPadding
    when {
        item == null && index > firstVisibleItemIndex || item != null && item.offset + item.size > end ->
            scrollToItem(index, (item?.size ?: layout.visibleItemsInfo.last().size) - end)
        item == null || item.offset < 0 -> scrollToItem(index)
    }
}

@Composable
private fun LibraryHeading() {
    Box(Modifier.fillMaxWidth().height(if (LocalMetrics.current.isShort) 31.dp else 32.dp), Alignment.CenterStart) {
        Label(Strings.Library, Type.SidebarHeading, ColorRole.Muted, Modifier.words().padding(start = 13.dp).semantics { heading() })
    }
}

/** The room of the traffic lights, and the switch of the sidebar beside them. */
@Composable
private fun WindowRow(app: AppState) {
    val metrics = LocalMetrics.current
    Box(Modifier.fillMaxWidth().height(metrics.toolbar).then(LocalWindowDrag.current)) {
        IconButton(
            Glyph.Sidebar,
            Strings.ToggleSidebar,
            app::toggleSidebar,
            if (metrics.isCollapsed) {
                Modifier.offset(x = 22.dp, y = 51.dp).words()
            } else {
                Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).words()
            },
            iconSize = 19.dp,
        )
    }
}

/** Without traffic lights the name is in the header, as far as the buttons of the window leave room for it. */
@Composable
private fun Brand(app: AppState) {
    val metrics = LocalMetrics.current
    val header = Modifier.fillMaxWidth().height(metrics.toolbar).then(LocalWindowDrag.current)
    if (metrics.isCollapsed) {
        Box(header, Alignment.Center) { if (hasRailSwitch()) SidebarSwitch(app, Modifier.words()) }
        return
    }
    val (usual, gap, size) = brandSizes(metrics)
    val start = captionStart(usual)
    FittingRow(steps = 2, header.words().padding(start = start), Arrangement.spacedBy(gap)) { shrunk ->
        if (shrunk < 2) Icon(Glyph.Logo, 29.dp, ColorRole.Primary.producer())
        if (shrunk < 1) Label(Strings.AppName, Type.Wordmark.copy(fontSize = size), ColorRole.Ink)
    }
}

/** Whether the switch stands over the rail. Otherwise it is the first of the toolbar. */
@Composable
internal fun hasRailSwitch(): Boolean = LocalMetrics.current.isCollapsed && captionStart(0.dp) == 0.dp

@Composable
internal fun SidebarSwitch(app: AppState, modifier: Modifier = Modifier) =
    IconButton(Glyph.Sidebar, Strings.ToggleSidebar, app::toggleSidebar, modifier, size = DpSize(38.dp, 38.dp), iconSize = 19.dp)

private fun brandSizes(metrics: WindowMetrics) = when {
    metrics.isNarrow -> Triple(15.dp, 5.dp, 16.sp)
    metrics.isMedium -> Triple(17.dp, 6.dp, 18.sp)
    else -> Triple(22.dp, 8.dp, 20.sp)
}

@Composable
private fun Wordmark() {
    val metrics = LocalMetrics.current
    val (start, gap, size) = brandSizes(metrics)
    Row(
        Modifier.words().fillMaxWidth().height(if (metrics.isShort) 37.dp else 48.dp).then(LocalWindowDrag.current).padding(start = start),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyph.Logo, 29.dp, ColorRole.Primary.producer())
        Label(Strings.AppName, Type.Wordmark.copy(fontSize = size), ColorRole.Ink)
    }
}

@Composable
private fun NavigationItem(destination: Destination, isActive: Boolean, onClick: () -> Unit) {
    val metrics = LocalMetrics.current
    val color = rememberChosen(isActive)
    val isCollapsed = metrics.isCollapsed
    Row(
        Modifier
            .then(if (isCollapsed) Modifier.width(42.dp) else Modifier.fillMaxWidth())
            .height(
                when {
                    metrics.isVeryShort -> 32.dp
                    metrics.isShort -> 36.dp
                    metrics.isNarrow -> 37.dp
                    else -> 41.dp
                },
            )
            .control(
                onClick,
                color,
                label = if (isCollapsed) destination.text else null,
                isSelected = isActive,
                role = Role.Tab,
                feedback = Feedback.Row,
            )
            .padding(horizontal = if (isCollapsed) 0.dp else if (metrics.isNarrow) 12.dp else 15.dp),
        horizontalArrangement = if (isCollapsed) Arrangement.Center else Arrangement.spacedBy(itemGap(metrics.isMedium)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(destination.glyph, 21.dp, color)
        if (!isCollapsed) {
            fun TextStyle.fitting() = if (metrics.isNarrow) copy(fontSize = 14.sp) else this
            ChosenLabel(destination.text, Type.Navigation.fitting(), Type.NavigationSelected.fitting(), color)
        }
    }
}

private fun itemGap(isMedium: Boolean): Dp = if (isMedium) 10.dp else 14.dp

/** The source of the music and the settings, at the bottom. */
@Composable
private fun SourceRow(app: AppState) {
    val metrics = LocalMetrics.current
    if (metrics.isCollapsed) {
        Column(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SourceButton(app)
            SettingsButton(app, DpSize(42.dp, 36.dp))
        }
        return
    }
    val side = when {
        metrics.isNarrow -> 7.dp
        metrics.isMedium -> 10.dp
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            // In the narrowest window the gear may reach the edge, where its own margin is enough.
            .padding(start = side ?: 16.dp, end = if (metrics.isNarrow) 0.dp else side ?: 15.dp, top = 8.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { SourceButton(app) }
        SettingsButton(app, DpSize(36.dp, 36.dp))
    }
}

/** Shows where the music comes from. A click opens the other sources. */
@Composable
private fun SourceButton(app: AppState) {
    val metrics = LocalMetrics.current
    val library by app.library.state.collectAsState()
    val servers by app.library.servers.state.collectAsState()
    val server = servers[library.source]?.server
    val glyph = if (server == null) Glyph.Computer else Glyph.Server
    val anchor = rememberAnchor()
    val open = { app.menus.open(anchor.bounds, app.servers.sourceMenu()) }
    if (metrics.isCollapsed) {
        IconButton(glyph, Strings.MusicSources, open, anchor.modifier, size = DpSize(42.dp, 38.dp))
        return
    }
    val color = ColorRole.Text.producer()
    FittingRow(
        steps = 1,
        anchor.modifier
            .height(38.dp)
            .control(open, color)
            .padding(start = if (metrics.isMedium) 8.dp else 10.dp, end = 3.dp),
        Arrangement.spacedBy(if (metrics.isMedium) 6.dp else 7.dp),
    ) { shrunk ->
        Icon(glyph, 20.dp, color)
        Label(server?.name ?: Strings.ThisDevice, Type.Button, color, Modifier.weight(1f, fill = false).words())
        if (shrunk == 0) MenuArrow(anchor, 16.dp, color)
    }
}

@Composable
private fun SettingsButton(app: AppState, size: DpSize) {
    val isActive = app.query.isBlank() && rootOf(app.navigator.current.screen) == Screen.Settings
    IconButton(
        Glyph.Settings,
        Strings.Settings,
        onClick = { app.go(Screen.Settings) },
        size = size,
        color = fadingColor(if (isActive) ColorRole.OnTonal else ColorRole.Text),
        fill = fadingColor(if (isActive) ColorRole.Tonal else null),
        isSelected = isActive,
    )
}
