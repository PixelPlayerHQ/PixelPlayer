package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.appearing

/** In the middle of a library surface that has nothing to show: why, and a [note] or an [action] that helps. */
@Composable
fun EmptyMessage(title: String, note: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().then(appearing(ColorRole.Surface)).padding(horizontal = 20.dp),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Label(title, Centered, ColorRole.Ink, Modifier.widthIn(max = 420.dp), maxLines = 3)
        if (note != null) Label(note, Type.Note, ColorRole.Text, Modifier.padding(top = 6.dp))
        if (action != null) {
            PillButton(
                action,
                onAction,
                ColorRole.Text.producer(),
                Modifier.padding(top = 12.dp),
                fill = ColorRole.Raised.producer(),
            )
        }
    }
}

private val Centered = Type.EmptyTitle.copy(textAlign = TextAlign.Center)
