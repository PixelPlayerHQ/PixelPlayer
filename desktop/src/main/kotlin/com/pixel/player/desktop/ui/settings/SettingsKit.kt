package com.pixel.player.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuArrow
import com.pixel.player.desktop.ui.components.Switch
import com.pixel.player.desktop.ui.components.control

/** A heading and the rows that belong to it. [action] is a button at its end, such as one that adds something. */
@Composable
fun SettingsSection(glyph: Glyph, title: String, action: @Composable () -> Unit = {}, rows: @Composable () -> Unit) {
    val primary = ColorRole.Primary.producer()
    Column {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp).height(37.dp).padding(start = 4.dp, end = 2.dp),
            Arrangement.spacedBy(9.dp),
            Alignment.CenterVertically,
        ) {
            Icon(glyph, 20.dp, primary)
            Label(title, Type.SettingsSection, primary, Modifier.weight(1f).semantics { heading() })
            action()
        }
        SettingsGroup(rows)
    }
}

/** The button with a plus at the end of a heading. */
@Composable
fun AddButton(label: String, onClick: () -> Unit) {
    IconButton(Glyph.Add, label, onClick, color = ColorRole.Primary.producer())
}

/** The surface that rows share. */
@Composable
fun SettingsGroup(rows: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val mix = if (palette.colors.isDark) MIX_DARK else MIX_LIGHT
            val fill = palette[ColorRole.Raised].copy(alpha = mix).compositeOver(palette[ColorRole.Surface])
            drawRoundRect(fill, cornerRadius = CornerRadius(18.dp.toPx()))
        },
    ) { rows() }
}

/**
 * One line of a [SettingsGroup]. Every row but the first has a line above it.
 *
 * @param onClick makes a button of the whole row, for one that leads somewhere.
 * @param isWarning lets the [detail] stand out.
 */
@Composable
fun SettingsRow(
    title: String,
    detail: String? = null,
    glyph: Glyph? = null,
    height: Dp = ROW,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    val palette = LocalPalette.current
    val ink = ColorRole.Ink.producer()
    var isFirst by remember { mutableStateOf(true) }
    Row(
        Modifier
            .fillMaxWidth()
            .onPlaced { isFirst = it.positionInParent().y < 1f }
            .drawBehind {
                if (isFirst) return@drawBehind
                val inset = 18.dp.toPx()
                drawRect(palette[ColorRole.Line], Offset(inset, 0f), Size(size.width - inset * 2, 1.dp.toPx()))
            }
            .then(if (onClick != null) Modifier.control(onClick, ink, corners = RowCorners, feedback = Feedback.Row) else Modifier)
            .then(modifier)
            .heightIn(min = height)
            .padding(start = 19.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        Arrangement.spacedBy(11.dp),
        Alignment.CenterVertically,
    ) {
        if (glyph == Glyph.Logo) {
            Icon(glyph, 24.dp, ColorRole.Primary.producer())
        } else if (glyph != null) {
            Icon(glyph, 20.dp, ColorRole.Text.producer())
        }
        Column(Modifier.weight(1f)) {
            Label(title, Type.SettingsLabel, ink)
            if (detail != null) {
                Label(detail, Type.SettingsDetail, if (isWarning) ColorRole.Accent else ColorRole.Muted, maxLines = 3)
            }
        }
        if (onClick != null) RowMark(Glyph.Forward)
        content()
    }
}

/** An icon that says where a row leads, in the middle of where other rows have a button. */
@Composable
private fun RowMark(glyph: Glyph) {
    Box(Modifier.padding(horizontal = 6.dp)) { Icon(glyph, 20.dp, ColorRole.Text.producer()) }
}

@Composable
fun SettingsSwitch(isOn: Boolean, label: String, onToggle: () -> Unit) = Switch(isOn, label, onToggle, size = DpSize(44.dp, 26.dp))

/** A button that is only an icon, at the end of a row. */
@Composable
fun RowButton(glyph: Glyph, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(glyph, label, onClick, modifier, size = DpSize(32.dp, 32.dp))
}

/** The current one of several choices. A click opens the others. */
@Composable
fun ChoiceButton(text: String, anchor: Anchor, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = ColorRole.Text.producer()
    Row(
        modifier.then(anchor.modifier).control(onClick, color).height(36.dp).padding(start = 12.dp, end = 9.dp),
        Arrangement.spacedBy(11.dp),
        Alignment.CenterVertically,
    ) {
        Label(text, Type.Body, color, Modifier.weight(1f, fill = false))
        MenuArrow(anchor, 16.dp, color)
    }
}

/** With a control, and without one. */
internal val TALL_ROW = 56.dp
private val ROW = 49.5.dp
private val RowCorners = Corners(18.dp)
private const val MIX_DARK = 0.44f
private const val MIX_LIGHT = 0.53f
