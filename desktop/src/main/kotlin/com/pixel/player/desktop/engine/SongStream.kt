package com.pixel.player.desktop.engine

import com.pixel.player.desktop.server.HttpRequest
import com.pixel.player.desktop.server.packHeaders
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A song on a server on its way into [file], which the engine can play from the first bytes on. The
 * native side does the loading: in order, but with what the engine waits for first, and again and
 * again after a lost connection. [file] is complete only once [await] says so.
 */
class SongStream internal constructor(
    val file: Path,
    request: HttpRequest?,
    durationMs: Long = 0,
    limits: StreamLimits = StreamLimits(),
) : AutoCloseable {
    internal val id = NativeStream.open(
        file.toString().encodeToByteArray(), durationMs, limits.maxUnknownBytes, limits.reservedBytes, limits.patience.inWholeMilliseconds,
    )

    init {
        request?.let(::provide)
    }

    /** For a song that was opened without a request. Until then, the engine waits. */
    internal fun provide(request: HttpRequest) = NativeStream.provide(
        id, request.method.encodeToByteArray(), request.url.encodeToByteArray(), packHeaders(request.headers), request.body,
    )

    /** Loads all of it, and not only what the engine plays. Also tries again after a failure. */
    fun load() = NativeStream.load(id, true)
    fun unload() = NativeStream.load(id, false)

    /** While suspended, nothing is asked of the server. What the engine plays ends where the song is not there yet. */
    fun suspend(isSuspended: Boolean) = NativeStream.suspend(id, isSuspended)

    fun state(): StreamState = read(NativeStream.await(id, 0, 0, 0))

    /** Waits until [step] more than [loaded] bytes are there, or it ended. */
    suspend fun await(loaded: Long, step: Long): StreamState = withContext(Dispatchers.IO) {
        var state: StreamState
        do {
            ensureActive()
            state = read(NativeStream.await(id, loaded, step, WAIT_MS))
        } while (!state.isFinal && state.loaded < loaded + step)
        state
    }

    /** What the engine plays of it goes on. */
    override fun close() = NativeStream.close(id)

    private fun read(bytes: ByteArray?): StreamState {
        val reader = NativeReader(bytes ?: return StreamState(StreamState.Status.Failed, 0, -1, StreamFailure.Closed, 0, ""))
        val status = StreamState.Status.entries[reader.int()]
        val loaded = reader.long()
        val size = reader.long()
        val failure = StreamFailure.entries[reader.int()]
        reader.int()
        return StreamState(status, loaded, size, failure, httpStatus = reader.int(), answer = reader.text())
    }

    private companion object {
        /** How long a cancelled wait goes on at most. */
        const val WAIT_MS = 500L
    }
}

class StreamLimits(
    /** The most that is taken from a server that does not say how much is coming. */
    val maxUnknownBytes: Long = 2L shl 30,
    /** What stays free on the disk. */
    val reservedBytes: Long = 256L shl 20,
    /** How long a song that has begun may bring nothing new. */
    val patience: Duration = 1.minutes,
)

/** [size] is -1 until the server tells it. A server that refused the song gave [httpStatus] and [answer]. */
class StreamState(
    val status: Status,
    val loaded: Long,
    val size: Long,
    val failure: StreamFailure,
    val httpStatus: Int,
    val answer: String,
) {
    /** In the order of RemoteFile::Status. */
    enum class Status { Loading, Complete, Failed }

    val isFinal: Boolean get() = status != Status.Loading
}

/** In the order of RemoteFile::Failure. */
enum class StreamFailure { None, Network, Refused, Disk, Closed }

/** The functions of native/src/stream_jni.cpp. */
private object NativeStream {
    init {
        loadNativeLibrary(NativeStream::class.java)
    }

    @JvmStatic external fun open(path: ByteArray, durationMs: Long, maxUnknownBytes: Long, reservedBytes: Long, patienceMs: Long): Long
    @JvmStatic external fun provide(stream: Long, method: ByteArray, url: ByteArray, headers: ByteArray, body: ByteArray?)
    @JvmStatic external fun load(stream: Long, isWanted: Boolean)
    @JvmStatic external fun suspend(stream: Long, isSuspended: Boolean)
    @JvmStatic external fun await(stream: Long, loaded: Long, step: Long, ms: Long): ByteArray?
    @JvmStatic external fun close(stream: Long)
}
