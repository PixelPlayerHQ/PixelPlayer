package com.pixel.player.desktop.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.StatusColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.theme.well
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Dialog
import com.pixel.player.desktop.ui.components.DialogButtons
import com.pixel.player.desktop.ui.components.DialogHost
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.TextInput

/** Whichever dialog about servers is open. */
@Composable
fun ServerDialogs(app: AppState) = DialogHost(app.servers.dialog) { dialog ->
    when (dialog) {
        is ServerDialog.Login -> LoginDialog(app, dialog)
        is ServerDialog.Rename -> RenameDialog(app, dialog.server)
        is ServerDialog.Remove -> RemoveDialog(app, dialog)
        is ServerDialog.ChangeAccount -> ChangeAccountDialog(app, dialog)
    }
}

@Composable
private fun LoginDialog(app: AppState, dialog: ServerDialog.Login) {
    val scope = rememberCoroutineScope()
    val form = remember(dialog) { LoginForm(dialog, app.library.servers, scope) { app.servers.finish(dialog, it) } }
    DisposableEffect(form) { onDispose(form::close) }
    val first = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    LaunchedEffect(form) { (if (dialog.server == null) first else password).requestFocus() }
    val isShort = LocalMetrics.current.window.height <= SHORT
    val gap = if (isShort) 12.dp else 20.dp
    val palette = LocalPalette.current
    Dialog(
        dialog.server?.let { Strings.signInTo(it.name) } ?: Strings.AddServer,
        app.servers::dismiss,
        width = 450.dp,
        symbol = Glyph.Server,
        sides = 28.dp,
        ends = if (isShort) 18.dp else 26.dp,
    ) {
        if (dialog.server == null) {
            Label(Strings.ServerType, Type.FieldLabel, ColorRole.Text)
            Tabs(
                Kinds,
                form.kind,
                { form.kind = it },
                Modifier.padding(top = 8.dp, bottom = gap).fillMaxWidth(),
                height = 38.dp,
                quietFill = { if (palette.colors.isDark) palette[ColorRole.Surface] else palette.colors.well },
                quietEdge = { if (palette.colors.isDark) Color.Transparent else palette[ColorRole.Line] },
                quietColor = ColorRole.Text.producer(),
                chosenFill = ColorRole.Tonal,
                chosenColor = ColorRole.OnTonal,
                shares = KindShares,
            )
        }
        Field(Strings.ServerAddress, form.address, form::submit, first, hint = Strings.ServerAddressHint)
        Field(Strings.UserName, form.userName, form::submit)
        PasswordField(form, password)
        TestLine(form, Modifier.padding(bottom = gap))
        Column(
            Modifier
                .drawBehind { drawRect(palette[ColorRole.Line], size = Size(size.width, 1.dp.toPx())) }
                .padding(top = gap),
        ) {
            DialogButtons {
                PillButton(Strings.Cancel, app.servers::dismiss, ColorRole.Ink.producer())
                PillButton(
                    if (dialog.server == null) Strings.AddServer else Strings.Save,
                    form::finish,
                    ColorRole.OnPrimary.producer(),
                    glyph = if (dialog.server == null) Glyph.Add else null,
                    fill = ColorRole.Primary.producer(),
                    isEnabled = form.isReady,
                )
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    text: TextFieldState,
    onEnter: () -> Unit,
    focus: FocusRequester = remember { FocusRequester() },
    hint: String = "",
) {
    Label(label, Type.FieldLabel, ColorRole.Text)
    TextInput(
        text,
        label,
        Modifier.padding(top = 7.dp, bottom = 17.dp).fillMaxWidth(),
        hint = hint,
        height = 44.dp,
        radius = 10.dp,
        padding = 12.dp,
        fill = ColorRole.Surface,
        focus = focus,
        style = Type.Field,
        onEnter = onEnter,
    )
}

@Composable
private fun PasswordField(form: LoginForm, focus: FocusRequester) {
    var isRevealed by remember(form) { mutableStateOf(false) }
    Label(Strings.Password, Type.FieldLabel, ColorRole.Text)
    TextInput(
        form.password,
        Strings.Password,
        Modifier.padding(top = 7.dp, bottom = 10.dp).fillMaxWidth(),
        height = 44.dp,
        radius = 10.dp,
        padding = 12.dp,
        endPadding = 5.dp,
        fill = ColorRole.Surface,
        focus = focus,
        style = Type.Field,
        onEnter = form::submit,
        isSecret = true,
        isRevealed = isRevealed,
    ) {
        IconButton(
            if (isRevealed) Glyph.EyeOff else Glyph.Eye,
            if (isRevealed) Strings.HidePassword else Strings.ShowPassword,
            { isRevealed = !isRevealed },
            size = DpSize(34.dp, 34.dp),
            iconSize = 19.dp,
        )
    }
}

/** The button that tests, and beside it what came of that. */
@Composable
private fun TestLine(form: LoginForm, modifier: Modifier) {
    val palette = LocalPalette.current
    val check = form.check
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        PillButton(
            Strings.TestConnection,
            form::test,
            ColorRole.Ink.producer(),
            fill = { palette[ColorRole.Ink].copy(alpha = SHADE) },
            height = 34.dp,
            padding = 14.dp,
            style = Type.Action.copy(fontSize = Type.FieldLabel.fontSize),
            isEnabled = check !is LoginForm.Check.Running,
        )
        val color = ColorProducer {
            when (check) {
                is LoginForm.Check.Passed -> StatusColors.of(palette.colors).success
                is LoginForm.Check.Refused -> StatusColors.of(palette.colors).error
                else -> palette[ColorRole.Text]
            }
        }
        Row(
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            val text = when (check) {
                null -> return@Row
                is LoginForm.Check.Running -> Strings.Testing
                is LoginForm.Check.Passed -> Strings.Connected
                is LoginForm.Check.Refused -> check.reason
            }
            if (check is LoginForm.Check.Passed) Icon(Glyph.Tick, 17.dp, color)
            Label(text, Type.FieldStatus, color, maxLines = 3)
        }
    }
}

@Composable
private fun RenameDialog(app: AppState, server: Server) {
    val name = remember(server.id) { TextFieldState(server.name, TextRange(0, server.name.length)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(server.id) { focus.requestFocus() }
    val finish = { app.servers.rename(server, name.text.toString()) }
    Dialog(Strings.RenameServer, app.servers::dismiss) {
        Field(Strings.ServerName, name, { if (name.text.isNotBlank()) finish() }, focus)
        DialogButtons {
            PillButton(Strings.Cancel, app.servers::dismiss, ColorRole.Ink.producer())
            PillButton(
                Strings.Save, finish, ColorRole.OnPrimary.producer(),
                fill = ColorRole.Primary.producer(), isEnabled = name.text.isNotBlank(),
            )
        }
    }
}

@Composable
private fun RemoveDialog(app: AppState, dialog: ServerDialog.Remove) {
    Dialog(Strings.removeServer(dialog.server.name), app.servers::dismiss) {
        Label(Strings.removeServerText(dialog.downloads), Type.Note, ColorRole.Text, Modifier.padding(bottom = 22.dp), maxLines = 4)
        DialogButtons {
            PillButton(Strings.Cancel, app.servers::dismiss, ColorRole.Ink.producer())
            PillButton(Strings.Remove, { app.servers.remove(dialog.server) }, ColorRole.OnPrimary.producer(), fill = ColorRole.Primary.producer())
        }
    }
}

/** Return cancels: what would be deleted does not come back. */
@Composable
private fun ChangeAccountDialog(app: AppState, dialog: ServerDialog.ChangeAccount) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(dialog) { cancel.requestFocus() }
    Dialog(Strings.ChangeAccountTitle, app.servers::dismiss) {
        Label(Strings.changeAccountText(dialog.loss), Type.Note, ColorRole.Text, Modifier.padding(bottom = 22.dp), maxLines = 6)
        DialogButtons {
            PillButton(Strings.ChangeAccount, { app.servers.changeAccount(dialog) }, ColorRole.Ink.producer())
            PillButton(
                Strings.Cancel, app.servers::dismiss, ColorRole.OnPrimary.producer(), Modifier.focusRequester(cancel),
                fill = ColorRole.Primary.producer(),
            )
        }
    }
}

private val Kinds = ServerKind.entries.map { it to Strings.service(it) }
private val KindShares = listOf(1.55f, 1f)
private val SHORT = 645.dp
private const val SHADE = 0.08f
