package com.pixel.player.data.network

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Response
import java.io.IOException

/**
 * Executes the call on [Dispatchers.IO] and closes its response after [block]. Cancelling the
 * coroutine cancels the call too, which ends a blocking connect or read right away instead of at
 * its timeout.
 */
internal suspend fun <T> Call.executeCancellable(block: suspend (Response) -> T): T {
    val call = this
    return withContext(Dispatchers.IO) {
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { response -> block(response) }
        } catch (e: IOException) {
            // A cancelled call fails with an IOException of its own.
            ensureActive()
            throw e
        } finally {
            canceller.cancel()
        }
    }
}
