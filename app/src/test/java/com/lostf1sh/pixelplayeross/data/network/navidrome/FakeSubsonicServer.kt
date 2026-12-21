package com.lostf1sh.pixelplayeross.data.network.navidrome

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject

/** In-process Subsonic server: an OkHttp interceptor answering per endpoint, recording requests. */
class FakeSubsonicServer {

    data class Reply(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

    val requests = mutableListOf<Request>()
    private val routes = mutableMapOf<String, ArrayDeque<Reply>>()

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val endpoint = request.endpoint
            val queue = routes[endpoint] ?: error("Unexpected request to $endpoint")
            val reply = if (queue.size > 1) queue.removeFirst() else queue.first()
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(reply.code)
                .message("fake")
                .apply { reply.headers.forEach { (name, value) -> header(name, value) } }
                .body(reply.body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    /** Queues replies for [endpoint]; the last one repeats. */
    fun on(endpoint: String, vararg replies: Reply) {
        routes.getOrPut(endpoint) { ArrayDeque() }.addAll(replies)
    }

    fun requestsTo(endpoint: String): List<Request> = requests.filter { it.endpoint == endpoint }

    companion object {
        fun ok(envelope: JSONObject.() -> Unit = {}): Reply = Reply(200, envelope("ok", envelope))

        fun failed(code: Int, message: String = "error $code"): Reply = Reply(
            200,
            envelope("failed") { put("error", JSONObject().put("code", code).put("message", message)) }
        )

        fun http(code: Int, headers: Map<String, String> = emptyMap()): Reply = Reply(code, "", headers)

        private fun envelope(status: String, fill: JSONObject.() -> Unit): String =
            JSONObject().put(
                "subsonic-response",
                JSONObject().put("status", status).put("version", "1.16.1").apply(fill)
            ).toString()
    }
}

val Request.endpoint: String
    get() = url.pathSegments.last().removeSuffix(".view")

/** Parameters in order, from the form body for POST or the query string for GET. */
val Request.params: List<Pair<String, String>>
    get() {
        val form = body as? FormBody
        return if (form != null) {
            (0 until form.size).map { form.name(it) to form.value(it) }
        } else {
            (0 until url.querySize).map { url.queryParameterName(it) to (url.queryParameterValue(it) ?: "") }
        }
    }

fun Request.param(name: String): String? = params.firstOrNull { it.first == name }?.second

fun Request.paramValues(name: String): List<String> = params.filter { it.first == name }.map { it.second }
