package com.lostf1sh.pixelplayeross.data.keepplaying

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Runs at most one job at a time: a launch while one is running is dropped. Main thread only. */
class SingleFlight {
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    /** Starts [block] in [scope] unless a job is running; returns whether it started. */
    fun launch(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Boolean {
        if (isRunning) return false
        job = scope.launch(block = block)
        return true
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
