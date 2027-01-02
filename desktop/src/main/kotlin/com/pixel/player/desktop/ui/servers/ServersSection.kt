package com.pixel.player.desktop.ui.servers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.settings.AddButton
import com.pixel.player.desktop.ui.settings.RowButton
import com.pixel.player.desktop.ui.settings.SettingsRow
import com.pixel.player.desktop.ui.settings.SettingsSection

/** The servers in the settings, each with a menu of its own. */
@Composable
fun ServersSection(app: AppState) {
    val servers by app.library.servers.state.collectAsState()
    SettingsSection(Glyph.Server, Strings.Servers, action = { AddButton(Strings.AddServer, app.servers::startAdding) }) {
        if (servers.all.isEmpty()) {
            SettingsRow(Strings.NoServers) {
                PillButton(
                    Strings.AddServer,
                    app.servers::startAdding,
                    ColorRole.OnTonal.producer(),
                    glyph = Glyph.Add,
                    fill = ColorRole.Tonal.producer(),
                    height = 32.dp,
                )
            }
        }
        for (status in servers.all) {
            key(status.server.id) {
                SettingsRow(
                    status.server.name,
                    "${Strings.service(status.server)} · ${Strings.serverState(status)}",
                    Glyph.Server,
                    isWarning = status.problem != null && !status.isOffline,
                ) {
                    val anchor = rememberAnchor()
                    RowButton(Glyph.More, Strings.moreFor(status.server.name), anchor.modifier) {
                        app.menus.open(anchor.bounds, app.servers.menuOf(status))
                    }
                }
            }
        }
    }
}
