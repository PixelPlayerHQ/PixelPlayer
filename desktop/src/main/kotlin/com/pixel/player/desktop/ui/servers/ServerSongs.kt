package com.pixel.player.desktop.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.server.ServerProblem
import com.pixel.player.desktop.server.ServerStatus
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.SongsScreen

/** All songs of the current source. Those of a server have a strip above them that tells how it is. */
@Composable
fun SourceSongs(app: AppState) {
    val library by app.library.state.collectAsState()
    val servers by app.library.servers.state.collectAsState()
    val status = servers[library.source] ?: return SongsScreen(app, Strings.Songs, TrackFilter.All)
    Column(Modifier.fillMaxSize()) {
        ServerStrip(app, status)
        if (library.trackCount == 0 && status.sync != null) {
            LoadingSongs()
        } else {
            val filter = if (app.servers.showsDownloaded) TrackFilter.Downloaded else TrackFilter.All
            SongsScreen(app, Strings.Songs, filter)
        }
    }
}

@Composable
private fun ServerStrip(app: AppState, status: ServerStatus) {
    val palette = LocalPalette.current
    val servers = app.library.servers
    val server = status.server
    val files by servers.files.collectAsState()
    val isNarrow = LocalContentWidth.current < 600.dp
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(palette[ColorRole.Dock]) }
            .padding(start = if (isNarrow) 20.dp else 28.dp, end = if (isNarrow) 13.dp else 24.dp, top = 17.dp, bottom = 17.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).drawBehind { drawRoundRect(palette[ColorRole.Tonal], cornerRadius = CornerRadius(16.dp.toPx())) },
            Alignment.Center,
        ) { Icon(Glyph.Server, 27.dp, ColorRole.OnTonal.producer()) }
        Column(Modifier.weight(1f)) {
            NameLabel(server.name, Type.ServerName, ColorRole.StageText.producer())
            val loading = files.loading.size
            val facts = listOfNotNull(
                Strings.service(server),
                Strings.serverState(status),
                if (loading > 0) Strings.downloading(loading) else null,
            )
            Label(facts.joinToString("  ·  "), Type.Summary, ColorRole.StageSub, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        DownloadedFilter(app, isNarrow)
        ServerAction(app, status)
    }
}

@Composable
private fun DownloadedFilter(app: AppState, isNarrow: Boolean) {
    val isOn = app.servers.showsDownloaded
    val toggle = { app.servers.showsDownloaded = !isOn }
    val color = (if (isOn) ColorRole.OnTonal else ColorRole.Text).producer()
    val fill = (if (isOn) ColorRole.Tonal else ColorRole.Raised).producer()
    if (isNarrow) {
        IconButton(Glyph.Saved, Strings.Downloaded, toggle, color = color, fill = fill, isSelected = isOn)
    } else {
        PillButton(Strings.Downloaded, toggle, color, glyph = Glyph.Saved, fill = fill, isSelected = isOn)
    }
}

/** What helps in the state of the server: read it again, or what its problem needs. */
@Composable
private fun ServerAction(app: AppState, status: ServerStatus) {
    val servers = app.library.servers
    val server = status.server
    if (status.isReachable) {
        IconButton(Glyph.Reset, Strings.RefreshLibrary, { servers.sync(server.id) }, isEnabled = status.sync == null)
        return
    }
    val needsLogin = !status.isOffline && (status.problem == ServerProblem.WrongLogin || status.problem == ServerProblem.KeychainRefused)
    PillButton(
        if (needsLogin) Strings.SignIn else if (status.isOffline) Strings.GoOnline else Strings.Retry,
        {
            when {
                needsLogin -> app.servers.startSignIn(server)
                status.isOffline -> servers.setOffline(server.id, false)
                else -> servers.sync(server.id)
            }
        },
        ColorRole.OnTonal.producer(),
        glyph = Glyph.Reset,
        fill = ColorRole.Tonal.producer(),
        isEnabled = status.sync == null,
    )
}

@Composable
private fun LoadingSongs() {
    Column(
        Modifier.fillMaxSize(),
        Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(Glyph.Server, 35.dp, ColorRole.Muted.producer())
        Label(Strings.LoadingSongs, Type.Body, ColorRole.Muted)
    }
}
