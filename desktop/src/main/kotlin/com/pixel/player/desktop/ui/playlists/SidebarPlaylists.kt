package com.pixel.player.desktop.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Dragged
import com.pixel.player.desktop.ui.DropTarget
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.shell.ChosenLabel
import com.pixel.player.desktop.ui.shell.entryKey
import com.pixel.player.desktop.ui.shell.rememberChosen
import com.pixel.player.desktop.ui.shell.words

/** The heading with its plus, the lists that make themselves, and the playlists. They take songs that are dropped on them. */
fun LazyListScope.sidebarPlaylists(app: AppState, playlists: List<Playlist>, active: Screen?) {
    item(key = "playlists", contentType = "playlists") { PlaylistsHeading(app) }
    items(MixOrder, key = { entryKey(Screen.Smart(it)) }, contentType = { "smart" }) { list -> SmartRow(app, list, active == Screen.Smart(list)) }
    itemsIndexed(playlists, key = { _, playlist -> entryKey(Screen.Playlist(playlist.id)) }, contentType = { _, _ -> "playlist" }) { place, playlist ->
        PlaylistRow(app, playlist, hasArch = place == 1, active == Screen.Playlist(playlist.id))
    }
}

/** The place of [screen] behind the heading of the playlists, or null when it is none of them. */
internal fun playlistPlace(screen: Screen?, playlists: List<Playlist>): Int? = when (screen) {
    is Screen.Smart -> MixOrder.indexOf(screen.list)
    is Screen.Playlist -> playlists.indexOfFirst { it.id == screen.id }.takeIf { it >= 0 }?.plus(MixOrder.size)
    else -> null
}?.plus(1)

private val MixOrder = listOf(SmartList.MostPlayed, SmartList.RecentlyAdded, SmartList.RecentlyPlayed)

internal val SmartList.glyph: Glyph
    get() = when (this) {
        SmartList.RecentlyAdded -> Glyph.Fresh
        SmartList.RecentlyPlayed -> Glyph.Recent
        SmartList.MostPlayed -> Glyph.Trend
    }

@Composable
private fun PlaylistsHeading(app: AppState) {
    val metrics = LocalMetrics.current
    val top = if (metrics.isVeryShort) 7.dp else if (metrics.isShort) 10.dp else 14.dp
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = top, bottom = if (metrics.isShort) 2.dp else 4.dp)
            .height(if (metrics.isShort) 31.dp else 32.dp)
            .padding(start = if (metrics.isCollapsed) 0.dp else 13.dp, end = if (metrics.isCollapsed) 0.dp else 4.dp),
        if (metrics.isCollapsed) Arrangement.Center else Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        if (!metrics.isCollapsed) {
            Label(Strings.Playlists, Type.SidebarHeading, ColorRole.Muted, Modifier.weight(1f).words().semantics { heading() })
        }
        IconButton(Glyph.Add, Strings.NewPlaylist, { app.playlists.startNew() }, size = DpSize(30.dp, 30.dp), iconSize = 19.dp, color = ColorRole.Muted.producer())
    }
}

@Composable
private fun SmartRow(app: AppState, list: SmartList, isActive: Boolean) {
    Entry(
        Strings.smartList(list),
        isActive,
        onClick = { app.go(Screen.Smart(list)) },
        onContextMenu = { app.menus.openAt(it, app.playlists.menuOf(list)) },
        height = 34.dp,
    ) { Symbol(list.glyph, if (list == SmartList.RecentlyAdded) ColorRole.Accent else ColorRole.Primary) }
}

@Composable
private fun PlaylistRow(app: AppState, playlist: Playlist, hasArch: Boolean, isActive: Boolean) {
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    val drop = remember(app, playlist.id, anchor) { PlaylistDrop(app, playlist.id, anchor) }
    DisposableEffect(app.drag, drop, playlist.isFromServer) {
        if (playlist.isFromServer) return@DisposableEffect onDispose {}
        app.drag.register(drop)
        onDispose { app.drag.unregister(drop) }
    }
    Entry(
        playlist.name,
        isActive,
        onClick = { app.go(Screen.Playlist(playlist.id)) },
        onContextMenu = { app.menus.openAt(it, app.playlists.menuOf(playlist)) },
        modifier = anchor.modifier.drawWithContent {
            drawContent()
            if (!drop.isOver) return@drawWithContent
            // 2 wide and 3 inside the edge.
            val inset = 4.dp.toPx()
            val dash = 6.dp.toPx()
            drawRoundRect(
                palette[ColorRole.Primary],
                Offset(inset, inset),
                Size(size.width - inset * 2, size.height - inset * 2),
                CornerRadius(size.height / 2 - inset),
                Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 2 / 3))),
            )
        },
    ) {
        val cover = playlist.coverTrackIds.firstOrNull()
        when {
            playlist.trackCount == 0 -> Symbol(Glyph.Queue, ColorRole.Primary)
            hasArch -> ShapedCover(cover, ART, Arch)
            else -> Cover(cover, ART, 7.dp, Modifier.size(ART))
        }
    }
}

/** In the room of a cover. */
@Composable
private fun Symbol(glyph: Glyph, color: ColorRole) {
    Box(Modifier.size(26.dp, ART), Alignment.Center) { Icon(glyph, 20.dp, color.producer()) }
}

/** One line of the sidebar that is smaller than a destination. Collapsed, only [art] is left. */
@Composable
private fun Entry(
    name: String,
    isActive: Boolean,
    onClick: () -> Unit,
    onContextMenu: (Offset) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 37.dp,
    art: @Composable () -> Unit,
) {
    val metrics = LocalMetrics.current
    val isCollapsed = metrics.isCollapsed
    val color = rememberChosen(isActive)
    Box(Modifier.fillMaxWidth().padding(bottom = if (metrics.isShort) 0.dp else 2.dp), Alignment.Center) {
        Row(
            modifier
                .then(if (isCollapsed) Modifier.width(42.dp) else Modifier.fillMaxWidth())
                .height(if (metrics.isShort) 32.dp else if (isCollapsed) 40.dp else height)
                .control(
                    onClick,
                    color,
                    label = if (isCollapsed) name else null,
                    isSelected = isActive,
                    role = Role.Tab,
                    feedback = Feedback.Row,
                    onContextMenu = onContextMenu,
                )
                .padding(start = if (isCollapsed) 0.dp else if (metrics.isMedium) 9.dp else 13.dp, end = if (isCollapsed) 0.dp else 9.dp),
            if (isCollapsed) Arrangement.Center else Arrangement.spacedBy(if (metrics.isMedium) 8.dp else 11.dp),
            Alignment.CenterVertically,
        ) {
            art()
            if (!isCollapsed) {
                fun TextStyle.fitting() = if (metrics.isMedium) copy(fontSize = 13.5.sp) else this
                ChosenLabel(name, Type.Playlist.fitting(), ChosenPlaylist.fitting(), color, Modifier.weight(1f))
            }
        }
    }
}

/** Puts songs at the end of a playlist. */
private class PlaylistDrop(private val app: AppState, private val id: Long, private val anchor: Anchor) : DropTarget {
    var isOver by mutableStateOf(false)
        private set

    override fun dragOver(dragged: Dragged, position: Offset): Boolean {
        isOver = position in anchor.bounds
        return isOver
    }

    override fun dragLeave() {
        isOver = false
    }

    override fun drop(dragged: Dragged) {
        val tracks = when (dragged) {
            is Dragged.Songs -> dragged.tracks
            is Dragged.QueueEntry -> listOf(dragged.track)
        }
        app.playlists.add(id, tracks)
    }
}

private val ChosenPlaylist = Type.NavigationSelected.copy(fontSize = 14.sp)
private val ART = 25.dp
private val Arch: Shape = RoundedCornerShape(topStart = ART / 2, topEnd = ART / 2, bottomEnd = 6.dp, bottomStart = 6.dp)
