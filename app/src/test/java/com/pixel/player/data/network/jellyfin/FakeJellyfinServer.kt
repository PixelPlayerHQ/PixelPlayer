package com.pixel.player.data.network.jellyfin

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/** In-process Jellyfin server: an OkHttp interceptor that records requests and lets [answer] reply. */
internal class FakeJellyfinServer(@Volatile var answer: (Request) -> Reply) {

    data class Reply(val code: Int, val body: String, val contentType: String = "application/json")

    val requests = CopyOnWriteArrayList<Request>()

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val reply = answer(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(reply.code)
                .message("fake")
                .header("Content-Type", reply.contentType)
                .body(reply.body.toResponseBody(reply.contentType.toMediaType()))
                .build()
        }
        .build()

    fun api(deviceId: String = "test-device") = JellyfinApiService(client, JellyfinDeviceId { deviceId })

    companion object {
        fun http(code: Int) = Reply(code, "")

        fun webPage() = Reply(200, "<!DOCTYPE html><html></html>", "text/html")

        fun items(items: List<JSONObject>, total: Int = items.size) = Reply(
            200,
            JSONObject().put("Items", JSONArray(items)).put("TotalRecordCount", total).toString()
        )

        fun signedIn(token: String, userId: String) = Reply(
            200,
            JSONObject().put("AccessToken", token).put("User", JSONObject().put("Id", userId)).toString()
        )

        fun song(id: String) = JSONObject().put("Id", id).put("Name", "Song $id").put("Type", "Audio")
            .put("MediaType", "Audio").put("Album", "Album").put("DateCreated", "2024-05-01T10:00:00.0000000Z")

        fun playlist(id: String) = JSONObject().put("Id", id).put("Name", "Playlist $id").put("MediaType", "Audio")

        fun musicLibrary(id: String) = JSONObject().put("Id", id).put("Name", id).put("CollectionType", "music")
    }
}
