package com.pixel.player.desktop.server

import com.sun.net.httpserver.HttpExchange
import java.time.Instant
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/** As much of Jellyfin as the app talks to. */
internal class FakeJellyfinServer : FakeMusicServer() {
    val tokens: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val signIns = AtomicInteger()

    /** Of the one who signs in, whatever the name. */
    @Volatile var userId = "u1"

    /** Whether its lists say how long they are. */
    @Volatile var tellsTotals = true

    /** All tokens expire after so many more requests. Never if negative. */
    val requestsLeft = AtomicInteger(-1)

    override fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val parameters = exchange.parameters(hasForm = false).toMap()
        if (path == "/System/Info/Public") return exchange.json(JSONObject().put("ProductName", "Jellyfin Server").put("Version", "10.11.0"))
        if (path.startsWith("/rest/")) return exchange.send(404, "text/plain", "no".encodeToByteArray())
        if (path == "/Users/AuthenticateByName") return signIn(exchange)
        val token = Regex("Token=\"([^\"]+)\"").find(exchange.requestHeaders.getFirst("Authorization").orEmpty())?.groupValues?.get(1)
        if (token in tokens && requestsLeft.get() >= 0 && requestsLeft.getAndDecrement() == 0) tokens.clear()
        if (token !in tokens) return exchange.send(401, "text/plain", ByteArray(0))
        val parts = path.trim('/').split('/')
        val last = parts.last()
        when {
            path == "/Users/$userId/Items" -> exchange.json(items(parameters) ?: return exchange.send(500, "text/plain", "no".encodeToByteArray()))
            path.startsWith("/Playlists/") -> exchange.json(list(playlists.getValue(parts[1]).map { id -> json(songs.first { it.id == id }) }))
            path.startsWith("/Users/$userId/FavoriteItems/") -> {
                if (songs.none { it.id == last }) return exchange.send(404, "text/plain", "no".encodeToByteArray())
                if (exchange.requestMethod == "POST") favorites += last else favorites -= last
                exchange.json(JSONObject())
            }
            path.startsWith("/Users/$userId/PlayedItems/") -> {
                reports += "played $last ${parameters["DatePlayed"]}"
                exchange.json(JSONObject())
            }
            path == "/Sessions/Logout" -> {
                tokens.remove(token)
                exchange.send(204, "text/plain", ByteArray(0))
            }
            path.startsWith("/Sessions/Playing") -> {
                val body = JSONObject(exchange.requestBody.readAllBytes().decodeToString())
                reports += "$last ${body.getString("ItemId")} ${body.getBoolean("IsPaused")}"
                exchange.send(204, "text/plain", ByteArray(0))
            }
            last == "stream" -> {
                val file = songs.firstOrNull { it.id == parts[1] }?.let { files[it.file] }
                if (file == null) exchange.send(404, "text/plain", "no".encodeToByteArray()) else exchange.sendFile(file)
            }
            last == "Primary" -> files["cover"]?.let { exchange.send(200, "image/png", it) } ?: exchange.send(404, "text/plain", "no".encodeToByteArray())
            last == "Lyrics" -> exchange.json(
                JSONObject().put("Metadata", JSONObject().put("IsSynced", true)).put(
                    "Lyrics",
                    JSONArray(listOf(JSONObject().put("Text", "First").put("Start", 10_000_000), JSONObject().put("Text", "Second").put("Start", 20_000_000))),
                ),
            )
            else -> exchange.send(404, "text/plain", "no".encodeToByteArray())
        }
    }

    private fun signIn(exchange: HttpExchange) {
        val login = JSONObject(exchange.requestBody.readAllBytes().decodeToString())
        if (login.getString("Username") !in users || login.getString("Pw") != PASSWORD) return exchange.send(401, "text/plain", ByteArray(0))
        val token = "token${signIns.incrementAndGet()}".also(tokens::add)
        exchange.json(JSONObject().put("AccessToken", token).put("User", JSONObject().put("Id", userId)))
    }

    private fun items(parameters: Map<String, String>): JSONObject? {
        if (parameters["IncludeItemTypes"] == "Playlist") {
            return list(playlists.keys.map { JSONObject().put("Id", it).put("Name", it).put("MediaType", "Audio") })
        }
        val since = parameters["MinDateLastSaved"]?.let { Instant.parse(it).epochSecond } ?: 0
        val found = songs.filter { it.savedAt >= since && (parameters["Filters"] != "IsFavorite" || it.id in favorites) }
        val start = parameters["StartIndex"]?.toInt() ?: 0
        if (start >= failsAfter) return null
        val page = list(found.take(listsUpTo).drop(start).take(parameters.getValue("Limit").toInt()).map(::json))
        return if (tellsTotals) page.put("TotalRecordCount", found.size) else page
    }

    private fun list(items: List<JSONObject>) = JSONObject().put("Items", JSONArray(items)).apply { if (tellsTotals) put("TotalRecordCount", items.size) }

    private fun json(song: FakeSong): JSONObject {
        val audio = JSONObject().put("Type", "Audio").put("Codec", "flac").put("SampleRate", 96_000).put("BitDepth", 24).put("Channels", 2).put("BitRate", 900_000)
        val source = JSONObject().put("Path", "/media/${song.artist}/${song.album}/${song.file}").put("Container", "flac")
            .put("Size", files[song.file]?.size ?: 1_000).put("MediaStreams", JSONArray(listOf(audio)))
        return JSONObject().put("Id", song.id).put("Name", song.title).put("Type", "Audio").put("MediaType", "Audio")
            .put("Artists", JSONArray(listOf(song.artist))).put("AlbumArtist", song.artist).put("Album", song.album).put("AlbumId", song.albumId)
            .put("AlbumPrimaryImageTag", "tag-${song.albumId}").put("IndexNumber", song.track).put("ParentIndexNumber", 1).put("ProductionYear", 2020)
            .put("Genres", JSONArray(listOf("Rock"))).put("RunTimeTicks", song.seconds * 10_000_000L).put("DateCreated", "2025-05-05T05:05:05Z")
            .put("MediaSources", JSONArray(listOf(source))).put("NormalizationGain", song.gainDb)
    }

    private fun HttpExchange.json(body: JSONObject) = send(200, "application/json", body.toString().encodeToByteArray())
}
