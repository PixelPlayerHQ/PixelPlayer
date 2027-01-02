package com.pixel.player.desktop.engine

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** The engine in native/src. Calls after [close] do nothing. */
class NativeAudioEngine private constructor(private val handle: Long) : AudioEngine {

    /** Plays on the sound device, or without a sound when the environment has PIXELPLAYER_AUDIO=null. */
    constructor() : this(NativeBridge.open(isSilent = System.getenv("PIXELPLAYER_AUDIO") == "null"))

    /** Calls that are inside the native code, less [CLOSED] once closed. The last one out frees the engine. */
    private val users = AtomicInteger()
    private val isFreed = AtomicBoolean()

    private inline fun <T> use(closed: T, block: (handle: Long) -> T): T {
        val isOpen = users.getAndIncrement() >= 0
        try {
            return if (isOpen) block(handle) else closed
        } finally {
            leave()
        }
    }

    private fun leave() {
        if (users.decrementAndGet() == CLOSED && isFreed.compareAndSet(false, true)) NativeBridge.free(handle)
    }

    override fun close() {
        while (true) {
            val count = users.get()
            if (count < 0) return
            // Counted as a user itself until the native side has stopped.
            if (users.compareAndSet(count, count + 1 + CLOSED)) break
        }
        NativeBridge.close(handle)
        leave()
    }

    override fun play(source: EngineSource, startMs: Long, paused: Boolean) = use(Unit) {
        NativeBridge.play(
            it, source.token, source.path.encodeToByteArray(), source.stream?.id ?: 0, source.gainDb, source.durationMs, startMs, paused,
        )
    }

    override fun setNext(source: EngineSource?) = use(Unit) {
        NativeBridge.setNext(
            it, source?.token ?: 0, source?.path?.encodeToByteArray(), source?.stream?.id ?: 0, source?.gainDb ?: 0f, source?.durationMs ?: 0,
        )
    }

    override fun resume() = use(Unit) { NativeBridge.setPlaying(it, true) }
    override fun pause() = use(Unit) { NativeBridge.setPlaying(it, false) }
    override fun stop() = use(Unit) { NativeBridge.stop(it) }
    override fun seekTo(positionMs: Long) = use(Unit) { NativeBridge.seek(it, positionMs) }

    override fun update(settings: EngineSettings) = use(Unit) {
        val equalizer = settings.equalizer
        require(equalizer.bandsDb.size == BAND_COUNT) { "The equalizer has $BAND_COUNT bands" }
        NativeBridge.update(
            it, settings.volume, settings.crossfadeMs, equalizer.isEnabled, equalizer.preampDb, equalizer.bandsDb.toFloatArray(),
        )
    }

    override fun positionMs(): Long = use(0L) { NativeBridge.position(it) }

    override fun awaitEvent(): EngineEvent? = nextEvent(isWaiting = true)

    /** Null instead of waiting. */
    internal fun pollEvent(): EngineEvent? = nextEvent(isWaiting = false)

    private fun nextEvent(isWaiting: Boolean): EngineEvent? {
        val reader = NativeReader(use(null) { NativeBridge.nextEvent(it, isWaiting) } ?: return null)
        val kind = reader.int()
        val token = reader.long()
        val durationMs = reader.long()
        val isPlaying = reader.int() != 0
        val message = reader.text()
        val device = if (reader.int() != 0) reader.device() else null
        return when (kind) {
            0 -> EngineEvent.Started(token, durationMs)
            1 -> EngineEvent.PlayingChanged(isPlaying)
            2 -> EngineEvent.Ended
            3 -> EngineEvent.Failed(token, message)
            4 -> EngineEvent.DeviceChanged(device)
            else -> EngineEvent.LoadingChanged(isPlaying)
        }
    }

    override fun outputDevices(): List<OutputDevice> {
        val reader = NativeReader(use(null) { NativeBridge.devices(it) } ?: return emptyList())
        return List(reader.int()) { reader.device() }
    }

    private fun NativeReader.device() = OutputDevice(id = text(), name = text(), isDefault = int() != 0)

    override fun selectOutput(deviceId: String?) = use(Unit) {
        NativeBridge.selectOutput(it, deviceId.orEmpty().encodeToByteArray())
    }

    /** Fills [output] with the next stereo frames. Only for an engine from [offline]. */
    internal fun render(output: FloatArray) = use(Unit) { NativeBridge.render(it, output) }

    internal companion object {
        private const val BAND_COUNT = 10
        private const val CLOSED = Int.MIN_VALUE

        /** The same engine without a device or threads: [render] decodes and mixes, as fast as it is called. */
        fun offline(sampleRate: Int) = NativeAudioEngine(NativeBridge.openOffline(sampleRate))
    }
}
