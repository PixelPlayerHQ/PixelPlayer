package com.pixel.player.desktop.server

import com.sun.net.httpserver.HttpExchange
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** As much of Navidrome, or of an old Subsonic server, as the app talks to. */
internal class FakeSubsonicServer : FakeMusicServer() {
    /** False: an old server without OpenSubsonic, which lists songs only by album. */
    @Volatile var isOpen = true
    /** Only takes the password itself. */
    @Volatile var refusesTokens = false
    @Volatile var extensions = listOf("songLyrics", "playbackReport")
    @Volatile var lastScan = "2026-01-01T10:00:00Z"
    @Volatile var isScanning = false
    @Volatile var password = PASSWORD
    /** The most songs in one answer. */
    @Volatile var pageLimit = 500
    /** Whether it counts its songs. */
    @Volatile var counts = true
    /** Every page of albums is the first one. */
    @Volatile var ignoresAlbumOffset = false
    val endpoints = HashMap<String, Int>()

    override fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        if (!path.startsWith("/rest/")) return exchange.send(200, "text/html", "<html>Hello</html>".encodeToByteArray())
        val parameters = exchange.parameters(hasForm = true)
        fun parameter(name: String) = parameters.firstOrNull { it.first == name }?.second
        val endpoint = path.removePrefix("/rest/").removeSuffix(".view")
        synchronized(endpoints) { endpoints.merge(endpoint, 1, Int::plus) }
        val error = loginError(::parameter)
        if (error != null) return exchange.answer(error, "Wrong username or password")
        when (endpoint) {
            "ping" -> exchange.answer()
            "getOpenSubsonicExtensions" -> exchange.answer {
                put("openSubsonicExtensions", JSONArray(extensions.map { JSONObject().put("name", it).put("versions", JSONArray(listOf(1))) }))
            }
            "getScanStatus" -> exchange.answer {
                val status = JSONObject().put("scanning", isScanning).put("count", if (counts) songs.size else 0)
                if (isOpen) status.put("lastScan", lastScan)
                put("scanStatus", status)
            }
            "getIndexes" -> exchange.answer { put("indexes", JSONObject().put("lastModified", 0)) }
            "search3" -> {
                val offset = parameter("songOffset")?.toInt() ?: 0
                if (offset >= failsAfter) return exchange.send(500, "text/plain", "no".encodeToByteArray())
                val page = if (isOpen) songs.take(listsUpTo).drop(offset).take(minOf(pageLimit, parameter("songCount")!!.toInt())) else emptyList()
                exchange.answer { put("searchResult3", JSONObject().put("song", JSONArray(page.map(::json)))) }
            }
            "getAlbumList2" -> {
                val albums = songs.distinctBy { it.albumId }.drop(if (ignoresAlbumOffset) 0 else parameter("offset")!!.toInt()).take(parameter("size")!!.toInt())
                exchange.answer {
                    val list = albums.map { JSONObject().put("id", it.albumId).put("name", it.album).put("coverArt", "cover-${it.albumId}").put("songCount", songs.count { song -> song.albumId == it.albumId }) }
                    put("albumList2", JSONObject().put("album", JSONArray(list)))
                }
            }
            "getAlbum" -> exchange.answer {
                put("album", JSONObject().put("song", JSONArray(songs.filter { it.albumId == parameter("id") }.map(::json))))
            }
            "getStarred2" -> exchange.answer {
                put("starred2", JSONObject().put("song", JSONArray(songs.filter { it.id in favorites }.map(::json))))
            }
            "star", "unstar" -> {
                val id = parameter("id")!!
                if (songs.none { it.id == id }) return exchange.answer(70, "Song not found")
                exchange.answer()
                if (endpoint == "star") favorites += id else favorites -= id
            }
            "scrobble" -> exchange.answer().also { reports += "scrobble ${parameter("id")} ${parameter("submission")} ${parameter("time")}" }
            "reportPlayback" -> exchange.answer().also { reports += "${parameter("state")} ${parameter("mediaId")}" }
            "getPlaylists" -> exchange.answer {
                val list = playlists.map { (name, songs) ->
                    JSONObject().put("id", name).put("name", name).put("songCount", songs.size).put("changed", "2026-01-01T00:00:${10 + songs.hashCode().mod(50)}Z")
                }
                put("playlists", JSONObject().put("playlist", JSONArray(list)))
            }
            "getPlaylist" -> exchange.answer {
                val entries = playlists.getValue(parameter("id")!!).map { id -> json(songs.first { it.id == id }) }
                put("playlist", JSONObject().put("id", parameter("id")).put("entry", JSONArray(entries)))
            }
            "getLyricsBySongId" -> exchange.answer {
                val lines = listOf(JSONObject().put("start", 1000).put("value", "First"), JSONObject().put("start", 2000).put("value", "Second"))
                val lyrics = JSONObject().put("synced", true).put("lang", "en").put("line", JSONArray(lines))
                put("lyricsList", JSONObject().put("structuredLyrics", JSONArray(listOf(lyrics))))
            }
            "getLyrics" -> exchange.answer { put("lyrics", JSONObject().put("value", "Only words")) }
            "getSong" -> {
                val song = songs.firstOrNull { it.id == parameter("id") } ?: return exchange.answer(70, "Song not found")
                exchange.answer { put("song", json(song)) }
            }
            "getCoverArt" -> files["cover"]?.let { exchange.send(200, "image/png", it) } ?: exchange.answer(70, "Artwork not found")
            "stream" -> {
                val file = songs.firstOrNull { it.id == parameter("id") }?.let { files[it.file] }
                if (file == null) exchange.answer(70, "Song not found") else exchange.sendFile(file)
            }
            else -> exchange.send(404, "text/plain", "no".encodeToByteArray())
        }
    }

    private fun loginError(parameter: (String) -> String?): Int? {
        val token = parameter("t")
        if (token != null && refusesTokens) return 41
        val isRight = if (token != null) {
            token == MessageDigest.getInstance("MD5").digest("$password${parameter("s")}".encodeToByteArray()).toHexString()
        } else {
            parameter("p") == "enc:${password.encodeToByteArray().toHexString()}"
        }
        return if (isRight && parameter("u") in users) null else 40
    }

    private fun HttpExchange.answer(error: Int? = null, message: String = "", content: JSONObject.() -> Unit = {}) {
        val envelope = JSONObject().put("status", if (error == null) "ok" else "failed").put("version", "1.16.1")
        if (isOpen) envelope.put("openSubsonic", true).put("type", "navidrome").put("serverVersion", "0.58")
        if (error != null) envelope.put("error", JSONObject().put("code", error).put("message", message)) else envelope.content()
        send(200, "application/json", JSONObject().put("subsonic-response", envelope).toString().encodeToByteArray())
    }

    private fun json(song: FakeSong) = JSONObject()
        .put("id", song.id).put("title", song.title).put("artist", song.artist).put("album", song.album).put("albumId", song.albumId)
        .put("track", song.track).put("discNumber", 1).put("year", 2020).put("genre", "Rock").put("duration", song.seconds)
        .put("suffix", song.file.substringAfterLast('.')).put("bitRate", 900).put("samplingRate", 96_000).put("bitDepth", 24).put("channelCount", 2)
        .put("size", files[song.file]?.size ?: 1_000).put("path", "${song.artist}/${song.album}/${song.file}").put("created", "2025-05-05T05:05:05Z")
        .put("coverArt", "mf-${song.id}")
        .put("replayGain", JSONObject().put("trackGain", song.gainDb).put("albumGain", -7))
}
