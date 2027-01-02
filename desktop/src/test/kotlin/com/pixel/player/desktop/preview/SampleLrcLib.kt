package com.pixel.player.desktop.preview

import com.pixel.player.desktop.server.Http
import com.pixel.player.desktop.server.HttpRequest
import com.pixel.player.desktop.server.HttpResponse

/** Knows the song of the design and nothing else. */
internal object SampleLrcLib : Http {
    private const val SYNCED = "[00:50.00]Say I'm out here, you're out here\\n[01:07.00]Every road bends"

    override suspend fun send(request: HttpRequest): HttpResponse {
        val isKnown = "Way" in request.url
        val answer = if (isKnown) "[${entry(1, "'Way Out", 204, SYNCED)},${entry(2, "'Way Out", 204, null)},${entry(3, "Way Out", 206, SYNCED)}]" else "[]"
        return HttpResponse(200, emptyMap(), answer.encodeToByteArray())
    }

    private fun entry(id: Int, title: String, seconds: Int, synced: String?) =
        """{"id":$id,"trackName":"$title","artistName":"JMRL","albumName":"","duration":$seconds,"plainLyrics":"Every road bends",""" +
            """"syncedLyrics":${synced?.let { "\"$it\"" }}}"""
}
