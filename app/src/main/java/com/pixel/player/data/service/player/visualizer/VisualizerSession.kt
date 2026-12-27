package com.pixel.player.data.service.player.visualizer

import androidx.annotation.MainThread
import com.pixel.player.data.service.player.DualPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The live signal for visualizers on screen. While one is open the players copy their PCM here
 * and stay off audio offload, which never delivers any.
 */
@Singleton
class VisualizerSession @Inject constructor(private val engine: DualPlayerEngine) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val frames = FrameExchange()
    private val analysis = Mutex()
    private var openScreens = 0
    private var offloadReturnJob: Job? = null

    @MainThread
    fun open() {
        offloadReturnJob?.cancel()
        if (openScreens++ > 0) return
        engine.visualizerTap.open()
        engine.setVisualizerActive(true)
    }

    @MainThread
    fun close() {
        if (--openScreens > 0) return
        engine.visualizerTap.close()
        // Every way out of offload and back is a short gap in the music, so a rotation or a look
        // at another app does not take it.
        offloadReturnJob = scope.launch {
            delay(OFFLOAD_RETURN_DELAY_MS)
            engine.setVisualizerActive(false)
        }
    }

    /** The newest frame. For the main thread; the frame is valid until the next call. */
    @MainThread
    fun latestFrame(): VisualizerFrame = frames.latest()

    /** Analyzes what is heard, about 60 times a second, until cancelled. */
    suspend fun analyze() = withContext(Dispatchers.Default) {
        analysis.withLock {
            val analyzer = SpectrumAnalyzer()
            val samples = FloatArray(SpectrumAnalyzer.WINDOW_SIZE)
            var previousNanos = System.nanoTime()
            try {
                while (currentCoroutineContext().isActive) {
                    val nowNanos = System.nanoTime()
                    val elapsedSeconds = ((nowNanos - previousNanos) / 1e9f).coerceAtMost(MAX_STEP_SECONDS)
                    previousNanos = nowNanos
                    val sampleRate = engine.visualizerTap.readHeard(samples, SCREEN_LEAD_US, nowNanos)
                    if (sampleRate > 0) {
                        analyzer.analyze(samples, sampleRate, elapsedSeconds, frames.writable)
                    } else {
                        analyzer.silence(frames.writable)
                    }
                    frames.publish()
                    delay(FRAME_INTERVAL_MS)
                }
            } finally {
                analyzer.silence(frames.writable)
                frames.publish()
            }
        }
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 16L
        const val MAX_STEP_SECONDS = 0.1f
        /** From the analysis to light on the screen: a frame to pick it up and one or two to show it. */
        const val SCREEN_LEAD_US = 30_000L
        const val OFFLOAD_RETURN_DELAY_MS = 10_000L
    }
}
