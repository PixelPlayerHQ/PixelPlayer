package com.pixel.player.desktop.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.engine.EqualizerSettings
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor

/** The mixer on the library surface. */
@Composable
fun EqualizerScreen(app: AppState) {
    val settings by app.player.settings.collectAsState()
    val equalizer = settings.equalizer
    val window = LocalMetrics.current.window
    val width = LocalContentWidth.current
    val inset = (width * 0.033f).coerceIn(20.dp, 50.dp)
    val size = if (width <= 474.dp) 28.sp else if (width <= 690.dp) 33.sp else if (LocalMetrics.current.isWide) 43.sp else 38.sp
    Column(Modifier.fillMaxSize().padding(horizontal = inset)) {
        Row(
            Modifier.fillMaxWidth().height((window.height * 0.12f).coerceIn(76.dp, 110.dp)),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Label(Strings.Equalizer, Type.Section.copy(fontSize = size), ColorRole.Ink, Modifier.semantics { heading() })
            PowerSwitch(equalizer.isEnabled) { app.player.setEqualizer(equalizer.copy(isEnabled = !equalizer.isEnabled)) }
        }
        PresetRow(app, equalizer)
        Mixer(
            equalizer,
            width - inset * 2,
            onChange = app.player::setEqualizer,
            Modifier.weight(1f).fillMaxWidth().padding(top = (window.height * 0.06f).coerceIn(26.dp, 78.dp)),
        )
        Label(
            Strings.FrequencyUnit,
            Type.Summary,
            if (equalizer.isEnabled) ColorRole.Muted.producer() else ColorRole.Muted.producer(BYPASSED_ALPHA),
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = (window.height * 0.035f).coerceIn(10.dp, 38.dp), bottom = (window.height * 0.04f).coerceIn(16.dp, 52.dp)),
        )
    }
}

@Composable
private fun PresetRow(app: AppState, equalizer: EqualizerSettings) {
    val anchor = rememberAnchor()
    val text = ColorRole.Text.producer()
    val raised = ColorRole.Raised.producer()
    fun choose(preset: MixerPreset) = app.player.setEqualizer(preset.applyTo(app.player.settings.value.equalizer))
    val active = MixerPreset.of(equalizer)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) {
        Label(Strings.Preset, Type.Body, text)
        Row(
            anchor.modifier
                .control(
                    onClick = {
                        val items = MixerPreset.entries.map { preset ->
                            MenuEntry.Item(preset.label, isChecked = preset == active) { choose(preset) }
                        }
                        app.menus.open(anchor.bounds, listOf(MenuEntry.Title(Strings.EqualizerPreset)) + items)
                    },
                    foreground = text,
                    fill = raised,
                    corners = PresetCorners,
                )
                .height(38.dp)
                .widthIn(min = 170.dp)
                .padding(horizontal = 16.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Label(active?.label ?: Strings.CustomPreset, Type.Button, text)
            Icon(Glyph.Down, 18.dp, text)
        }
        Spacer(Modifier.weight(1f))
        PillButton(Strings.Reset, { choose(MixerPreset.Flat) }, text, glyph = Glyph.Reset, fill = raised)
    }
}

/** The state in words and the switch. Everything that reacts to the pointer stays within the track. */
@Composable
private fun PowerSwitch(isOn: Boolean, onToggle: () -> Unit) {
    val palette = LocalPalette.current
    val position = animateFloatAsState(if (isOn) 1f else 0f, Motion.tween(Motion.STATE))
    val track = fadingColor(if (isOn) ColorRole.Primary else ColorRole.Raised)
    val thumb = fadingColor(if (isOn) ColorRole.OnPrimary else ColorRole.Muted)
    val ink = ColorRole.Ink.producer()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(
            if (isOn) Strings.On else Strings.Off,
            Type.Button.copy(fontSize = 15.sp),
            ink,
            Modifier.clearAndSetSemantics {},
        )
        Box(
            Modifier
                .size(50.dp, 30.dp)
                .control(onToggle, ink, label = Strings.Equalizer, fill = track, role = Role.Switch)
                .semantics { toggleableState = if (isOn) ToggleableState.On else ToggleableState.Off }
                .drawBehind {
                    val radius = 11.dp.toPx()
                    val start = 4.dp.toPx() + radius
                    val x = start + (size.width - start * 2) * position.value
                    drawCircle(thumb(), radius, Offset(x, size.height / 2))
                    if (isOn) {
                        val side = 16.dp.toPx()
                        with(Glyph.Check) {
                            draw(palette[ColorRole.Primary].copy(alpha = position.value), side, Offset(x - side / 2, (size.height - side) / 2))
                        }
                    }
                },
        )
    }
}

/** The presets of the design. Every one leaves enough headroom for the bands it raises. */
private enum class MixerPreset(val label: String, private val preamp: Int, private vararg val bands: Int) {
    Flat("Flat", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    BassBoost("Bass boost", -5, 5, 4, 3, 1, 0, 0, 0, 0, 0, 0),
    Acoustic("Acoustic", -3, 2, 3, 2, 0, -1, 1, 3, 4, 3, 2),
    Rock("Rock", -4, 4, 3, 1, -1, -2, 0, 2, 3, 4, 4),
    Vocal("Vocal", -4, -2, -1, 0, 2, 3, 4, 3, 1, 0, -1);

    private val levels = bands.map { it.toFloat() }

    fun applyTo(settings: EqualizerSettings) = settings.copy(preampDb = preamp.toFloat(), bandsDb = levels)

    companion object {
        /** Null for anything that was set by hand. */
        fun of(settings: EqualizerSettings): MixerPreset? =
            entries.firstOrNull { it.preamp.toFloat() == settings.preampDb && it.levels == settings.bandsDb }
    }
}

internal const val BYPASSED_ALPHA = 0.45f
private val PresetCorners = Corners(12.dp)
