package com.pixel.player.data.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Runs the restore of the saved queue: first the songs around the current one, then the rest.
 * Until the first of them are in the player the queue exists only on disk, so the empty player
 * must not be saved over it. Used on the player's thread.
 */
internal class QueueRestore(private val scope: CoroutineScope) {

    /** Ends once the first songs are in the player, or when none will be. */
    var firstStage: Job? = null
        private set

    private var hasPlayerHeldQueue = false
    private var isAddingFirstSongs = false

    /**
     * Starts a restore. [restoreFirstSongs] calls [addFirstSongs] and returns what adds the rest,
     * or null when there is none. Returns the job of the whole restore, which ends early when
     * another queue is started or [cancel] is called; [onFinished] runs at its end in any case.
     */
    fun start(restoreFirstSongs: suspend () -> (suspend () -> Unit)?, onFinished: () -> Unit): Job {
        hasPlayerHeldQueue = false
        var addRest: (suspend () -> Unit)? = null
        val first = scope.launch { addRest = restoreFirstSongs() }
        firstStage = first
        return scope.launch {
            first.join()
            addRest?.invoke()
            onFinished()
        }
    }

    /** Runs [add], unless another queue was started or the restore was cancelled meanwhile. */
    suspend fun addFirstSongs(add: () -> Unit) {
        currentCoroutineContext().ensureActive()
        isAddingFirstSongs = true
        try {
            add()
        } finally {
            isAddingFirstSongs = false
        }
    }

    /** Reports every change of the player's queue. One the user started wins over the saved one. */
    fun onQueueChanged(isEmpty: Boolean) {
        if (isEmpty) return
        hasPlayerHeldQueue = true
        if (!isAddingFirstSongs) cancel()
    }

    /**
     * The service saves or closes the queue and then empties the player, which can live on while
     * the app is bound to it. The empty player counts as before a restore, until it gets a queue.
     */
    fun onUnload() {
        cancel()
        hasPlayerHeldQueue = false
    }

    /** Gives up on a saved queue whose first songs are not in the player yet. */
    fun cancel() {
        firstStage?.cancel()
    }

    /**
     * Whether the player's queue may be saved over the one on disk. An empty player only counts
     * once it has held a queue, and a queue with songs still missing would lose them.
     */
    fun maySave(isPlayerEmpty: Boolean, isQueueIncomplete: Boolean): Boolean =
        if (isPlayerEmpty) hasPlayerHeldQueue else !isQueueIncomplete
}
