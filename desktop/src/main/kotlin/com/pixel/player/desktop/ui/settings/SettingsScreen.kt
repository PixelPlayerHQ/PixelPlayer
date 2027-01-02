package com.pixel.player.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Appearance
import com.pixel.player.desktop.ui.MotionChoice
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.VolumeSlider
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.tooltip
import com.pixel.player.desktop.ui.language.Language
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.sectionSize
import com.pixel.player.desktop.ui.shell.outputMenu
import com.pixel.player.desktop.ui.shell.outputName
import kotlin.math.roundToInt

/** Everything that a person can choose once. [servers] is a section of its own, between the lyrics and the app. */
@Composable
fun SettingsScreen(app: AppState, servers: @Composable () -> Unit = {}) {
    val width = LocalContentWidth.current
    val inset = (width * 0.027f).coerceIn(18.dp, 40.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = inset, end = inset, bottom = 22.dp)) {
        PageHeading(Strings.Settings)
        if (width < TWO_COLUMNS) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppearanceSection(app)
                PlaybackSection(app)
                LibrarySection(app)
                LyricsSection(app)
                servers()
                AboutSection(app)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(inset)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) {
                    AppearanceSection(app)
                    PlaybackSection(app)
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(11.dp)) {
                    LibrarySection(app)
                    LyricsSection(app)
                    servers()
                    AboutSection(app)
                }
            }
        }
    }
}

@Composable
internal fun PageHeading(title: String, size: TextUnit = sectionSize()) {
    Box(Modifier.heightIn(min = 82.dp), Alignment.CenterStart) {
        Label(title, Type.Section.copy(fontSize = size), ColorRole.Ink, Modifier.semantics { heading() }, maxLines = 2)
    }
}

@Composable
private fun AppearanceSection(app: AppState) {
    val settings = app.settings.value
    SettingsSection(Glyph.Appearance, Strings.Appearance, rows = {
        SettingsRow(Strings.Theme, height = TALL_ROW) {
            Tabs(
                Themes,
                settings.appearance,
                { app.settings.update { copy(appearance = it) } },
                height = 33.dp,
                padding = 12.dp,
                quietFill = ColorRole.Raised.producer(),
                quietColor = ColorRole.Text.producer(),
                glyph = { theme ->
                    when (theme) {
                        Appearance.System -> Glyph.Computer
                        Appearance.Light -> Glyph.Sun
                        Appearance.Dark -> Glyph.Moon
                    }
                },
            )
        }
        SettingsRow(Strings.AlbumColors, Strings.AlbumColorsDetail, height = TALL_ROW) {
            SettingsSwitch(settings.hasAlbumColors, Strings.AlbumColors, { app.settings.update { copy(hasAlbumColors = !hasAlbumColors) } })
        }
        SettingsRow(Strings.Motion, height = TALL_ROW) {
            val anchor = rememberAnchor()
            ChoiceButton(Strings.motion(settings.motion), anchor) {
                app.menus.open(
                    anchor.bounds,
                    MotionChoice.entries.map { choice ->
                        MenuEntry.Item(Strings.motion(choice), isChecked = choice == app.settings.value.motion) {
                            app.settings.update { copy(motion = choice) }
                        }
                    },
                )
            }
        }
        SettingsRow(Strings.Language, height = TALL_ROW) {
            val anchor = rememberAnchor()
            val chosen = Language.of(settings.language)
            ChoiceButton(chosen?.label ?: Strings.FollowSystem, anchor) {
                app.menus.open(
                    anchor.bounds,
                    listOf(MenuEntry.Item(Strings.FollowSystem, isChecked = chosen == null) { app.speak(null) }, MenuEntry.Divider) +
                        Language.entries.map { MenuEntry.Item(it.label, isChecked = it == chosen) { app.speak(it) } },
                )
            }
        }
    })
}

private val Themes get() = listOf(
    Appearance.System to Strings.FollowSystem,
    Appearance.Light to Strings.LightTheme,
    Appearance.Dark to Strings.DarkTheme,
)

@Composable
private fun PlaybackSection(app: AppState) {
    val settings by app.player.settings.collectAsState()
    SettingsSection(Glyph.Play, Strings.PlaybackMenu, rows = {
        SettingsRow(Strings.Crossfade, height = TALL_ROW) {
            val seconds = settings.crossfadeMs / 1000
            VolumeSlider(
                seconds / MAX_CROSSFADE_S,
                onChange = { app.player.setCrossfade((it * MAX_CROSSFADE_S).roundToInt() * 1000) },
                ColorRole.Primary.producer(),
                Modifier.width(127.dp),
                label = Strings.Crossfade,
                keyStep = 1 / MAX_CROSSFADE_S,
            )
            Box(Modifier.widthIn(min = 30.dp)) {
                // The longest ones keep the slider where it is while it is moved.
                for (longest in listOf(0, MAX_CROSSFADE_S.toInt())) {
                    Label(Strings.crossfade(longest), Type.FormFigure, ColorRole.Primary, Modifier.alpha(0f).clearAndSetSemantics {})
                }
                Label(Strings.crossfade(seconds), Type.FormFigure, ColorRole.Primary)
            }
        }
        SettingsRow(Strings.VolumeLeveling, height = TALL_ROW) {
            if (Host.isMac) {
                // The menu bar has the choice between songs and albums.
                val isOn = settings.replayGain != ReplayGainMode.Off
                SettingsSwitch(isOn, Strings.VolumeLeveling, { app.player.setReplayGain(if (isOn) ReplayGainMode.Off else ReplayGainMode.Track) })
            } else {
                val anchor = rememberAnchor()
                ChoiceButton(Strings.replayGain(settings.replayGain), anchor) {
                    app.menus.open(
                        anchor.bounds,
                        ReplayGainMode.entries.map { mode -> MenuEntry.Item(Strings.replayGain(mode), isChecked = mode == settings.replayGain) { app.player.setReplayGain(mode) } },
                    )
                }
            }
        }
        SettingsRow(Strings.Output, height = TALL_ROW) {
            val playback by app.player.state.collectAsState()
            val anchor = rememberAnchor()
            ChoiceButton(playback.outputName, anchor, Modifier.widthIn(max = 260.dp)) { app.menus.open(anchor.bounds, app.outputMenu()) }
        }
        SettingsRow(Strings.Equalizer, glyph = Glyph.Equalizer, height = TALL_ROW, onClick = { app.go(Screen.Equalizer) })
    })
}

@Composable
private fun LibrarySection(app: AppState) {
    val library by app.library.state.collectAsState()
    SettingsSection(
        Glyph.Folders,
        Strings.Library,
        action = { AddButton(Strings.AddMusicFolder, app::addFolder) },
        rows = {
            var away by remember { mutableStateOf(emptySet<String>()) }
            LaunchedEffect(library.folders, library.scan == null) {
                away = app.library.unreadableFolders()
            }
            library.folders.forEach { path ->
                SettingsRow(
                    path.trimEnd('/').substringAfterLast('/').ifEmpty { path },
                    detail = if (path in away) Strings.FolderNotReadable else null,
                    glyph = Glyph.Folders,
                    isWarning = true,
                    modifier = Modifier.tooltip { Strings.folder(path) },
                ) {
                    RowButton(Glyph.Minus, Strings.RemoveFolder) { app.library.removeFolder(path) }
                }
            }
            val scan = library.scan
            SettingsRow(
                Strings.RescanLibrary,
                detail = if (scan != null) Strings.scanning(scan.done, scan.total) else Strings.songs(library.trackCount),
            ) {
                PillButton(
                    Strings.Rescan,
                    app.library::rescan,
                    ColorRole.OnTonal.producer(),
                    glyph = Glyph.Reset,
                    fill = ColorRole.Tonal.producer(),
                    height = 32.dp,
                    padding = 14.dp,
                    iconSize = 17.dp,
                    gap = 9.dp,
                    style = Type.Action.copy(fontSize = 13.sp),
                    isEnabled = scan == null,
                )
            }
        },
    )
}

@Composable
private fun LyricsSection(app: AppState) {
    val isOn = app.settings.value.searchesLyrics
    SettingsSection(Glyph.Lyrics, Strings.Lyrics, rows = {
        SettingsRow(Strings.OnlineSearch, Strings.OnlineSearchDetail) {
            SettingsSwitch(isOn, Strings.OnlineSearch, { app.settings.update { copy(searchesLyrics = !searchesLyrics) } })
        }
    })
}

@Composable
private fun AboutSection(app: AppState) {
    SettingsSection(Glyph.Info, Strings.About, rows = {
        SettingsRow(Strings.AppName, Strings.version(appVersion), glyph = Glyph.Logo, onClick = { app.go(Screen.About) })
    })
}

private const val MAX_CROSSFADE_S = 12f
private val TWO_COLUMNS = 860.dp
