package com.pixel.player.desktop

import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.openAppMenu
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Uses the app by itself, for tools/measure.sh, tools/tour.sh and perf/run.sh. The steps are words, done in order:
 *
 *     scan=/folder   adds a folder and waits until it is scanned
 *     play pause     starts the library, and stops it again
 *     next           the next song
 *     seek=90        jumps there in the song
 *     page=20        so many pages down in the songs
 *     songs albums artists equalizer settings now back queue lyrics mini   goes there
 *     album=3        opens the third album
 *     search=words   types them into the search, or clears it
 *     scroll=5       moves two fingers on the trackpad for so many seconds, down or up (-5)
 *     point=0.5,0.9  puts the pointer on this part of the window, or 40 points above its lower edge (0.5,-40)
 *     size=1000x700  animates the window to this size
 *     hide show      hides the app as Command and H do, and shows it again
 *     wait=5         lets seconds pass
 *     cost=5         lets seconds pass and prints how much of a core the app took for them
 *     say=word       prints the word, for the script that waits for it, and marks it among the numbers
 *     menu           opens the main menu, or closes it
 *     quit           ends the app as its menu does
 *
 * `scroll`, `point`, `size`, `hide` and the numbers need tools/trial.mm, whose library PIXELPLAYER_TRIAL_LIBRARY names.
 */
internal class Trial(private val app: AppState) {

    private val isWatched = System.getenv("PIXELPLAYER_TRIAL_LIBRARY")?.let {
        System.load(it)
        TrialNative.start("$it.log")
    } != null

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
                "settings" -> app.go(Screen.Settings)
                "menu" -> if (app.menus.isOpen) app.menus.dismiss() else app.openAppMenu()
                "quit" -> checkNotNull(app.window).quit()
                "now" -> app.openNowPlaying()
                "mini" -> app.openMini()
                "back" -> app.restore()
                "queue" -> app.showPanel(PanelTab.Queue)
                "lyrics" -> app.showPanel(PanelTab.Lyrics)
                "album" -> app.albums?.getOrNull(value.toInt() - 1)?.let { app.go(Screen.Album(it.id)) }
                "search" -> for (length in (if (value.isEmpty()) 0..0 else 1..value.length)) {
                    app.search(value.take(length))
                    delay(KEY_MS)
                }
                "scroll" if isWatched -> value.toDouble().let {
                    TrialNative.scroll(if (it < 0) -SCROLL_SPEED else SCROLL_SPEED, abs(it))
                    delay(abs(it).seconds)
                }
                "point" -> TrialNative.move(value.substringBefore(',').toDouble(), value.substringAfter(',').toDouble())
                "size" -> TrialNative.resize(value.substringBefore('x').toDouble(), value.substringAfter('x').toDouble())
                "hide" -> TrialNative.hide(true)
                "show" -> TrialNative.hide(false)
                "wait" -> delay(value.toInt().seconds)
                "cost" -> {
                    val before = cpuMs()
                    delay(value.toInt().seconds)
                    println("trial cost %.1f %%".format(Locale.ROOT, (cpuMs() - before) / (value.toInt() * 10.0)))
                }
                "say" -> {
                    if (isWatched) TrialNative.mark(value)
                    println("trial ${ProcessHandle.current().pid()} $value")
                }
                else -> other(name, value)
            }
        }
    }

    private fun cpuMs() = ProcessHandle.current().info().totalCpuDuration().map { it.toMillis() }.orElse(0)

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
        const val KEY_MS = 150L

        /** Points per second: a fast flick, all albums in some seconds. */
        const val SCROLL_SPEED = 5_000.0
    }
}

/** The functions of tools/trial.mm. */
internal object TrialNative {
    @JvmStatic external fun start(path: String)
    @JvmStatic external fun mark(name: String)
    @JvmStatic external fun scroll(speed: Double, seconds: Double)
    @JvmStatic external fun move(x: Double, y: Double)
    @JvmStatic external fun resize(width: Double, height: Double)
    @JvmStatic external fun hide(isHidden: Boolean)
}
