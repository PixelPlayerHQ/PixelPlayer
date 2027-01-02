package com.pixel.player.desktop.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.Playlist
import com.pixel.player.desktop.library.TrackColumn
import com.pixel.player.desktop.library.TrackSort
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.DISABLED_ALPHA
import com.pixel.player.desktop.ui.components.Dialog
import com.pixel.player.desktop.ui.components.DialogButtons
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.ListScrollbar
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.TextInput
import com.pixel.player.desktop.ui.components.control
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Whichever dialog about playlists is open. */
@Composable
fun PlaylistDialogs(app: AppState) {
    when (val dialog = app.playlists.dialog) {
        null -> Unit
        is PlaylistDialog.Create ->
            NameDialog(app, dialog, Strings.NewPlaylist, dialog.name, Strings.CreatePlaylist) { app.playlists.create(it, dialog.tracks) }
        is PlaylistDialog.Rename ->
            NameDialog(app, dialog, Strings.RenamePlaylist, dialog.playlist.name, Strings.Save) { app.playlists.rename(dialog.playlist, it) }
        is PlaylistDialog.Choose -> PlaylistSheet(app, dialog.tracks)
        is PlaylistDialog.PickSongs -> SongPicker(app, dialog.playlist)
    }
}

@Composable
private fun NameDialog(app: AppState, key: Any, title: String, name: String, action: String, onDone: (String) -> Unit) {
    val text = remember(key) { TextFieldState(name, TextRange(0, name.length)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(key) { focus.requestFocus() }
    val isReady = text.text.isNotBlank()
    val finish = { if (text.text.isNotBlank()) onDone(text.text.toString()) }
    Dialog(title, app.playlists::dismiss) {
        Label(Strings.PlaylistName, FieldLabel, ColorRole.Text)
        TextInput(
            text,
            Strings.PlaylistName,
            Modifier.padding(top = 7.dp, bottom = 17.dp).fillMaxWidth(),
            height = 44.dp,
            radius = 10.dp,
            padding = 12.dp,
            fill = ColorRole.Surface,
            focus = focus,
            transformation = InputTransformation.maxLength(Playlist.MAX_NAME_LENGTH),
            onEnter = finish,
        )
        DialogButtons {
            CancelButton(app)
            PillButton(action, finish, ColorRole.OnPrimary.producer(), fill = ColorRole.Primary.producer(), isEnabled = isReady)
        }
    }
}

@Composable
private fun CancelButton(app: AppState) = PillButton(Strings.Cancel, app.playlists::dismiss, ColorRole.Ink.producer())

/** Which playlist gets [tracks]. One that has all of them already can't be chosen. */
@Composable
private fun PlaylistSheet(app: AppState, tracks: List<Track>) {
    val playlists = app.library.playlists.state.value.all
    val full by produceState(emptySet<Long>(), tracks) {
        val ids = tracks.map { it.id }
        value = playlists.filter { playlist ->
            playlist.trackCount > 0 && app.library.playlists.entries(playlist.id).mapTo(HashSet()) { it.track.id }.containsAll(ids)
        }.mapTo(HashSet()) { it.id }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(tracks) { first.requestFocus() }
    Dialog(Strings.AddToPlaylist, app.playlists::dismiss, PickerWidth) {
        LazyColumn(Modifier.sheetList()) {
            item(key = "new", contentType = "new") {
                SheetRow({ app.playlists.startNew(tracks) }, Modifier.focusRequester(first)) {
                    SheetSymbol(Glyph.Add)
                    Label(Strings.NewPlaylist, Type.Button, ColorRole.Ink, Modifier.weight(1f))
                }
            }
            items(playlists, key = { it.id }, contentType = { "playlist" }) { playlist ->
                val isFull = playlist.id in full
                SheetRow({ app.playlists.add(playlist.id, tracks) }, isEnabled = !isFull) {
                    if (playlist.trackCount == 0) {
                        SheetSymbol(Glyph.Queue)
                    } else {
                        Cover(playlist.coverTrackIds.firstOrNull(), SheetArt, 9.dp, Modifier.size(SheetArt))
                    }
                    Column(Modifier.weight(1f)) {
                        Label(playlist.name, Type.Button, ColorRole.Ink)
                        Label(Strings.songs(playlist.trackCount), SheetFact, ColorRole.Muted, Modifier.padding(top = 1.dp))
                    }
                    if (isFull) Icon(Glyph.Check, 20.dp, ColorRole.Ink.producer())
                }
            }
        }
    }
}

/** Songs of the library to put into [playlist], with a search. What is in it already is marked and stays. */
@Composable
private fun SongPicker(app: AppState, playlist: Playlist) {
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    var songs: List<Track> by remember { mutableStateOf(emptyList()) }
    var picked: Set<Long> by remember { mutableStateOf(emptySet()) }
    val scope = rememberCoroutineScope()
    val known by produceState(emptySet<Long>(), playlist.id) {
        value = app.library.playlists.entries(playlist.id).mapTo(HashSet()) { it.track.id }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        snapshotFlow { query.text.toString().trim() }.collectLatest {
            songs = app.library.tracks(it, LibraryOrder)
            list.requestScrollToItem(0)
        }
    }
    Dialog(Strings.AddSongs, app.playlists::dismiss, PickerWidth) {
        TextInput(
            query,
            Strings.FindSongs,
            Modifier.fillMaxWidth(),
            hint = Strings.SearchLibrary,
            glyph = Glyph.Search,
            fill = ColorRole.Surface,
            focus = focus,
        )
        Box(Modifier.sheetList()) {
            LazyColumn(Modifier.fillMaxWidth(), list) {
                items(songs, key = { it.id }, contentType = { 0 }) { track ->
                    val isKnown = track.id in known
                    val isPicked = track.id in picked
                    SheetRow(
                        { picked = if (isPicked) picked - track.id else picked + track.id },
                        isEnabled = !isKnown,
                        isSelected = isPicked || isKnown,
                    ) {
                        Cover(app.coverOf(track), SheetArt, 9.dp, Modifier.size(SheetArt))
                        Column(Modifier.weight(1f)) {
                            Label(track.title, SongName, ColorRole.Ink)
                            Label(Strings.artist(track), SongArtist, ColorRole.Text)
                        }
                        PickMark(isPicked || isKnown)
                    }
                }
            }
            ListScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
        DialogButtons {
            CancelButton(app)
            PillButton(
                if (picked.isEmpty()) Strings.AddSongs else Strings.addSongs(picked.size),
                { scope.launch { app.playlists.add(playlist.id, app.library.tracks(sort = LibraryOrder).filter { it.id in picked }) } },
                ColorRole.OnPrimary.producer(),
                glyph = Glyph.Add,
                fill = ColorRole.Primary.producer(),
                isEnabled = picked.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun PickMark(isOn: Boolean) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(20.dp).drawBehind {
            if (isOn) {
                drawCircle(palette[ColorRole.Primary])
            } else {
                val line = 1.dp.toPx()
                drawCircle(palette[ColorRole.Muted], (size.minDimension - line) / 2, style = Stroke(line))
            }
        },
        Alignment.Center,
    ) { if (isOn) Icon(Glyph.Check, 16.dp, ColorRole.OnPrimary.producer()) }
}

@Composable
private fun SheetRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    isSelected: Boolean? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .fillMaxWidth()
            .control(onClick, ColorRole.Ink.producer(), corners = SheetCorners, isEnabled = isEnabled, isSelected = isSelected)
            .padding(8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
        content,
    )
}

@Composable
private fun SheetSymbol(glyph: Glyph) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(SheetArt).drawBehind { drawRoundRect(palette[ColorRole.Tonal], cornerRadius = CornerRadius(9.dp.toPx())) },
        Alignment.Center,
    ) { Icon(glyph, 20.dp, ColorRole.OnTonal.producer()) }
}

/** As wide as the dialog allows, so that the fill of a row goes beyond the text, and not as high as the window. */
@Composable
private fun Modifier.sheetList(): Modifier = padding(vertical = 10.dp).wider(6.dp).fillMaxWidth().heightIn(max = LocalMetrics.current.window.height * 0.45f)

/** Lets the content reach [by] beyond both sides of its place. */
private fun Modifier.wider(by: Dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra * 2))
    layout(placeable.width - extra * 2, placeable.height) { placeable.place(-extra, 0) }
}

/** As the songs of the library are at first. */
private val LibraryOrder = TrackSort(TrackColumn.Added, descending = true)
private val PickerWidth = 410.dp
private val SheetArt = 38.dp
private val SheetCorners = Corners(12.dp)
private val FieldLabel = Type.Tab.copy(fontSize = 13.sp)
private val SheetFact = Type.MenuHint.copy(fontSize = 12.5.sp)
private val SongName = Type.QueueItem
private val SongArtist = Type.QueueArtist
