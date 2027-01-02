package com.pixel.player.desktop.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A web server on this machine that can be as slow and as unreliable as a real one. */
open class FakeFileServer : AutoCloseable {
    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = this@FakeFileServer.executor
        createContext("/") { exchange -> exchange.use(::answer) }
        start()
    }

    val url = "http://127.0.0.1:${server.address.port}"
    val files = HashMap<String, ByteArray>()

    /** Path and query of every request, in order. */
    val requests: MutableList<String> = Collections.synchronizedList(ArrayList())
    val ranges: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** 0 sends as fast as it can. */
    @Volatile var bytesPerSecond = 0
    @Volatile var hasRanges = true
    /** Of files. */
    val sentBytes = AtomicLong()
    /** Whether an answer without a range tells its size. */
    @Volatile var hasLength = true

    /** The next so many answers break off after [dropAfter] bytes. */
    val drops = AtomicInteger()
    @Volatile var dropAfter = 0

    /** Answers everything with this status instead. */
    @Volatile var status: Int? = null

    private fun answer(exchange: HttpExchange) {
        requests += exchange.requestURI.toString()
        val failure = status
        if (failure != null) exchange.send(failure, "text/plain", ByteArray(0)) else handle(exchange)
    }

    protected open fun handle(exchange: HttpExchange) {
        val file = files[exchange.requestURI.path.removePrefix("/")]
        if (file == null) exchange.send(404, "text/plain", "nothing".encodeToByteArray()) else exchange.sendFile(file)
    }

    /** From the address and, if it [hasForm], from the body. */
    protected fun HttpExchange.parameters(hasForm: Boolean = false): List<Pair<String, String>> {
        val form = if (hasForm && requestMethod == "POST") requestBody.readAllBytes().decodeToString() else null
        return listOfNotNull(requestURI.rawQuery, form?.ifEmpty { null }).flatMap { it.split('&') }.map {
            URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8)
        }
    }

    protected fun HttpExchange.send(status: Int, type: String, body: ByteArray) {
        responseHeaders["Content-Type"] = type
        sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
        if (body.isNotEmpty()) responseBody.write(body)
    }

    protected fun HttpExchange.sendFile(file: ByteArray, type: String = "audio/flac") {
        responseHeaders["Content-Type"] = type
        val range = requestHeaders.getFirst("Range")?.takeIf { hasRanges }?.removePrefix("bytes=")
        ranges += range.orEmpty()
        val from = range?.substringBefore('-')?.toInt() ?: 0
        val to = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(file.size - 1) ?: (file.size - 1)
        if (range != null) responseHeaders["Content-Range"] = "bytes $from-$to/${file.size}"
        val length = to - from + 1
        sendResponseHeaders(if (range != null) 206 else 200, if (range != null || hasLength) length.toLong() else 0)
        val isDropped = drops.getAndUpdate { maxOf(0, it - 1) } > 0
        val end = if (isDropped) from + minOf(length, dropAfter) else to + 1
        var at = from
        while (at < end) {
            val count = minOf(CHUNK, end - at)
            responseBody.write(file, at, count)
            responseBody.flush()
            at += count
            sentBytes.addAndGet(count.toLong())
            if (bytesPerSecond > 0) Thread.sleep(count * 1000L / bytesPerSecond)
        }
        // Closing a body that is not complete closes the connection.
    }

    private inline fun HttpExchange.use(block: (HttpExchange) -> Unit) = try {
        block(this)
    } catch (_: java.io.IOException) {
        // The client went away.
    } finally {
        try { close() } catch (_: java.io.IOException) { }
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    private companion object {
        const val CHUNK = 8 * 1024
    }
}
