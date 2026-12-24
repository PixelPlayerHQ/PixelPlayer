package com.pixel.player.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Runs the work for a key once, however many callers ask for it at the same time. A caller that
 * is cancelled leaves the others alone; the work itself is cancelled with its last caller.
 */
internal class SharedWork<K : Any, V>(private val scope: CoroutineScope) {

    private inner class Run(key: K, work: suspend (isRetired: () -> Boolean) -> V) {
        var callers = 0
        val result: Deferred<V> = scope.async(start = CoroutineStart.LAZY) {
            work { synchronized(runs) { runs[key] !== this@Run } }
        }
    }

    private val runs = HashMap<K, Run>()

    /**
     * Returns the result of [work], or of the run already under way for [key]. [work] can ask
     * whether it was retired meanwhile, in which case nobody will use its result.
     */
    suspend fun await(key: K, work: suspend (isRetired: () -> Boolean) -> V): V {
        while (true) {
            val run = synchronized(runs) {
                runs.getOrPut(key) { Run(key, work) }.also { it.callers++ }
            }
            var retired = false
            val result = try {
                run.result.await()
            } finally {
                synchronized(runs) {
                    retired = runs[key] !== run
                    if (--run.callers == 0) {
                        if (!retired) runs.remove(key)
                        run.result.cancel()
                    }
                }
            }
            if (!retired) return result
        }
    }

    /** Gives up the runs whose key [matches], because their input changed. Their callers wait for a new run. */
    fun retire(matches: (K) -> Boolean) {
        synchronized(runs) { runs.keys.removeAll(matches) }
    }
}
