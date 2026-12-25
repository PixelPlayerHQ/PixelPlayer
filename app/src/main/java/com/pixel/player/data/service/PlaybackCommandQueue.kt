package com.pixel.player.data.service

import com.pixel.player.data.automation.AutomationCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Runs the playback commands that reach [MusicService] from outside the app (automation apps, the
 * Quick Settings tile, Bluetooth auto play, widget buttons while the queue loads). They can come
 * faster than one of them finishes: a playlist takes a moment to load, and the next command must
 * neither stop it nor overtake it.
 *
 * Main thread only. [onAllFinished] runs once no command is left.
 */
internal class PlaybackCommandQueue(
    private val scope: CoroutineScope,
    private val onAllFinished: () -> Unit,
) {
    enum class Kind {
        /** Decides anew what plays, so earlier commands about playback that still run are dropped. */
        STARTS_OVER,

        /** Goes on from what the earlier commands leave behind, like Next after a playlist. */
        CONTINUES,

        /** Has nothing to do with what plays, like a sleep timer or a like, so nothing drops it. */
        INDEPENDENT,

        /**
         * Waits for the audio route, for up to several seconds: it runs next to the other
         * commands, which neither wait for it nor are dropped by it.
         */
        BLUETOOTH,
    }

    private class Entry(val kind: Kind, val job: Job)

    private val unfinished = ArrayList<Entry>()
    private val bluetoothStart = Mutex()

    val isEmpty: Boolean get() = unfinished.isEmpty()

    fun submit(kind: Kind, command: suspend () -> Unit): Job {
        val previous = if (kind == Kind.BLUETOOTH) null else lastInOrder()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            try {
                command()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Playback command failed")
            }
        }
        val dropped = if (kind == Kind.STARTS_OVER) {
            unfinished.filter { it.kind != Kind.INDEPENDENT }
        } else {
            emptyList()
        }
        val entry = Entry(kind, job)
        // Added before the others are dropped, so that the queue does not count as finished between.
        unfinished += entry
        job.invokeOnCompletion {
            unfinished -= entry
            if (unfinished.isEmpty() && scope.isActive) onAllFinished()
        }
        dropped.forEach { it.job.cancel() }
        job.start()
        return job
    }

    /**
     * Runs a widget's like, shuffle or repeat button on a service that has just started. The saved
     * queue would undo the [toggle] if it came later, and the service may end as soon as the queue
     * is done, so [save] is part of the command.
     */
    fun submitToggle(
        awaitQueue: suspend () -> Unit,
        toggle: suspend () -> Unit,
        save: suspend () -> Unit,
    ): Job = submit(Kind.INDEPENDENT) {
        awaitQueue()
        toggle()
        save()
    }

    /**
     * Lets a [Kind.BLUETOOTH] command whose device has its audio route [start] playback, once the
     * commands that run in order are done. One at a time: earbuds and dual-mode headsets connect
     * twice within moments, and the second has to see what the first started.
     */
    suspend fun startFromBluetooth(start: suspend () -> Unit) {
        bluetoothStart.withLock {
            lastInOrder()?.join()
            start()
        }
    }

    private fun lastInOrder(): Job? = unfinished.lastOrNull { it.kind != Kind.BLUETOOTH }?.job

    private companion object {
        const val TAG = "PlaybackCommandQueue"
    }
}

internal val AutomationCommand.queueKind: PlaybackCommandQueue.Kind
    get() = when (this) {
        AutomationCommand.Pause,
        AutomationCommand.TogglePlayback,
        AutomationCommand.ShuffleAll,
        is AutomationCommand.PlayPlaylist,
        is AutomationCommand.PlayAlbum,
        is AutomationCommand.PlayArtist,
        is AutomationCommand.SmartMix -> PlaybackCommandQueue.Kind.STARTS_OVER
        AutomationCommand.Play,
        AutomationCommand.Next,
        AutomationCommand.Previous -> PlaybackCommandQueue.Kind.CONTINUES
        is AutomationCommand.SleepTimer -> PlaybackCommandQueue.Kind.INDEPENDENT
    }
