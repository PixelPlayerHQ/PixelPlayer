package com.pixel.player.desktop

import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Screen
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Uses the app by itself, for tools/measure.sh and perf/run.sh. The steps are words, done in order:
 *
 *     scan=/folder   adds a folder and waits until it is scanned
 *     play pause     starts the library, and stops it again
 *     next           the next song
 *     seek=90        jumps there in the song
 *     page=20        so many pages down in the songs
 *     songs albums artists equalizer now back queue lyrics mini   goes there
 *     wait=5         lets seconds pass
 *     say=word       prints the word, for the script that waits for it
 */
internal class Trial(private val app: AppState) {

    suspend fun run(steps: List<String>, other: suspend (name: String, value: String) -> Unit = { name, _ -> error("Unknown step $name") }) {
        for (step in steps) {
            val name = step.substringBefore('=')
            val value = step.substringAfter('=', "")
            when (name) {
                "scan" -> scan(value)
                "play" -> if (!app.player.state.value.isPlaying) app.togglePlay()
                "pause" -> if (app.player.state.value.isPlaying) app.togglePlay()
                "next" -> app.player.next()
                "seek" -> app.clock.seekTo(value.toLong() * 1000)
                "page" -> repeat(value.toInt()) {
                    app.table?.let { table -> table.moveLead(table.page, isRange = false) }
                    delay(PAGE_MS)
                }
                "songs" -> app.go(Screen.Songs)
                "albums" -> app.go(Screen.Albums)
                "artists" -> app.go(Screen.Artists)
                "equalizer" -> app.go(Screen.Equalizer)
                "now" -> app.openNowPlaying()
                "mini" -> app.openMini()
                "back" -> app.restore()
                "queue" -> app.showPanel(PanelTab.Queue)
                "lyrics" -> app.showPanel(PanelTab.Lyrics)
                "wait" -> delay(value.toInt().seconds)
                "say" -> println("trial ${ProcessHandle.current().pid()} $value")
                else -> other(name, value)
            }
        }
    }

    private suspend fun scan(folder: String) {
        app.library.addFolder(folder)
        // Over when nothing was scanned for a while: short scans come before and after the long one.
        var quiet = 0
        while (quiet < 5) {
            delay(1.seconds)
            if (app.library.state.value.scan == null) quiet++ else quiet = 0
        }
    }

    private companion object {
        const val PAGE_MS = 250L
    }
}
