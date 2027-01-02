package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.library.Library
import com.pixel.player.desktop.lyrics.FoundLyrics
import com.pixel.player.desktop.lyrics.OnlineLyrics
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.theme.ColorSeed
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.Menus
import com.pixel.player.desktop.ui.components.Notices
import com.pixel.player.desktop.ui.components.TextEditor
import com.pixel.player.desktop.ui.components.Tooltips
import com.pixel.player.desktop.ui.language.Language
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.ui.lyrics.LyricsSearch
import com.pixel.player.desktop.ui.playlists.PlaylistActions
import com.pixel.player.desktop.ui.screens.StageDoor
import com.pixel.player.desktop.ui.servers.ServerActions
import com.pixel.player.desktop.ui.songs.SongTableState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What the windows share: where a person is, what is selected and open, and the actions behind
 * buttons, menus and keys. Music and playback state stay in [library] and [player].
 */
@Stable
class AppState(
    val player: Player,
    val library: Library,
    val covers: Covers,
    val settings: SettingsStore,
    val lyrics: OnlineLyrics,
    private val scope: CoroutineScope,
    /** Opens the system's folder dialog. Null when it was cancelled. */
    val pickFolder: suspend () -> String?,
    /** Opens the file manager of the system. */
    val showFile: (path: String) -> Unit,
    pickPlaylist: suspend () -> String?,
    pickPlaylistTarget: suspend (name: String) -> String?,
    /** Language tags such as "tr-TR", the preferred one first. */
    private val systemLanguages: () -> List<String> = { emptyList() },
) {
    val navigator = Navigator()
    val selection = Selection()
    val clock = PlaybackClock(player)
    val menus = Menus()
    val tooltips = Tooltips()
    val drag = DragState()

    /** The cover of the playing song in the footer, from which the full window player opens. */
    val footerCover = Anchor()
    val door = StageDoor(isOpen = false)

    /** The buttons of the main menu in the library and in the full window player. F10 opens it too. */
    val menuButton = Anchor()
    val stageMenuButton = Anchor()

    /** What the main window does for menus and keys. Null without one. */
    var window: WindowCommands? by mutableStateOf(null)

    /** Brings the open window to the front. */
    var raiseWindow: () -> Unit = {}
    val notices = Notices()
    val playlists = PlaylistActions(this, scope, pickPlaylist, pickPlaylistTarget)
    val servers = ServerActions(this, scope)

    /** The song table on screen, for the keys that move in it. */
    var table: SongTableState? = null

    var mode: WindowMode by mutableStateOf(WindowMode.Library)
        private set

    /** The library search. Any text in it replaces the screen with its results. */
    var query: String by mutableStateOf("")
        private set

    /** The song whose facts are on screen in a dialog. */
    var info: Track? by mutableStateOf(null)

    /** The button or the place of the menu that the sleep timer belongs to, in root coordinates. Null while it is closed. */
    var sleepAnchor: Rect? by mutableStateOf(null)
        private set

    fun openSleepTimer(anchor: Rect) {
        sleepAnchor = anchor
    }

    fun closeSleepTimer() {
        sleepAnchor = null
    }

    /** The text field that has the keyboard. */
    var editor: TextEditor? by mutableStateOf(null)
        private set

    /** True while a text field has the keyboard, so that letters and Space belong to it. */
    val isEditing: Boolean get() = editor != null

    fun startEditing(field: TextEditor) {
        editor = field
    }

    /** Does nothing when another field has the keyboard by now. */
    fun stopEditing(field: TextEditor) {
        if (editor === field) editor = null
    }

    private val mutableSearchRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Each one puts the keyboard into the search field. */
    val searchRequests: SharedFlow<Unit> = mutableSearchRequests

    /** A menu, a tooltip, a dialog or what is being dragged may lie over this part of the content. Observed. */
    fun isCovered(place: Rect): Boolean = menus.isOpen || sleepAnchor != null || info != null || playlists.dialog != null || servers.dialog != null || drag.dragged != null || door.isMoving || tooltips.covers(place)

    /** Null follows the system. */
    fun speak(language: Language?) {
        settings.update { copy(language = language?.tag) }
        appLanguage = language ?: Language.preferred(systemLanguages())
    }

    /** "Reduce motion" of the system, which [MotionChoice.System] follows. */
    var isSystemMotionReduced: Boolean by mutableStateOf(false)

    val isMotionReduced: Boolean
        get() = when (settings.value.motion) {
            MotionChoice.System -> isSystemMotionReduced
            MotionChoice.Full -> false
            MotionChoice.Reduced -> true
        }

    /** The next window comes up softly, unlike the first one of the app. */
    var hasChangedWindow = false
        private set

    /** The song should play and waits for its server, for longer than a moment. */
    var isWaitingForSong: Boolean by mutableStateOf(false)
        private set

    private var modeBeforeMini = WindowMode.Library
    private var volumeBeforeMute = DEFAULT_VOLUME
    private var albumCovers: Map<Long, Long> by mutableStateOf(emptyMap())

    /** All albums in the order of the library. Null until they were read once. */
    var albums: List<Album>? by mutableStateOf(null)
        private set

    /** What the full window player shows. Null: the lyrics if the song has some, else the queue. */
    var nowPlayingTab: PanelTab? by mutableStateOf(null)

    /** The search by hand that is open in place of the lyrics. */
    var lyricsSearch: LyricsSearch? by mutableStateOf(null)
        private set

    /** Goes up when a person chose other lyrics, so that they are loaded again. */
    var lyricsVersion: Int by mutableIntStateOf(0)
        private set

    fun searchLyrics(track: Track) {
        showPanel(PanelTab.Lyrics)
        lyricsSearch = LyricsSearch(track, lyrics, scope)
    }

    fun closeLyricsSearch() {
        lyricsSearch?.cancel()
        lyricsSearch = null
    }

    fun useLyrics(search: LyricsSearch, chosen: FoundLyrics) {
        scope.launch {
            lyrics.choose(search.track, chosen)
            if (lyricsSearch === search) closeLyricsSearch()
            lyricsVersion++
        }
    }

    init {
        appLanguage = Language.of(settings.value.language) ?: Language.preferred(systemLanguages())
        scope.launch {
            player.state.map { it.current?.id }.distinctUntilChanged().collect { if (lyricsSearch?.track?.id != it) closeLyricsSearch() }
        }
        scope.launch {
            player.state.map { it.isPlaying && it.isLoading }.distinctUntilChanged().collectLatest {
                if (it) delay(WAIT_MS)
                isWaitingForSong = it
            }
        }
        scope.launch {
            library.state.map { it.source }.distinctUntilChanged().drop(1).collect { startOver() }
        }
        scope.launch {
            library.state.distinctUntilChangedBy { it.revision }.collect {
                val loaded = library.albums()
                albumCovers = loaded.mapNotNull { album -> album.coverTrackId?.let { album.id to it } }.toMap()
                albums = loaded
            }
        }
    }

    /** What the colours for a cover are made from. The tint of a grey one is the mean of its pixels. */
    suspend fun seedOf(coverId: Long?): ColorSeed {
        if (coverId == null) return ColorSeed.Default
        covers.seedColor(coverId)?.let { return ColorSeed(it) }
        val cover = covers.load(coverId, MEAN_SIZE_PX) ?: return ColorSeed.Default
        return ColorSeed(cover.meanColor()).also { covers.release(cover) }
    }

    private val roundCovers = HashMap<Long, Boolean>()

    /** [Covers.isRoundCover] if it is known already, so that a list can draw the shape at once. */
    fun knownRoundCover(trackId: Long): Boolean? = roundCovers[trackId]

    suspend fun isRoundCover(trackId: Long): Boolean =
        roundCovers[trackId] ?: covers.isRoundCover(trackId).also { roundCovers[trackId] = it }

    /** The song to ask [covers] for: this one, else one of its album that has a picture. */
    fun coverOf(track: Track): Long? = if (track.hasCover) track.id else albumCovers[track.albumId]

    // Where to go

    fun go(screen: Screen) {
        mode = WindowMode.Library
        query = ""
        selection.clear()
        navigator.go(screen)
    }

    /** For the songs of another source, where nothing of the one before exists. */
    private fun startOver() {
        query = ""
        selection.clear()
        servers.showsDownloaded = false
        navigator.restart(if (navigator.current.screen == Screen.Settings) Screen.Settings else Screen.Songs)
    }

    fun back() {
        selection.clear()
        navigator.back()
    }

    fun forward() {
        selection.clear()
        navigator.forward()
    }

    fun focusSearch() {
        mode = WindowMode.Library
        mutableSearchRequests.tryEmit(Unit)
    }

    fun search(text: String) {
        if (text == query) return
        query = text
        selection.clear()
    }

    fun openNowPlaying() {
        tooltips.hide()
        door.from = footerCover.bounds.takeIf { !it.isEmpty }
        mode = WindowMode.NowPlaying
    }

    fun openMini() {
        tooltips.hide()
        hasChangedWindow = true
        closeSleepTimer()
        modeBeforeMini = mode
        mode = WindowMode.Mini
    }

    /** From the full window player to the library, from the mini player to where it was opened. */
    fun restore() {
        tooltips.hide()
        mode = if (mode == WindowMode.Mini) modeBeforeMini else WindowMode.Library
    }

    /** A folder or a server. Observes the library, so a composable that calls this follows it. */
    @Composable
    fun hasMusic(): Boolean {
        val local by library.state.collectAsState()
        val servers by library.servers.state.collectAsState()
        return local.folders.isNotEmpty() || servers.all.isNotEmpty()
    }

    fun toggleMini() = if (mode == WindowMode.Mini) restore() else openMini()

    fun toggleSidebar() = settings.update { copy(isSidebarCollapsed = !isSidebarCollapsed) }

    fun togglePanel() = settings.update { copy(panel = if (panel == null) PanelTab.Queue else null) }

    fun showPanel(tab: PanelTab) {
        if (mode == WindowMode.NowPlaying) nowPlayingTab = tab else settings.update { copy(panel = tab) }
    }

    // Playback

    /** Replaces the queue with [tracks] in their order and starts at [index]. */
    fun play(tracks: List<Track>, index: Int, source: String) {
        if (tracks.isEmpty()) return
        player.play(tracks, index, source, shuffle = false)
    }

    /** [track] is at [index]. */
    fun playQueueItem(index: Int, track: Track) {
        if (servers.checkPlayable(track)) player.playQueueItem(index)
    }

    fun playShuffled(tracks: List<Track>, source: String) {
        if (tracks.isEmpty()) return
        player.play(tracks, tracks.indices.random(), source, shuffle = true)
    }

    /** With nothing to play yet, starts the library. */
    fun togglePlay() {
        if (player.state.value.current != null) {
            player.togglePlay()
        } else {
            scope.launch { play(library.tracks(), 0, Strings.Songs) }
        }
    }

    /** Off and back to the last volume that could be heard. */
    fun toggleMute() {
        val volume = player.settings.value.volume
        if (volume > 0f) {
            volumeBeforeMute = volume
            player.setVolume(0f)
        } else {
            player.setVolume(volumeBeforeMute)
        }
    }

    fun toggleFavorite(trackId: Long) {
        scope.launch { library.setFavorite(trackId, trackId !in library.state.value.favorites) }
    }

    // Files

    /** Looks for what is new in the source that is shown. */
    fun refresh() {
        val source = library.state.value.source
        if (source == 0L) library.rescan() else library.servers.sync(source)
    }

    fun addFolder() {
        scope.launch { pickFolder()?.let(library::addFolder) }
    }

    private companion object {
        const val DEFAULT_VOLUME = 0.7f
        const val MEAN_SIZE_PX = 32
        const val WAIT_MS = 400L
    }
}

private fun ImageBitmap.meanColor(): Int {
    val pixels = IntArray(width * height).also { readPixels(it) }
    fun mean(shift: Int) = (pixels.sumOf { (it ushr shift and 0xFF).toLong() } / pixels.size).toInt() shl shift
    return 0xFF000000.toInt() or mean(16) or mean(8) or mean(0)
}

val LocalApp = staticCompositionLocalOf<AppState> { error("No AppState") }
