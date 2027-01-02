package com.pixel.player.desktop.lyrics

import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.server.FakeFileServer
import com.pixel.player.desktop.server.SystemHttp
import com.sun.net.httpserver.HttpExchange
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class OnlineLyricsTest {
    @TempDir
    lateinit var folder: Path

    /** Answers like lrclib.net, with [entries] for whatever is asked. */
    private class FakeLrcLib : FakeFileServer() {
        @Volatile var entries = "[]"
        @Volatile var userAgent: String? = null
        val atOnce = AtomicInteger()
        @Volatile var mostAtOnce = 0

        override fun handle(exchange: HttpExchange) {
            mostAtOnce = maxOf(mostAtOnce, atOnce.incrementAndGet())
            userAgent = exchange.requestHeaders.getFirst("User-Agent")
            Thread.sleep(20)
            atOnce.decrementAndGet()
            exchange.send(200, "application/json", entries.encodeToByteArray())
        }
    }

    private val server = FakeLrcLib()
    private var time = 1_000_000L
    private fun lyrics() = OnlineLyrics(folder.resolve("lyrics"), SystemHttp, server.url, now = { time })

    @AfterEach
    fun close() = server.close()

    private val track = song("Song")
    private fun entry(title: String = "Song", text: String = "[00:01.00]one\\n[00:02.50]two") =
        """[{"id":1,"name":"$title","trackName":"$title","artistName":"Artist","albumName":null,"duration":200.0,"instrumental":false,""" +
            """"plainLyrics":"one\\ntwo","syncedLyrics":"$text","somethingNew":1}]"""

    @Test
    fun `what was found is kept and not asked for again`() = runBlocking {
        server.entries = entry()
        assertThat(lyrics().found(track)).isNull()
        assertThat(lyrics().lookUp(track)!!.synced!!.map { it.time to it.line }).containsExactly(1_000 to "one", 2_500 to "two").inOrder()
        assertThat(server.requests).hasSize(1)
        assertThat(server.requests.single()).isEqualTo("/api/search?track_name=Song&artist_name=Artist")
        assertThat(server.userAgent).startsWith("PixelPlayer/")
        assertThat(server.userAgent).contains("https://")
        assertThat(lyrics().found(track)!!.synced).hasSize(2)
        assertThat(server.requests).hasSize(1)
    }

    @Test
    fun `a song without lyrics is asked for once a week, and again with other tags`() = runBlocking {
        server.entries = entry("Something else")
        val asked = LyricsMatching.requests(track).size
        assertThat(lyrics().lookUp(track)).isNull()
        assertThat(server.requests).hasSize(asked)
        time += 6 * DAY
        assertThat(lyrics().lookUp(track)).isNull()
        assertThat(server.requests).hasSize(asked)
        time += 2 * DAY
        lyrics().lookUp(track)
        assertThat(server.requests).hasSize(asked * 2)
        lyrics().lookUp(track.copy(title = "Songs"))
        assertThat(server.requests.size).isGreaterThan(asked * 2)
    }

    @Test
    fun `a server in trouble is left alone, and no miss is remembered`() = runBlocking {
        server.status = 503
        val lyrics = lyrics()
        assertThat(lyrics.lookUp(track)).isNull()
        assertThat(server.requests).hasSize(1)
        assertThat(lyrics.search("song", track)).isEqualTo(LyricsAnswer.NoAnswer)
        server.status = 429
        assertThat(lyrics.search("song", track)).isEqualTo(LyricsAnswer.NoAnswer)
        server.status = null
        server.entries = entry()
        val before = server.requests.size
        assertThat(lyrics.lookUp(track)).isNull()
        assertThat(server.requests).hasSize(before)
        // After a restart nobody waits any more, and the song was not written off.
        assertThat(lyrics().lookUp(track)).isNotNull()
    }

    @Test
    fun `there is one request at a time`() = runBlocking {
        val lyrics = lyrics()
        List(3) { async { lyrics.search("song $it", track) } }.awaitAll()
        assertThat(server.requests).hasSize(3)
        assertThat(server.mostAtOnce).isEqualTo(1)
    }

    @Test
    fun `a choice by hand is kept apart from what was found, and only its words are sent`() = runBlocking {
        server.entries = entry("Something else", text = "")
        val lyrics = lyrics()
        val answer = lyrics.search("é & more", track) as LyricsAnswer.Found
        assertThat(server.requests.single()).isEqualTo("/api/search?q=%C3%A9+%26+more")
        assertThat(answer.lyrics.single().isSynced).isFalse()
        assertThat(lyrics.chosen(track)).isNull()
        lyrics.choose(track, answer.lyrics.single())
        assertThat(lyrics().chosen(track)!!.plain).containsExactly("one", "two").inOrder()
        assertThat(lyrics().found(track)).isNull()
        assertThat(Files.list(folder.resolve("lyrics")).use { files -> files.map { it.fileName.toString() }.toList() }).containsExactly("7.chosen.lrc")
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
