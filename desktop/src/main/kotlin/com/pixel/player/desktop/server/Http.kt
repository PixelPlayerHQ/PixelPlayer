package com.pixel.player.desktop.server

import com.pixel.player.desktop.engine.NativeReader
import com.pixel.player.desktop.engine.loadNativeLibrary
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** [url] and [headers] can hold a login: they never go into a log, an error or a file. */
internal class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val timeoutSeconds: Int = 20,
)

/** The names of [headers] are in lower case. */
internal class HttpResponse(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
    val isSuccess: Boolean get() = status in 200..299
    fun text(): String = body.decodeToString()
}

/** No complete answer came. In the order of HttpError in native/src/http.h. */
internal enum class HttpProblem { None, Offline, NoHost, NoConnection, Timeout, Lost, Untrusted, InvalidUrl, Cancelled, Other }

internal class HttpFailure(val problem: HttpProblem) : IOException("The request failed: $problem")

internal fun interface Http {
    /** The answer with any status. Throws [HttpFailure] when there is none. */
    suspend fun send(request: HttpRequest): HttpResponse
}

/** The network of the system with its certificates, proxies and VPNs. */
internal object SystemHttp : Http {
    private const val MAX_BYTES = 64L shl 20

    override suspend fun send(request: HttpRequest): HttpResponse = coroutineScope {
        val call = NativeHttp.newCall(
            request.method.encodeToByteArray(), request.url.encodeToByteArray(), packHeaders(request.headers),
            request.body, request.timeoutSeconds,
        )
        val answer = async(Dispatchers.IO) { NativeHttp.execute(call, MAX_BYTES) }
        try {
            NativeReader(answer.await()).response()
        } catch (e: CancellationException) {
            NativeHttp.cancel(call)
            throw e
        }
    }

    private fun NativeReader.response(): HttpResponse {
        val problem = HttpProblem.entries[int()]
        if (problem != HttpProblem.None) throw HttpFailure(problem)
        val status = int()
        val headers = buildMap { repeat(int()) { put(text(), text()) } }
        return HttpResponse(status, headers, bytes())
    }
}

/**
 * Names and values, each with a zero byte behind it, as httpHeaders() in native/src reads them. Throws
 * [HttpFailure] for one that holds such a byte itself: a token comes from a server.
 */
internal fun packHeaders(headers: Map<String, String>): ByteArray = headers.entries.joinToString("") { (name, value) ->
    if ('\u0000' in name || '\u0000' in value) throw HttpFailure(HttpProblem.Other)
    "$name\u0000$value\u0000"
}.encodeToByteArray()

/** The functions of native/src/http_jni.cpp. */
private object NativeHttp {
    init {
        loadNativeLibrary(NativeHttp::class.java)
    }

    @JvmStatic external fun newCall(method: ByteArray, url: ByteArray, headers: ByteArray, body: ByteArray?, timeoutSeconds: Int): Long
    @JvmStatic external fun execute(call: Long, maxBytes: Long): ByteArray
    @JvmStatic external fun cancel(call: Long)
}
