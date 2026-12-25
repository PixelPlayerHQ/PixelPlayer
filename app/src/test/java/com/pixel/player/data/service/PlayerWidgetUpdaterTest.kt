package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.ui.glancewidget.PlayerWidgetBoard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerWidgetUpdaterTest {

    /** The widgets, which outlive every service. */
    private class Board : PlayerWidgetBoard {
        var isAnyPlaced = true
        var lookups = 0
        var stored = PlayerInfo()
        var takesMs = 0L
        val history = mutableListOf<PlayerInfo>()

        override suspend fun isAnyPlaced(): Boolean = isAnyPlaced.also { lookups++ }

        override suspend fun stored(): PlayerInfo = stored

        override suspend fun show(playerInfo: PlayerInfo) {
            stored = playerInfo
            delay(takesMs)
            history += playerInfo
        }
    }

    /** A service with its player: the song it is at, or null when it is empty. */
    private class Service(test: TestScope, board: Board) {
        val scope = CoroutineScope(test.backgroundScope.coroutineContext + Job())
        var song: String? = null
        var isPlaying = false
        var loads = 0
        val covers = HashMap<String, CompletableDeferred<ByteArray?>>()

        val updater = PlayerWidgetUpdater(
            scope = scope,
            appScope = test.backgroundScope,
            board = board,
            awaitPlayer = {},
            readPlayer = {
                val song = song
                val isPlaying = isPlaying
                WidgetPlayback(isEmpty = song == null) {
                    WidgetSong(
                        info = PlayerInfo(mediaId = song.orEmpty(), songTitle = song.orEmpty(), isPlaying = isPlaying),
                        artwork = song?.let {
                            WidgetArtworkRequest(it, listOf("cover/$it"), null, WidgetPalette(AlbumArtPaletteStyle.default, 0))
                        }
                    )
                }
            },
            loadArtwork = { request ->
                loads++
                WidgetArtwork(covers[request.mediaId]?.await() ?: coverOf(request.mediaId!!), colors = null)
            },
            clock = { test.currentTime }
        ).also { it.attach() }

        fun play(song: String) {
            this.song = song
            isPlaying = true
            updater.request()
        }

        /** What MusicService does when it is closed, up to the end of its scope. */
        fun unload(closesQueue: Boolean) {
            updater.onUnload(closesQueue)
            song = null
            isPlaying = false
            updater.request()
            updater.release()
            scope.cancel()
        }
    }

    private val board = Board()

    @Test
    fun `closing the player from the notification clears the widgets`() = runTest {
        val service = Service(this, board)
        service.play("a")
        passTime(1_000L)
        assertThat(board.stored.isPlaying).isTrue()

        service.unload(closesQueue = true)
        passTime(1_000L)

        assertThat(board.stored).isEqualTo(PlayerInfo())
        assertThat(PlayerWidgetUpdater.isPlayerRunning).isFalse()
    }

    @Test
    fun `swiping the app away or a service that ends by itself leaves the song, paused`() = runTest {
        val ends = listOf<Service.() -> Unit>(
            { unload(closesQueue = false) },
            { updater.release(); scope.cancel() }
        )
        for (end in ends) {
            val service = Service(this, board)
            service.play("a")
            passTime(1_000L)
            assertThat(board.stored.isPlaying).isTrue()

            service.end()
            passTime(1_000L)

            assertThat(board.stored.songTitle).isEqualTo("a")
            assertThat(board.stored.isPlaying).isFalse()
            assertThat(board.stored.albumArt).isEqualTo(coverOf("a"))
        }
    }

    @Test
    fun `the last write of a closed service does not replace what the next one shows`() = runTest {
        val old = Service(this, board)
        old.play("a")
        passTime(1_000L)
        val cover = CompletableDeferred<ByteArray?>()
        old.covers["b"] = cover
        old.song = "b"
        old.unload(closesQueue = false)
        passTime(PlayerWidgetUpdater.ARTWORK_GRACE_MS + 1)

        val new = Service(this, board)
        new.play("c")
        passTime(1_000L)
        cover.complete(coverOf("b"))
        passTime(1_000L)

        assertThat(board.stored.songTitle).isEqualTo("c")
        new.updater.release()
    }

    @Test
    fun `a slow cover does not hold back the new title`() = runTest {
        val service = Service(this, board)
        service.play("a")
        passTime(1_000L)
        val cover = CompletableDeferred<ByteArray?>()
        service.covers["b"] = cover

        service.play("b")
        passTime(PlayerWidgetUpdater.DEBOUNCE_MS + PlayerWidgetUpdater.ARTWORK_GRACE_MS + 1)

        assertThat(board.stored.songTitle).isEqualTo("b")
        // Never the old song's cover beside the new title.
        assertThat(board.stored.albumArt).isNull()

        cover.complete(coverOf("b"))
        runCurrent()
        assertThat(board.stored.albumArt).isEqualTo(coverOf("b"))
        service.updater.release()
    }

    @Test
    fun `a pause shows at once while the cover still loads, without asking for it again`() = runTest {
        val service = Service(this, board)
        service.covers["a"] = CompletableDeferred()
        service.play("a")
        passTime(1_000L)

        service.isPlaying = false
        service.updater.request()
        passTime(1_000L)

        assertThat(board.stored.isPlaying).isFalse()
        assertThat(service.loads).isEqualTo(1)
        service.updater.release()
    }

    @Test
    fun `an update cut off by the next one is repeated`() = runTest {
        val service = Service(this, board)
        board.takesMs = 100L
        service.play("a")
        passTime(PlayerWidgetUpdater.DEBOUNCE_MS + 50)
        service.updater.request()
        passTime(1_000L)

        assertThat(board.history).hasSize(1)
        service.updater.release()
    }

    @Test
    fun `the first widget placed while music plays shows it`() = runTest {
        board.isAnyPlaced = false
        val service = Service(this, board)
        service.play("a")
        passTime(1_000L)
        service.play("b")
        passTime(1_000L)
        assertThat(board.lookups).isEqualTo(1)

        board.isAnyPlaced = true
        PlayerWidgetUpdater.refreshRunning()
        passTime(1_000L)

        assertThat(board.stored.songTitle).isEqualTo("b")
        assertThat(board.stored.isPlaying).isTrue()
        service.updater.release()
    }

    @Test
    fun `a quick cover comes with the title, and nothing is written while nothing changes`() = runTest {
        val service = Service(this, board)
        service.play("a")
        passTime(1_000L)
        service.updater.request()
        passTime(1_000L)

        assertThat(board.history).hasSize(1)
        assertThat(board.history.single().albumArt).isEqualTo(coverOf("a"))
        service.updater.release()
    }

    private fun TestScope.passTime(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private companion object {
        fun coverOf(song: String) = song.toByteArray()
    }
}
