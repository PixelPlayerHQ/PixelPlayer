package com.pixel.player.desktop.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.library.Library
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.Menus
import com.pixel.player.desktop.ui.components.Tooltips
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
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
    private val scope: CoroutineScope,
    /** Opens the system's folder dialog. Null when it was cancelled. */
    private val pickFolder: suspend () -> String?,
    private val showInFinder: (path: String) -> Unit,
) {
    val navigator = Navigator()
    val selection = Selection()
    val clock = PlaybackClock(player)
    val menus = Menus()
    val tooltips = Tooltips()

    var mode: WindowMode by mutableStateOf(WindowMode.Library)
        private set

    /** The library search. Any text in it replaces the screen with its results. */
    var query: String by mutableStateOf("")
        private set

    /** The song whose facts are on screen in a dialog. */
    var info: Track? by mutableStateOf(null)

    /** True while a text field has the keyboard, so that letters and Space belong to it. */
    var isEditing: Boolean by mutableStateOf(false)

    /** Where that text field is. A press anywhere else takes the keyboard from it. */
    val editor = Anchor()

    private var modeBeforeMini = WindowMode.Library
    private var volumeBeforeMute = DEFAULT_VOLUME
    private var albumCovers: Map<Long, Long> by mutableStateOf(emptyMap())

    init {
        scope.launch {
            library.state.distinctUntilChangedBy { it.revision }.collect {
                albumCovers = library.albums().mapNotNull { album -> album.coverTrackId?.let { album.id to it } }.toMap()
            }
        }
    }

    /** The song to ask [covers] for: this one, else one of its album that has a picture. */
    fun coverOf(track: Track): Long? = if (track.hasCover) track.id else albumCovers[track.albumId]

    // Where to go

    fun go(screen: Screen) {
        mode = WindowMode.Library
        query = ""
        selection.clear()
        navigator.go(screen)
    }

    fun back() {
        selection.clear()
        navigator.back()
    }

    fun forward() {
        selection.clear()
        navigator.forward()
    }

    fun search(text: String) {
        if (text == query) return
        query = text
        selection.clear()
    }

    fun openNowPlaying() {
        mode = WindowMode.NowPlaying
    }

    fun openMini() {
        modeBeforeMini = mode
        mode = WindowMode.Mini
    }

    /** From the full window player to the library, from the mini player to where it was opened. */
    fun restore() {
        mode = if (mode == WindowMode.Mini) modeBeforeMini else WindowMode.Library
    }

    fun togglePanel() = settings.update { copy(panel = if (panel == null) PanelTab.Queue else null) }

    fun showPanel(tab: PanelTab) = settings.update { copy(panel = tab) }

    // Playback

    fun setVolume(volume: Float) = player.setVolume(volume)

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

    /** Puts [tracks] in front of the queue entry at [at], or at the end when it is beyond the last one. */
    fun insertIntoQueue(tracks: List<Track>, at: Int) {
        val end = player.state.value.queue.size
        player.addToQueue(tracks)
        if (at < end) tracks.indices.forEach { player.moveInQueue(end + it, at + it) }
    }

    // Files

    fun addFolder() {
        scope.launch { pickFolder()?.let(library::addFolder) }
    }

    fun showInFinder(track: Track) = showInFinder(track.path)

    private companion object {
        const val DEFAULT_VOLUME = 0.7f
    }
}

val LocalApp = staticCompositionLocalOf<AppState> { error("No AppState") }
