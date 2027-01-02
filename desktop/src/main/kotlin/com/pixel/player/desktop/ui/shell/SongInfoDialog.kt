package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Dialog
import com.pixel.player.desktop.ui.components.DialogButtons
import com.pixel.player.desktop.ui.components.DialogPadding
import com.pixel.player.desktop.ui.components.DialogWidth
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.tooltip

/** What the file says about a song, and where it is: on [server], or in a folder. Escape and a press outside close it. */
@Composable
fun SongInfoDialog(track: Track, server: Server?, onDismiss: () -> Unit) {
    val done = remember { FocusRequester() }
    LaunchedEffect(track) { done.requestFocus() }
    Dialog(track.title, onDismiss) {
        Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(4.dp)) {
            val text = ColorRole.Text.producer()
            listOf(Strings.songTags(track), track.genre).forEach { if (it.isNotEmpty()) NameLabel(it, Type.Note, text) }
            val facts = Strings.fileFacts(track)
            if (facts.isNotEmpty()) Label(facts, Type.FileFacts, text)
        }
        if (server == null) {
            FilePath(track.path, Modifier.padding(bottom = 20.dp))
        } else {
            Label("${Strings.service(server)} · ${server.name}", Type.MenuHint, ColorRole.Muted, Modifier.padding(bottom = 20.dp))
        }
        DialogButtons {
            PillButton(
                Strings.Done,
                onDismiss,
                ColorRole.OnPrimary.producer(),
                Modifier.focusRequester(done),
                fill = ColorRole.Primary.producer(),
            )
        }
    }
}

/** One line where the folders in the middle give way. All of it is in the tooltip then. */
@Composable
private fun FilePath(path: String, modifier: Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val width = with(LocalDensity.current) { (DialogWidth - DialogPadding * 2).roundToPx() }
    val full = Strings.folder(path)
    val short = remember(full, width) {
        Strings.shortPath(full) { measurer.measure(it, Type.MenuHint, softWrap = false).size.width <= width }
    }
    Label(short, Type.MenuHint, ColorRole.Muted, modifier.tooltip { if (short == full) null else full }, maxLines = 3)
}
