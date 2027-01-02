package com.pixel.player.desktop.ui

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SettingsStoreTest {
    @TempDir
    lateinit var folder: Path

    private val file get() = folder.resolve("window.json")
    private fun store() = SettingsStore(file, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `a file of the first version keeps its choices and gets the defaults for what came later`() {
        Files.writeString(
            file,
            """{"appearance":"Light","isSidebarCollapsed":true,"panel":"Lyrics","sort":{"column":"Year","isDescending":false},
                "window":{"x":10.0,"y":20.0,"width":1000.0,"height":700.0}}""",
        )
        assertThat(store().value).isEqualTo(
            UiSettings(
                appearance = Appearance.Light,
                isSidebarCollapsed = true,
                panel = PanelTab.Lyrics,
                sort = SongSort(SongColumn.Year, isDescending = false),
                window = WindowBounds(10f, 20f, 1000f, 700f),
            ),
        )
        assertThat(store().value.searchesLyrics).isFalse()
    }

    @Test
    fun `choices come back, and one from a newer version does not take the others with it`() {
        val first = store()
        first.update { copy(motion = MotionChoice.Reduced, hasAlbumColors = false, searchesLyrics = true, language = "de") }
        first.flush()
        assertThat(store().value).isEqualTo(first.value)

        Files.writeString(file, Files.readString(file).replace("Reduced", "Wild").replace("{\"", "{\"future\":[1],\""))
        assertThat(store().value).isEqualTo(first.value.copy(motion = MotionChoice.System))
    }
}
