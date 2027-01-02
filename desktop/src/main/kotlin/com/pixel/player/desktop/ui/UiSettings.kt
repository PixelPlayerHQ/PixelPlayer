package com.pixel.player.desktop.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class Appearance { System, Light, Dark }
enum class MotionChoice { System, Full, Reduced }
enum class PanelTab { Queue, Lyrics }
enum class AlbumSort { Library, Album, Artist, Year }

/** How the window was left. Playback settings belong to the player. */
@Immutable
@Serializable
data class UiSettings(
    val appearance: Appearance = Appearance.System,
    /** False keeps the colours of the app whatever plays. */
    val hasAlbumColors: Boolean = true,
    val motion: MotionChoice = MotionChoice.System,
    /** A language tag such as "de". Null follows the system. Nothing reads it before there are translations. */
    val language: String? = null,
    /** Looks for missing lyrics at LRCLIB, which gets to know the names of the songs. */
    val searchesLyrics: Boolean = false,
    val isSidebarCollapsed: Boolean = false,
    /** Null while the side panel is closed. */
    val panel: PanelTab? = null,
    val showsAlbum: Boolean = true,
    val showsYear: Boolean = true,
    val showsFormat: Boolean = true,
    val sort: SongSort = SongSort(),
    val albumSort: AlbumSort = AlbumSort.Library,
    val hasSmallAlbums: Boolean = false,
    val window: WindowBounds? = null,
)

/** In dp, relative to the top left corner of the main screen. */
@Immutable
@Serializable
data class WindowBounds(val x: Float, val y: Float, val width: Float, val height: Float, val isMaximized: Boolean = false)

@Immutable
@Serializable
data class SongSort(val column: SongColumn = SongColumn.Added, val isDescending: Boolean = true) {
    /** The newest songs first. The table marks no column then. */
    val isDefault get() = this == SongSort()
}

enum class SongColumn { Added, Title, Artist, Album, Year, Format, Favorite, Duration }

/** [UiSettings] in a small JSON file. Without a [file] they last as long as the process. */
@Stable
class SettingsStore(private val file: Path?, private val scope: CoroutineScope) {
    var value: UiSettings by mutableStateOf(read())
        private set
    private var saving: Job? = null

    fun update(change: UiSettings.() -> UiSettings) {
        val next = value.change()
        if (next == value) return
        value = next
        if (file == null) return
        saving?.cancel()
        saving = scope.launch {
            delay(SAVE_DELAY_MS)
            launch(Dispatchers.IO) { write(next) }
        }
    }

    /** Writes what is still waiting. For the moment before the app ends. */
    fun flush() {
        if (saving?.isActive != true) return
        saving?.cancel()
        write(value)
    }

    private fun read(): UiSettings {
        if (file == null || !Files.exists(file)) return UiSettings()
        return try {
            format.decodeFromString(UiSettings.serializer(), Files.readString(file))
        } catch (_: IOException) {
            UiSettings()
        } catch (_: SerializationException) {
            UiSettings()
        }
    }

    private fun write(settings: UiSettings) {
        val target = file ?: return
        Files.createDirectories(target.parent)
        val draft = target.resolveSibling("${target.fileName}.new")
        Files.writeString(draft, format.encodeToString(UiSettings.serializer(), settings))
        Files.move(draft, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val SAVE_DELAY_MS = 400L
        // A value from a newer version falls back to the default, and the rest stays.
        val format = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
