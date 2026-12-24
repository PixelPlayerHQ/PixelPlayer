package com.pixel.player.data.service

import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The play/pause key, which is all a wired headset with one button can send. */
internal fun isHeadsetButton(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_HEADSETHOOK || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE

/**
 * Counts quick presses of [isHeadsetButton] keys and hands the number to [onPresses] once no more
 * can follow. Media3 tells one press from two, but takes a third for a new one.
 */
internal class HeadsetButtonPresses(
    private val scope: CoroutineScope,
    private val timeoutMs: Long,
    private val onPresses: (Int) -> Unit,
) {
    private var count = 0
    private var timeout: Job? = null

    fun onPress() {
        count++
        if (count == MAX_PRESSES) {
            flush()
            return
        }
        timeout?.cancel()
        timeout = scope.launch {
            delay(timeoutMs)
            flush()
        }
    }

    /** Ends the count early, for a key that has to take effect after these presses. */
    fun flush() {
        val presses = count
        if (presses == 0) return
        count = 0
        timeout?.cancel()
        timeout = null
        onPresses(presses)
    }

    private companion object {
        const val MAX_PRESSES = 3
    }
}
