package com.pixel.player.desktop.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.ui.settings.License

/** What the library surface of the main window shows. The composables are in `ui/screens`. */
@Immutable
sealed interface Screen {
    data object Songs : Screen
    data object Favorites : Screen
    data object Albums : Screen
    data class Album(val albumId: Long) : Screen
    data object Artists : Screen
    data class Artist(val name: String) : Screen
    /** Null shows the music folders themselves. */
    data class Folder(val path: String?) : Screen
    data class Playlist(val id: Long) : Screen
    data class Smart(val list: SmartList) : Screen
    data object Equalizer : Screen
    data object Settings : Screen
    data object About : Screen
    data class LicenseText(val license: License, val notice: String) : Screen
}

/** The library with its panels, the player over the whole window, or the small window. */
enum class WindowMode { Library, NowPlaying, Mini }

/** One step of the history. [key] stays the same when a person comes back to it. */
@Immutable
data class HistoryEntry(val key: Int, val screen: Screen)

/** What the last step meant, which decides how the page comes in. */
enum class PageStep { Peer, Deeper, Back }

/** Back and forward through the screens of the library. */
@Stable
class Navigator(start: Screen = Screen.Songs) {
    private val entries = mutableStateListOf(HistoryEntry(0, start))
    private var index by mutableIntStateOf(0)
    private var nextKey = 1

    var lastStep = PageStep.Peer
        private set

    val current: HistoryEntry get() = entries[index]
    val canGoBack: Boolean get() = index > 0
    val canGoForward: Boolean get() = index < entries.lastIndex

    /** Called with the keys of entries that can't be reached any more, to drop what was saved for them. */
    var onForget: (List<Int>) -> Unit = {}

    fun go(screen: Screen) {
        if (screen == current.screen) return
        val dropped = entries.subList(index + 1, entries.size)
        if (dropped.isNotEmpty()) {
            onForget(dropped.map { it.key })
            dropped.clear()
        }
        lastStep = when {
            screen.isInside(current.screen) -> PageStep.Deeper
            current.screen.isInside(screen) -> PageStep.Back
            else -> PageStep.Peer
        }
        entries += HistoryEntry(nextKey++, screen)
        index++
    }

    /** Nothing that was open before can be reached any more. */
    fun restart(screen: Screen) {
        onForget(entries.map { it.key })
        entries.clear()
        entries += HistoryEntry(nextKey++, screen)
        index = 0
        lastStep = PageStep.Peer
    }

    fun back() {
        if (!canGoBack) return
        lastStep = PageStep.Back
        index--
    }

    fun forward() {
        if (!canGoForward) return
        lastStep = PageStep.Deeper
        index++
    }
}

private fun Screen.isInside(other: Screen): Boolean = when (this) {
    is Screen.Album -> other == Screen.Albums || other is Screen.Artist
    is Screen.Artist -> other == Screen.Artists
    Screen.About -> other == Screen.Settings
    is Screen.LicenseText -> other == Screen.About
    is Screen.Folder -> other is Screen.Folder && path != null && (other.path == null || path.startsWith(other.path + "/"))
    else -> false
}
