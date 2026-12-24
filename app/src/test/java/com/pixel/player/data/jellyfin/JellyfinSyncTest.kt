package com.pixel.player.data.jellyfin

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.http
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.items
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.musicLibrary
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.playlist
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.song
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.webPage
import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class JellyfinSyncTest {

    @TempDir
    lateinit var directory: File

    private var views: () -> FakeJellyfinServer.Reply = { items(emptyList()) }
    private var librarySongs = listOf("s1", "s2")
    private var library: (Request) -> FakeJellyfinServer.Reply = ::libraryPage
    private var playlists: () -> FakeJellyfinServer.Reply = { items(listOf(playlist("p1"))) }
    private var playlistSongs: (Request) -> FakeJellyfinServer.Reply = { items(listOf(song("s1"))) }

    private val server = FakeJellyfinServer { request ->
        when {
            request.url.encodedPath.endsWith("/Views") -> views()
            request.isLibraryPage -> library(request)
            request.url.queryParameter("IncludeItemTypes") == "Playlist" -> playlists()
            request.url.encodedPath.startsWith("/Playlists/") -> playlistSongs(request)
            else -> http(404)
        }
    }

    private val harness by lazy { JellyfinRepositoryHarness(directory, server) }

    private val Request.isLibraryPage: Boolean
        get() = url.queryParameter("IncludeItemTypes") == "Audio"

    private val Request.startIndex: Int
        get() = url.queryParameter("StartIndex")!!.toInt()

    private fun libraryPage(request: Request): FakeJellyfinServer.Reply = items(
        librarySongs.drop(request.startIndex).take(PAGE_SIZE).map(::song),
        total = librarySongs.size
    )

    private fun libraryStartIndexes(): List<Int> = server.requests.filter { it.isLibraryPage }.map { it.startIndex }

    @Test
    fun `a sync says what it couldn't read and stays due although a complete one was just made`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(repository.isFullSyncDue).isFalse()

        playlistSongs = { http(500) }
        val withoutOnePlaylist = repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(withoutOnePlaylist.failedPlaylistCount).isEqualTo(1)
        assertThat(harness.repository().isFullSyncDue).isTrue()
        assertThat(repository.needsFirstSync).isFalse()

        playlists = { http(500) }
        val withoutPlaylists = repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.librarySongIds()).containsExactly("s1", "s2")
        assertThat(withoutPlaylists.libraryError).isNull()
        assertThat(withoutPlaylists.playlistsError).isInstanceOf(JellyfinHttpException::class.java)
        assertThat(repository.isFullSyncDue).isTrue()

        library = { http(503) }
        playlists = { http(503) }
        val failure = repository.syncAllPlaylistsAndSongs().exceptionOrNull()
        assertThat((failure as JellyfinHttpException).statusCode).isEqualTo(503)
        assertThat(repository.syncState.value.lastOutcome!!.result.isFailure).isTrue()
        assertThat(repository.isFullSyncDue).isTrue()
    }

    @Test
    fun `a library that can't be read keeps the old songs and the pending selection`() = runBlocking {
        val repository = harness.repository()
        views = { items(listOf(musicLibrary("a"), musicLibrary("b"))) }
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(repository.librarySelectionNeedsSyncFlow.first()).isFalse()

        repository.setSelectedLibraryIds(setOf("a"), repository.getLibraries().getOrThrow())
        library = { http(500) }
        val summary = repository.syncAllPlaylistsAndSongs().getOrThrow()

        assertThat(summary.libraryError).isInstanceOf(JellyfinHttpException::class.java)
        assertThat(summary.playlistCount).isEqualTo(1)
        assertThat(harness.librarySongIds()).containsExactly("s1", "s2")
        // Also for a screen opened later.
        assertThat(harness.repository().librarySelectionNeedsSyncFlow.first()).isTrue()

        library = ::libraryPage
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(repository.librarySelectionNeedsSyncFlow.first()).isFalse()
    }

    @Test
    fun `a sync never reads libraries the user left out because their list is missing`() = runBlocking {
        val repository = harness.repository()
        harness.selectedLibraryIds.value = setOf("a")
        views = { webPage() }

        val summary = repository.syncAllPlaylistsAndSongs().getOrThrow()

        assertThat(summary.libraryError).isInstanceOf(JSONException::class.java)
        assertThat(libraryStartIndexes()).isEmpty()
    }

    @Test
    fun `choosing every library also covers libraries added later`() = runBlocking {
        val repository = harness.repository()
        views = { items(listOf(musicLibrary("a"), musicLibrary("b"), JSONObject().put("Id", "movies").put("Name", "M"))) }
        val libraries = repository.getLibraries().getOrThrow()

        repository.setSelectedLibraryIds(setOf("a", "b"), libraries)
        assertThat(harness.selectedLibraryIds.value).isEmpty()

        repository.setSelectedLibraryIds(setOf("b"), libraries)
        assertThat(harness.selectedLibraryIds.value).containsExactly("b")

        // Saved by an earlier version, when it still named every library.
        harness.selectedLibraryIds.value = setOf("a", "b")
        repository.normalizeLibrarySelection(libraries)
        assertThat(harness.selectedLibraryIds.value).isEmpty()
    }

    @Test
    fun `an interrupted library sync goes on where it stopped`() = runBlocking {
        librarySongs = List(1_200) { "s$it" }
        library = { request -> if (request.startIndex == 998) http(500) else libraryPage(request) }
        harness.repository().syncAllPlaylistsAndSongs()
        assertThat(harness.librarySongIds()).isEmpty()
        server.requests.clear()

        library = ::libraryPage
        // A new process: nothing is left in memory.
        harness.repository().syncAllPlaylistsAndSongs().getOrThrow()

        // Each page starts with the last song of the one before.
        assertThat(libraryStartIndexes()).containsExactly(998)
        assertThat(harness.librarySongIds()).isEqualTo(librarySongs)
    }

    /** Interrupts a sync after the first page; finishing it must miss no song after [change] on the server. */
    private fun assertNothingMissedAfter(change: (List<String>) -> List<String>) = runBlocking {
        librarySongs = List(600) { "s$it" }
        library = { request -> if (request.startIndex > 0) http(500) else libraryPage(request) }
        harness.repository().syncAllPlaylistsAndSongs()

        librarySongs = change(librarySongs)
        library = ::libraryPage
        harness.repository().syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.librarySongIds()).isEqualTo(librarySongs)
    }

    @Test
    fun `a song renamed between two parts of a sync doesn't make it miss another`() {
        // s500 moves to the first page, which is already read.
        assertNothingMissedAfter { it - "s0" + "s0" }
    }

    @Test
    fun `songs renamed across a page boundary that stays in place aren't missed`() {
        assertNothingMissedAfter { listOf("s550") + (it - "s10" - "s550") + "s10" }
    }

    @Test
    fun `songs that may have been missed are not deleted`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(repository.isFullSyncDue).isFalse()

        // Counts a song it never lists.
        library = { items(listOf(song("s1"), song("s3")), total = 3) }
        repository.syncAllPlaylistsAndSongs().getOrThrow()

        assertThat(harness.librarySongIds()).containsExactly("s1", "s2", "s3")
        assertThat(repository.isFullSyncDue).isTrue()

        library = { items(listOf(song("s1"), song("s3"))) }
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.librarySongIds()).containsExactly("s1", "s3")
        assertThat(repository.isFullSyncDue).isFalse()
    }

    @Test
    fun `one library that answers empty for a moment keeps its songs`() = runBlocking {
        var glitches = 0
        views = { items(listOf(musicLibrary("a"), musicLibrary("b"), musicLibrary("c"))) }
        harness.selectedLibraryIds.value = setOf("a", "b")
        library = { request ->
            val id = request.url.queryParameter("ParentId")
            if (id == "b" && glitches-- > 0) items(emptyList()) else items(listOf(song("${id}1")))
        }
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()

        glitches = 1
        repository.syncAllPlaylistsAndSongs().getOrThrow()

        assertThat(harness.librarySongIds()).containsExactly("a1", "b1")
    }

    @Test
    fun `the last playlist and an emptied library disappear once the server confirms it`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.appPlaylists.keys).containsExactly("jellyfin_playlist:p1")

        // A server that only answers empty once is not believed.
        var glitches = 1
        playlists = { items(if (glitches-- > 0) emptyList() else listOf(playlist("p1"))) }
        assertThat(repository.syncPlaylists().exceptionOrNull()).isInstanceOf(IOException::class.java)
        assertThat(harness.appPlaylists.keys).containsExactly("jellyfin_playlist:p1")

        playlists = { items(emptyList()) }
        librarySongs = emptyList()
        repository.syncAllPlaylistsAndSongs().getOrThrow()

        assertThat(harness.playlists).isEmpty()
        assertThat(harness.appPlaylists).isEmpty()
        assertThat(harness.librarySongIds()).isEmpty()
    }

    @Test
    fun `syncing an unchanged playlist leaves it alone`() = runBlocking {
        val repository = harness.repository()
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        val synced = harness.appPlaylists.getValue("jellyfin_playlist:p1")

        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.appPlaylists.getValue("jellyfin_playlist:p1")).isEqualTo(synced)

        playlistSongs = { items(listOf(song("s2"), song("s1"))) }
        repository.syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(harness.appPlaylists.getValue("jellyfin_playlist:p1").songIds).isNotEqualTo(synced.songIds)
    }

    @Test
    fun `a playlist keeps its song when a later one brings a song whose id hashes alike`() = runBlocking {
        // "Aa" and "BB" have the same hash code.
        var songOfP1 = "BB"
        librarySongs = emptyList()
        playlists = { items(listOf(playlist("p1"), playlist("p2"))) }
        playlistSongs = { request -> items(listOf(song(if ("/p1/" in request.url.encodedPath) songOfP1 else "Aa"))) }
        fun songIdOf(playlistId: String) =
            harness.appPlaylists.getValue("jellyfin_playlist:$playlistId").songIds.single()

        harness.repository().syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(songIdOf("p1")).isEqualTo("-12000000002112")
        assertThat(songIdOf("p2")).isEqualTo(separateJellyfinSongId("Aa").toString())

        // The ids don't depend on which of the two is still there.
        songOfP1 = "s1"
        harness.repository().syncAllPlaylistsAndSongs().getOrThrow()
        assertThat(songIdOf("p2")).isEqualTo(separateJellyfinSongId("Aa").toString())
    }

    private companion object {
        const val PAGE_SIZE = 500
    }
}
