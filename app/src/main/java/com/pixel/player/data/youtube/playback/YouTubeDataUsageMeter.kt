package com.pixel.player.data.youtube.playback

import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.di.AppScope
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** Counts what is streamed and saves it at most once per [WRITE_INTERVAL_MS]. */
@Singleton
class YouTubeDataUsageMeter @Inject constructor(
    private val preferences: YouTubeMusicPreferences,
    @AppScope private val scope: CoroutineScope,
) {
    private val wifiBytes = AtomicLong()
    private val mobileBytes = AtomicLong()
    private val isWriteDue = AtomicBoolean()

    fun add(byteCount: Int, isMetered: Boolean) {
        (if (isMetered) mobileBytes else wifiBytes).addAndGet(byteCount.toLong())
        if (!isWriteDue.compareAndSet(false, true)) return
        scope.launch {
            delay(WRITE_INTERVAL_MS)
            // Before the counters are read: what comes in from now on gets a write of its own.
            isWriteDue.set(false)
            val wifi = wifiBytes.getAndSet(0L)
            val mobile = mobileBytes.getAndSet(0L)
            try {
                preferences.addUsage(wifi, mobile)
            } catch (e: IOException) {
                Timber.w(e, "Could not save the data usage")
                wifiBytes.addAndGet(wifi)
                mobileBytes.addAndGet(mobile)
            }
        }
    }

    internal companion object {
        const val WRITE_INTERVAL_MS = 5_000L
    }
}
