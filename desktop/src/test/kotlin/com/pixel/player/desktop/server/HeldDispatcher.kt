package com.pixel.player.desktop.server

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Runs coroutines one step at a time until [release], so that a test chooses what comes in between. */
internal class HeldDispatcher : CoroutineDispatcher() {
    private val steps = LinkedBlockingQueue<Runnable>()
    private var isHeld = true

    @Synchronized
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (isHeld) steps.add(block) else Dispatchers.Default.dispatch(context, block)
    }

    /** False if nothing has come to run for a while. */
    fun step(): Boolean = steps.poll(300, TimeUnit.MILLISECONDS)?.run() != null

    @Synchronized
    fun release() {
        isHeld = false
        while (true) Dispatchers.Default.dispatch(Dispatchers.Default, steps.poll() ?: return)
    }
}
