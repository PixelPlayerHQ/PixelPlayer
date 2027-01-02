package com.pixel.player.desktop.preview

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.player.SleepTimer
import com.pixel.player.desktop.server.ServerLogin
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.AppContent
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Tooltips
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.ui.servers.ServerDialog
import com.pixel.player.desktop.ui.settings.License
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking

/** The names match the pictures in `design/mock/out` where there is one. */
val Shots = listOf(
    Shot("songs") { designState(rowY = 285) },
    Shot("songs-light", isDark = false) { designState(rowY = 285) },
    Shot("songs-wide", 1728, 1080) { designState(rowY = 315) },
    Shot("songs-small", 900, 600) { designState(rowY = 253) },
    Shot("lyrics", playsBoutIt = true) {
        app.showPanel(PanelTab.Lyrics)
        selectRange()
    },
    Shot("menu") {
        selectRange()
        click(600, 450, PointerButton.Secondary)
        press(Key.DirectionDown)
    },
    Shot("menu-song") { click(600, 245, PointerButton.Secondary) },
    Shot("info") { app.info = library.track(5) },
    Shot("focus") {
        repeat(3) { press(Key.Tab) }
    },
    Shot("search") {
        press(Key.K, isMeta = true)
        app.search("the")
    },
    Shot("sorted") { click(510, 160) },
    Shot("search-empty") { app.search("nothing like this") },
    Shot("empty-favorites") {
        library.state.update { it.copy(favorites = emptySet()) }
        app.go(Screen.Favorites)
    },
    Shot("empty-queue") { player.clearUpcoming() },
    Shot("nothing") { player.play(emptyList()) },
    Shot("lyrics-none") { app.showPanel(PanelTab.Lyrics) },
    Shot("last-row") { press(Key.MoveEnd) },
    Shot("many-songs", copies = 12) {
        app.table!!.moveLeadTo(1_000, isRange = false)
        app.table!!.moveLeadTo(1_002, isRange = true)
    },
    Shot("output-menu") { click(width - 40, height - 51) },
    Shot("info-long") {
        app.info = library.track(3).copy(
            genre = "Hip-Hop",
            path = "/Volumes/Archive/Music/Collections/2014/Various Artists/Welcome To Los Santos (Deluxe)/01. Welcome To Los Santos.flac",
        )
    },
    Shot("collapsed") { app.settings.update { copy(isSidebarCollapsed = true) } },
    Shot("no-panel", 1131, 760) { app.togglePanel() },
    Shot("medium", 1100, 700),
    Shot("paused-hover") {
        app.togglePlay()
        hover(53, 770)
    },
    Shot("seek-hover") { hover(700, 795) },
    Shot("tooltip") {
        hover(1143, 31)
        // The delay of a tooltip runs in real time.
        Thread.sleep(Tooltips.DELAY_MS + 200)
    },
    Shot("tooltip-panel") {
        hover(1206, 31)
        Thread.sleep(Tooltips.DELAY_MS + 200)
    },
    Shot("tooltip-name") {
        app.settings.update { copy(hasSmallAlbums = true) }
        open(Screen.Albums)
        settle()
        scroll(700, 400, LONG_NAMES)
        settle()
        hover(700, 250)
        Thread.sleep(Tooltips.DELAY_MS + 200)
    },
    Shot("drag") { dragRange() },
    Shot("drag-table") { dragRange(x = 700, y = 300) },
    Shot("grey-cover") { app.play(listOf(library.track(0)), 0, "") },
    Shot("grey-cover-light", isDark = false) { app.play(listOf(library.track(0)), 0, "") },
    Shot("grey-now") {
        app.play(listOf(library.track(0), library.track(5)), 0, "")
        app.openNowPlaying()
    },
    Shot("controls", 900, 600, content = { Controls(it) }),
    Shot("controls-light", 900, 600, isDark = false, content = { Controls(it) }),
    Shot("now", playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-light", isDark = false, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-wide", 1728, 1080, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-small", 900, 600, playsBoutIt = true) { app.openNowPlaying() },
    Shot("now-cover") { app.openNowPlaying() },
    Shot("now-cover-light", isDark = false) { app.openNowPlaying() },
    Shot("now-cover-wide", 1728, 1080) { app.openNowPlaying() },
    Shot("now-cover-small", 900, 600) { app.openNowPlaying() },
    Shot("albums") { open(Screen.Albums) },
    Shot("albums-light", isDark = false) { open(Screen.Albums) },
    Shot("albums-small", 900, 600) { open(Screen.Albums) },
    Shot("album") { open(Screen.Album(library.track(6).albumId)) },
    Shot("album-light", isDark = false) { open(Screen.Album(library.track(6).albumId)) },
    Shot("album-small", 900, 600) { open(Screen.Album(library.track(6).albumId)) },
    Shot("artists") { open(Screen.Artists) },
    Shot("artists-light", isDark = false) { open(Screen.Artists) },
    Shot("eq") { open(Screen.Equalizer) },
    Shot("eq-light", isDark = false) { open(Screen.Equalizer) },
    Shot("eq-small", 900, 600) { open(Screen.Equalizer) },
    Shot("empty") { showFirstRun() },
    Shot("empty-light", isDark = false) { showFirstRun() },
    Shot("empty-small", 900, 600) { showFirstRun() },
    Shot("mini", 408, 148, content = { Mini(it) }),
    Shot("mini-light", 408, 148, isDark = false, content = { Mini(it) }),
    Shot("now-paused") {
        app.openNowPlaying()
        app.togglePlay()
        app.player.setShuffle(true)
        app.player.cycleRepeat()
        app.toggleFavorite(5)
    },
    Shot("now-no-lyrics") {
        app.openNowPlaying()
        app.showPanel(PanelTab.Lyrics)
    },
    Shot("now-free", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        scroll(1000, 400, 6f)
        hover(800, 400)
    },
    Shot("now-end", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        scroll(1000, 400, 30f)
    },
    Shot("now-nothing") {
        app.openNowPlaying()
        player.play(emptyList())
    },
    Shot("now-menu") {
        app.openNowPlaying()
        settle()
        click(1100, 40)
    },
    Shot("now-focus", playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        repeat(5) { press(Key.Tab) }
    },
    Shot("albums-hover") {
        open(Screen.Albums)
        settle()
        hover(700, 300)
    },
    Shot("albums-compact") {
        app.settings.update { copy(hasSmallAlbums = true) }
        open(Screen.Albums)
    },
    Shot("albums-no-art") {
        open(Screen.Albums)
        settle()
        scroll(700, 400, 130f)
    },
    Shot("albums-long") {
        app.settings.update { copy(hasSmallAlbums = true) }
        open(Screen.Albums)
        settle()
        scroll(700, 400, LONG_NAMES)
    },
    Shot("albums-focus", 900, 600) {
        app.go(Screen.Albums)
        settle()
        repeat(FOCUS_MINECRAFT) { press(Key.Tab) }
        Thread.sleep(Tooltips.DELAY_MS + 200)
    },
    Shot("albums-wide", 1728, 1080) { open(Screen.Albums) },
    Shot("albums-narrow", 900, 600) { app.go(Screen.Albums) },
    Shot("album-narrow", 900, 600) { app.go(Screen.Album(library.track(6).albumId)) },
    Shot("eq-off") {
        open(Screen.Equalizer)
        settle()
        click(1200, 111)
    },
    Shot("eq-narrow", 900, 600) { app.go(Screen.Equalizer) },
    Shot("eq-presets") {
        open(Screen.Equalizer)
        settle()
        click(380, 179)
    },
    Shot("empty-wide", 1728, 1080) { showFirstRun() },
    Shot("lyrics-search", playsBoutIt = true) { searchLyrics() },
    Shot("lyrics-search-small", 900, 600, playsBoutIt = true) { searchLyrics() },
    Shot("lyrics-search-panel", playsBoutIt = true) { searchLyrics(inPanel = true) },
    Shot("lyrics-search-panel-small", 900, 600, playsBoutIt = true) { searchLyrics(inPanel = true) },
    Shot("lyrics-search-none") {
        app.openNowPlaying()
        app.searchLyrics(library.track(5))
        settle()
        app.lyricsSearch!!.submit()
        Thread.sleep(300)
    },
    Shot("sleep") { openSleep() },
    Shot("sleep-small", 900, 600) { openSleep() },
    Shot("sleep-running") {
        player.setSleepTimer(SleepTimer.At(System.currentTimeMillis() + 23 * 60_000))
        openSleep()
    },
    Shot("sleep-custom") {
        openSleep()
        settle()
        click(760, 625)
    },
    Shot("settings") { showSettings() },
    Shot("settings-small", 900, 600) { showSettings() },
    Shot("settings-end", 900, 600) {
        showSettings()
        settle()
        scroll(500, 300, 200f)
    },
    Shot("settings-motion") {
        showSettings()
        settle()
        click(690, 327)
    },
    Shot("settings-language") {
        showSettings()
        settle()
        click(if (width > 1000) 690 else 840, 380)
    },
    Shot("settings-off") {
        showSettings()
        player.setCrossfade(0)
    },
    Shot("columns", 900, 600) { click(620, 87) },
    Shot("albums-sort", 900, 600) {
        open(Screen.Albums)
        settle()
        click(600, 87)
    },
    Shot("about") { open(Screen.About) },
    Shot("license") { open(Screen.LicenseText(License.Lgpl21, Strings.copyright("FFmpeg", "The FFmpeg developers"))) },
    Shot("playlist") { open(Screen.Playlist(LATE_NIGHT)) },
    Shot("playlist-light", isDark = false) { open(Screen.Playlist(LATE_NIGHT)) },
    Shot("playlist-wide", 1728, 1080) { open(Screen.Playlist(LATE_NIGHT)) },
    Shot("playlist-small", 900, 600) { open(Screen.Playlist(LATE_NIGHT)) },
    Shot("playlist-queue") { app.go(Screen.Playlist(LATE_NIGHT)) },
    Shot("playlist-sorted") {
        open(Screen.Playlist(LATE_NIGHT))
        settle()
        click(590, 358)
    },
    Shot("playlist-empty") { open(Screen.Playlist(EMPTY)) },
    Shot("playlist-empty-light", isDark = false) { open(Screen.Playlist(EMPTY)) },
    Shot("playlist-menu") {
        open(Screen.Playlist(LATE_NIGHT))
        settle()
        app.menus.openAt(Offset(1500f, 560f), app.playlists.menuOf(playlist(LATE_NIGHT)))
    },
    Shot("playlist-drag") {
        open(Screen.Playlist(LATE_NIGHT))
        settle()
        app.table!!.moveLeadTo(1, isRange = false)
        app.table!!.moveLeadTo(2, isRange = true)
        drag(700, 475, 760, 610)
    },
    Shot("playlist-drop") {
        selectRange()
        drag(600, 490, 100, 557)
    },
    Shot("playlist-drop-light", isDark = false) {
        selectRange()
        drag(600, 490, 100, 557)
    },
    Shot("playlist-sheet") { app.playlists.choose(listOf(library.track(5))) },
    Shot("playlist-sheet-light", isDark = false) { app.playlists.choose(listOf(library.track(5))) },
    Shot("playlist-new") { app.playlists.startNew() },
    Shot("playlist-new-light", isDark = false) { app.playlists.startNew() },
    Shot("playlist-rename") { app.playlists.startRename(playlist(LATE_NIGHT)) },
    Shot("playlist-songs") { pickSongs() },
    Shot("playlist-songs-light", isDark = false) { pickSongs() },
    Shot("playlist-deleted") { deletePlaylist() },
    Shot("playlist-deleted-light", isDark = false) { deletePlaylist() },
    Shot("mix-most") { open(Screen.Smart(SmartList.MostPlayed)) },
    Shot("mix-added-light", isDark = false) { open(Screen.Smart(SmartList.RecentlyAdded)) },
    Shot("folders") { open(Screen.Folder(SampleLibrary.MUSIC)) },
    Shot("folders-light", isDark = false) { open(Screen.Folder(SampleLibrary.MUSIC)) },
    Shot("folders-small", 900, 600) { open(Screen.Folder(SampleLibrary.MUSIC)) },
    Shot("folders-roots") { open(Screen.Folder(null)) },
    Shot("folders-many") { open(Screen.Folder(SampleLibrary.DOWNLOADS)) },
    Shot("folders-many-light", isDark = false) { open(Screen.Folder(SampleLibrary.DOWNLOADS)) },
    Shot("folder-songs") { open(Screen.Folder(SampleLibrary.MUSIC + "/Hip hop")) },
    Shot("folder-deep", 900, 600) { open(Screen.Folder(SampleLibrary.MUSIC + "/Hip hop/A label with a long name/1994/Disc one")) },
    Shot("folder-away") {
        library.unreachable = SampleLibrary.DOWNLOADS
        open(Screen.Folder(SampleLibrary.DOWNLOADS))
    },
    Shot("sources") {
        library.servers.fill(DOWNLOADED)
        openSources()
    },
    Shot("sources-light", isDark = false) {
        library.servers.fill(DOWNLOADED)
        openSources()
    },
    Shot("server") { openServer(1) },
    Shot("server-light", isDark = false) { openServer(1) },
    Shot("server-menu") {
        openServer(1)
        settle()
        openSources()
    },
    Shot("server-waiting") {
        openServer(1)
        settle()
        player.state.update { it.copy(isLoading = true) }
        Thread.sleep(600)
    },
    Shot("server-offline") { openServer(2) },
    Shot("server-small", 900, 600) { openServer(2) },
    Shot("server-song-menu") {
        openServer(1)
        settle()
        click(600, 400, PointerButton.Secondary)
    },
    Shot("server-add") { addServer("secret") },
    Shot("server-add-light", isDark = false) { addServer("secret") },
    Shot("server-add-small", 900, 600) { addServer("secret") },
    Shot("server-add-wrong") { addServer("wrong") },
    Shot("server-sign-in") {
        library.servers.fill(DOWNLOADED)
        app.servers.startSignIn(library.servers.state.value.all.first().server)
    },
    Shot("server-change-account") {
        library.servers.fill(DOWNLOADED)
        val server = library.servers.state.value.all.first().server
        library.servers.loss = ServerLoss(downloads = 12, bytes = 340_000_000, favorites = 3)
        val login = ServerLogin(server.kind, server.url, "bob", "right")
        app.servers.startSignIn(server)
        runBlocking { app.servers.finish(app.servers.dialog as ServerDialog.Login, library.servers.test(login, server.id)) }
    },
    Shot("server-settings") {
        library.servers.fill(DOWNLOADED)
        showSettings()
    },
    Shot("sidebar-collapsed") { app.settings.update { copy(isSidebarCollapsed = true) } },
)

private val DOWNLOADED = setOf<Long>(1, 4, 5, 34, 17, 14, 28, 23)

private fun Stage.openServer(id: Long) {
    library.servers.fill(DOWNLOADED)
    library.servers.select(id)
}

private fun Stage.openSources() = click(70, 690)

private fun Stage.addServer(password: String) {
    app.servers.startAdding()
    settle()
    type("https://listen.example.com")
    press(Key.Tab)
    type("alex")
    press(Key.Tab)
    type(password)
    press(Key.Enter)
}

private fun Stage.type(text: String) {
    app.editor!!.text.setTextAndPlaceCursorAtEnd(text)
    settle()
}

private const val LATE_NIGHT = 1L
private const val EMPTY = 3L

private fun Stage.playlist(id: Long) = library.playlists.state.value.all.first { it.id == id }

private fun Stage.pickSongs() {
    open(Screen.Playlist(LATE_NIGHT))
    app.playlists.pickSongs(playlist(LATE_NIGHT))
    settle()
    scroll(640, 400, 60f)
    settle()
    click(640, 380)
    click(640, 490)
}

private fun Stage.deletePlaylist() {
    open(Screen.Playlist(LATE_NIGHT))
    app.playlists.delete(playlist(LATE_NIGHT))
}

/** Picks up what is at the first point and holds it over the second. */
private fun Stage.drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
    pointer(PointerEventType.Move, fromX, fromY)
    pointer(PointerEventType.Press, fromX, fromY, PointerButton.Primary, isPressed = true)
    pointer(PointerEventType.Move, fromX + 20, fromY + 10, PointerButton.Primary, isPressed = true)
    pointer(PointerEventType.Move, toX, toY, PointerButton.Primary, isPressed = true)
}

/** Answer to step out! are selected, and the pointer is on Ribbon In the Sea. */
private fun Stage.designState(rowY: Int) {
    selectRange()
    hover(600, rowY)
}

private fun Stage.selectRange() {
    app.table!!.moveLeadTo(6, isRange = false)
    app.table!!.moveLeadTo(7, isRange = true)
}

private fun Stage.dragRange(x: Int = 1100, y: Int = 540) {
    selectRange()
    pointer(PointerEventType.Move, 600, 490)
    pointer(PointerEventType.Press, 600, 490, PointerButton.Primary, isPressed = true)
    pointer(PointerEventType.Move, 800, 500, PointerButton.Primary, isPressed = true)
    pointer(PointerEventType.Move, x, y, PointerButton.Primary, isPressed = true)
}

/** The small window from its first frame on, as the app opens it. */
@Composable
private fun Mini(app: AppState) {
    remember { app.openMini() }
    AppContent(app)
    TrafficLights(WindowMetrics.TrafficLights.height / 2, isMirrored = appLanguage.isRightToLeft)
}

/** Lines of the wheel from the first albums to the ones with long names and no covers. */
private const val LONG_NAMES = 118f

/** Presses of Tab from the sidebar to the fourth album. */
private const val FOCUS_MINECRAFT = 20

private fun Stage.open(screen: Screen) {
    app.settings.update { copy(panel = null) }
    app.go(screen)
}

private fun Stage.searchLyrics(inPanel: Boolean = false) {
    if (!inPanel) app.openNowPlaying()
    app.searchLyrics(library.boutIt)
    settle()
    app.lyricsSearch!!.submit()
    Thread.sleep(300)
    app.editor?.let { click(5, 5) }
}

private fun Stage.openSleep() {
    app.openNowPlaying()
    settle()
    app.showPanel(PanelTab.Queue)
    settle()
    if (width > 1000) click(960, 747) else click(645, 552)
}

private fun Stage.showSettings() {
    player.setCrossfade(4_000)
    app.settings.update { copy(searchesLyrics = true) }
    open(Screen.Settings)
}

private fun Stage.showFirstRun() {
    library.state.value.folders.forEach(library::removeFolder)
    player.play(emptyList())
}
