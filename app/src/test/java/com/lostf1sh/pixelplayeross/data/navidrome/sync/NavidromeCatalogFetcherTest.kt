package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAlbum
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLibrarySyncStrategy
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicSearchAllQuery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.jupiter.api.Test

class NavidromeCatalogFetcherTest {

    private val api: NavidromeApiService = mockk()

    private val navidromeStrategy = SubsonicLibrarySyncStrategy.SearchAll(
        query = SubsonicSearchAllQuery.QUOTED,
        fallbackQuery = SubsonicSearchAllQuery.EMPTY
    )

    private fun song(id: String, albumId: String = "al-1") =
        NavidromeSong(id = id, title = "Title $id", artist = "Artist", album = "Album", albumId = albumId, duration = 1_000L)

    private fun songJson(id: String) = JSONObject().put("id", id).put("title", "Title $id").put("albumId", "al-1")

    /** Answers `search3` for [query] with offset/count slices of [library]. */
    private fun serveSearch(query: String, library: List<NavidromeSong>) {
        coEvery { api.search3Songs(query, any(), any(), any()) } answers {
            val count = secondArg<Int>()
            val offset = thirdArg<Int>()
            Result.success(library.drop(offset).take(count))
        }
    }

    private fun serveAlbums(vararg albums: NavidromeAlbum) {
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } answers {
            val offset = thirdArg<Int>()
            Result.success(albums.toList().drop(offset))
        }
    }

    @Test
    fun `search3 pages the whole library in parallel windows and keeps the album covers`() = runTest {
        val library = (1..7).map { song("s$it") }
        serveSearch(SubsonicSearchAllQuery.QUOTED.value, library)
        serveAlbums(NavidromeAlbum(id = "al-1", name = "Album", artist = "Artist", coverArt = "al-1_cover"))

        val catalog = NavidromeCatalogFetcher(api, pageSize = 2, parallelPages = 2)
            .fetch(navidromeStrategy, listOf(null), expectedSongCount = 7)

        assertThat(catalog.songs.map { it.id }).containsExactly("s1", "s2", "s3", "s4", "s5", "s6", "s7").inOrder()
        assertThat(catalog.albumCoverArt).containsExactly("al-1", "al-1_cover")
        coVerify(exactly = 0) { api.getAlbum(any()) }
    }

    @Test
    fun `unstable paging is de-duplicated by song id`() = runTest {
        // gonic has no ORDER BY: the second page repeats a song from the first.
        coEvery { api.search3Songs(SubsonicSearchAllQuery.QUOTED.value, 2, 0, null) } returns
            Result.success(listOf(song("a"), song("b")))
        coEvery { api.search3Songs(SubsonicSearchAllQuery.QUOTED.value, 2, 2, null) } returns
            Result.success(listOf(song("b"), song("c")))
        coEvery { api.search3Songs(SubsonicSearchAllQuery.QUOTED.value, 2, 4, null) } returns
            Result.success(listOf(song("d")))
        serveAlbums()
        val gonic = SubsonicLibrarySyncStrategy.SearchAll(SubsonicSearchAllQuery.QUOTED, null, stableOrder = false)

        val catalog = NavidromeCatalogFetcher(api, pageSize = 2, parallelPages = 2)
            .fetch(gonic, listOf(null), expectedSongCount = 4)

        assertThat(catalog.songs.map { it.id }).containsExactly("a", "b", "c", "d")
    }

    @Test
    fun `an empty first page is retried with the fallback query`() = runTest {
        serveSearch(SubsonicSearchAllQuery.QUOTED.value, emptyList())
        serveSearch(SubsonicSearchAllQuery.EMPTY.value, listOf(song("s1"), song("s2")))
        serveAlbums()

        val catalog = NavidromeCatalogFetcher(api, pageSize = 5).fetch(navidromeStrategy, listOf(null), null)

        assertThat(catalog.songs.map { it.id }).containsExactly("s1", "s2")
        coVerify(exactly = 0) { api.getAlbum(any()) }
    }

    @Test
    fun `a folder search can't list is read with the album walk`() = runTest {
        serveSearch(SubsonicSearchAllQuery.QUOTED.value, emptyList())
        serveSearch(SubsonicSearchAllQuery.EMPTY.value, emptyList())
        serveAlbums(NavidromeAlbum(id = "al-1", name = "Album", artist = "Artist"))
        coEvery { api.getAlbum("al-1") } returns Result.success(listOf(songJson("w1"), songJson("w2")))

        val catalog = NavidromeCatalogFetcher(api, pageSize = 5).fetch(navidromeStrategy, listOf(null), null)

        assertThat(catalog.songs.map { it.id }).containsExactly("w1", "w2")
    }

    @Test
    fun `unstable paging that misses songs falls back to the album walk`() = runTest {
        serveSearch(SubsonicSearchAllQuery.QUOTED.value, listOf(song("a")))
        serveAlbums(NavidromeAlbum(id = "al-1", name = "Album", artist = "Artist"))
        coEvery { api.getAlbum("al-1") } returns Result.success(listOf(songJson("a"), songJson("b")))
        val gonic = SubsonicLibrarySyncStrategy.SearchAll(SubsonicSearchAllQuery.QUOTED, null, stableOrder = false)

        val catalog = NavidromeCatalogFetcher(api, pageSize = 5).fetch(gonic, listOf(null), expectedSongCount = 2)

        assertThat(catalog.songs.map { it.id }).containsExactly("a", "b")
    }

    @Test
    fun `legacy servers walk every album of every selected folder`() = runTest {
        coEvery { api.getAlbumList2(any(), any(), any(), "f1", any(), any(), any()) } returns
            Result.success(listOf(NavidromeAlbum(id = "al-1", name = "One", artist = "A", coverArt = "c1")))
        coEvery { api.getAlbumList2(any(), any(), any(), "f2", any(), any(), any()) } returns
            Result.success(listOf(NavidromeAlbum(id = "al-2", name = "Two", artist = "A", coverArt = "c2")))
        coEvery { api.getAlbum("al-1") } returns Result.success(listOf(songJson("x1")))
        coEvery { api.getAlbum("al-2") } returns Result.success(listOf(songJson("x2")))

        val catalog = NavidromeCatalogFetcher(api).fetch(SubsonicLibrarySyncStrategy.AlbumWalk, listOf("f1", "f2"), null)

        assertThat(catalog.songs.map { it.id }).containsExactly("x1", "x2").inOrder()
        assertThat(catalog.albumCoverArt).containsExactly("al-1", "c1", "al-2", "c2")
        coVerify(exactly = 0) { api.search3Songs(any(), any(), any(), any()) }
    }

    @Test
    fun `a failed page fails the whole pass`() = runTest {
        coEvery { api.search3Songs(any(), any(), 0, any()) } returns Result.success(listOf(song("a"), song("b")))
        coEvery { api.search3Songs(any(), any(), 2, any()) } returns Result.failure(HttpStatusException(503))
        coEvery { api.search3Songs(any(), any(), 4, any()) } returns Result.success(emptyList())

        val error = runCatching {
            NavidromeCatalogFetcher(api, pageSize = 2, parallelPages = 2).fetch(navidromeStrategy, listOf(null), null)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(HttpStatusException::class.java)
    }
}
