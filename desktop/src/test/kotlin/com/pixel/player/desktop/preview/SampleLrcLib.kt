package com.pixel.player.desktop.preview

import com.pixel.player.desktop.server.Http
import com.pixel.player.desktop.server.HttpRequest
import com.pixel.player.desktop.server.HttpResponse

/** Knows the song of the design and nothing else. */
internal object SampleLrcLib : Http {
    private const val SYNCED = "[00:50.00]Say I'm 'bout it, you're 'bout it\\n[01:07.00]Everyone grows"

    override suspend fun send(request: HttpRequest): HttpResponse {
        val isKnown = "Bout" in request.url
        val answer = if (isKnown) "[${entry(1, "'Bout It", 204, SYNCED)},${entry(2, "'Bout It", 204, null)},${entry(3, "Bout It", 206, SYNCED)}]" else "[]"
        return HttpResponse(200, emptyMap(), answer.encodeToByteArray())
    }

    private fun entry(id: Int, title: String, seconds: Int, synced: String?) =
        """{"id":$id,"trackName":"$title","artistName":"JMSN","albumName":"","duration":$seconds,"plainLyrics":"Everyone grows",""" +
            """"syncedLyrics":${synced?.let { "\"$it\"" }}}"""
}
