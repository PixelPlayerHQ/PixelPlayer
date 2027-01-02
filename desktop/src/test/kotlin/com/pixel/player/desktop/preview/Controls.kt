package com.pixel.player.desktop.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.RunPlaybackClock
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.RowState
import com.pixel.player.desktop.ui.components.SeekBar
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.ToggleIconButton
import com.pixel.player.desktop.ui.components.TransportGroup
import com.pixel.player.desktop.ui.components.TransportSizes
import com.pixel.player.desktop.ui.components.VolumeSlider
import com.pixel.player.desktop.ui.components.rowSurface

/** Every shared component at rest, for a look at all of them at once. */
@Composable
fun Controls(app: AppState) {
    val palette = LocalPalette.current
    RunPlaybackClock(app.clock, isPlaying = true, itemKey = null)
    Column(
        Modifier.fillMaxSize().drawBehind { drawRect(palette[ColorRole.Surface]) }.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph.entries.chunked(21).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { Icon(it, 24.dp, ColorRole.Ink.producer()) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton("Play all", {}, ColorRole.OnPrimary.producer(), glyph = Glyph.Play, fill = ColorRole.Primary.producer())
            PillButton("Shuffle", {}, ColorRole.OnAccent.producer(), glyph = Glyph.Shuffle, fill = ColorRole.Accent.producer())
            PillButton("Reset", {}, ColorRole.Text.producer(), glyph = Glyph.Reset, fill = ColorRole.Raised.producer())
            IconButton(Glyph.Settings, "Settings", {})
            IconButton(Glyph.Back, "Back", {}, isEnabled = false)
            ToggleIconButton(Glyph.Shuffle, "Shuffle", true, {})
            Tabs(listOf(PanelTab.Queue to "Queue", PanelTab.Lyrics to "Lyrics"), PanelTab.Queue, {})
            Tabs(listOf(PanelTab.Queue to "Queue", PanelTab.Lyrics to "Lyrics"), PanelTab.Lyrics, {}, isOverPhoto = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TransportGroup(true, true, TransportSizes(DpSize(59.dp, 41.dp), DpSize(78.dp, 45.dp)), {}, {}, {})
            SeekBar(app.clock, 127_000, true, ColorRole.Primary.producer(), ColorRole.Surface.producer(), Modifier.width(220.dp))
            SeekBar(app.clock, 127_000, false, ColorRole.Primary.producer(), ColorRole.Surface.producer(), Modifier.width(160.dp))
            VolumeSlider(0.68f, {}, ColorRole.Primary.producer(), Modifier.width(87.dp))
            Cover(5, 62.dp, 14.dp, Modifier.size(62.dp))
            Cover(null, 62.dp, 14.dp, Modifier.size(62.dp))
        }
        listOf(
            "Rest" to Row(),
            "Hover" to Row(isHovered = true),
            "Selected" to Row(isSelected = true, joinsBelow = true),
            "Selected, hover" to Row(isHovered = true, isSelected = true, joinsAbove = true, joinsBelow = true),
            "Selected, lead" to Row(isSelected = true, isLead = true, joinsAbove = true),
        ).let { rows ->
            Column {
                rows.forEach { (name, state) ->
                    Box(Modifier.fillMaxWidth().height(41.dp).rowSurface(state, palette).padding(start = 12.dp), Alignment.CenterStart) {
                        Label(name, Type.RowTitle, ColorRole.Ink)
                    }
                }
            }
        }
    }
}

private class Row(
    override val isHovered: Boolean = false,
    override val isSelected: Boolean = false,
    override val isLead: Boolean = false,
    override val joinsAbove: Boolean = false,
    override val joinsBelow: Boolean = false,
) : RowState
