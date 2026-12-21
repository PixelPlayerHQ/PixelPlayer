package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAlbum
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicAlbumListType
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLibrarySyncStrategy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicInteger

/** Every song of the synced music folders, read in one catalog pass. */
internal class NavidromeCatalog(
    val songs: List<NavidromeSong>,
    /** Album id to the album's own `coverArt`; null when the album list couldn't be read. */
    val albumCoverArt: Map<String, String>?
)

internal sealed interface NavidromeCatalogProgress {
    data class Songs(val fetched: Int, val expected: Long?) : NavidromeCatalogProgress
    data class Albums(val done: Int, val total: Int) : NavidromeCatalogProgress
}

/**
 * Reads a server's whole catalog, all or nothing: any failed page or album throws, so a caller
 * never commits a partial library.
 *
 * - [SubsonicLibrarySyncStrategy.SearchAll]: pages `search3` with the server's "everything" query,
 *   [parallelPages] pages at a time, de-duplicating by song id. A first page that comes back empty is
 *   retried with the fallback query, then the folder is read with the album walk instead (which is a
 *   single request for a folder that really is empty). When the server's paging order isn't stable
 *   (gonic) and fewer songs came back than the server reports, the album walk replaces the result.
 * - [SubsonicLibrarySyncStrategy.AlbumWalk] (Subsonic, Airsonic): `getAlbumList2` pages, then
 *   `getAlbum` per album, [albumParallelism] at a time.
 */
internal class NavidromeCatalogFetcher(
    private val api: NavidromeApiService,
    private val pageSize: Int = PAGE_SIZE,
    private val parallelPages: Int = PARALLEL_PAGES,
    private val albumParallelism: Int = ALBUM_PARALLELISM
) {

    /**
     * @param folderIds Music folders to read; `null` means the whole library.
     * @param expectedSongCount The server's song total for [folderIds], when known.
     */
    suspend fun fetch(
        strategy: SubsonicLibrarySyncStrategy,
        folderIds: List<String?>,
        expectedSongCount: Long?,
        onProgress: (NavidromeCatalogProgress) -> Unit = {}
    ): NavidromeCatalog = when (strategy) {
        SubsonicLibrarySyncStrategy.AlbumWalk -> albumWalk(folderIds, onProgress)
        is SubsonicLibrarySyncStrategy.SearchAll -> searchAll(strategy, folderIds, expectedSongCount, onProgress)
    }

    private suspend fun searchAll(
        strategy: SubsonicLibrarySyncStrategy.SearchAll,
        folderIds: List<String?>,
        expectedSongCount: Long?,
        onProgress: (NavidromeCatalogProgress) -> Unit
    ): NavidromeCatalog {
        val songs = LinkedHashMap<String, NavidromeSong>()
        for (folderId in folderIds) {
            if (!searchFolder(strategy, folderId, songs, expectedSongCount, onProgress)) {
                Timber.i("$TAG: search3 lists nothing for folder ${folderId ?: "all"}; walking its albums")
                walkFolder(folderId, onProgress).songs.forEach { songs.putIfAbsent(it.id, it) }
            }
        }
        if (!strategy.stableOrder && expectedSongCount != null && songs.size < expectedSongCount) {
            Timber.w("$TAG: search3 paging found ${songs.size} of $expectedSongCount songs; walking albums")
            return albumWalk(folderIds, onProgress)
        }
        return NavidromeCatalog(songs.values.toList(), albumCoverArtOrNull(folderIds))
    }

    /**
     * Pages one folder into [sink]. Returns false when the server lists nothing for it, or ignores
     * the offset (a full window brings no new song), so the caller walks its albums instead.
     */
    private suspend fun searchFolder(
        strategy: SubsonicLibrarySyncStrategy.SearchAll,
        folderId: String?,
        sink: LinkedHashMap<String, NavidromeSong>,
        expectedSongCount: Long?,
        onProgress: (NavidromeCatalogProgress) -> Unit
    ): Boolean {
        var query = strategy.query.value
        var first = searchPage(query, 0, pageSize, folderId)
        if (first.isEmpty()) {
            query = strategy.fallbackQuery?.value ?: return false
            first = searchPage(query, 0, pageSize, folderId)
            if (first.isEmpty()) return false
        }
        first.forEach { sink.putIfAbsent(it.id, it) }
        onProgress(NavidromeCatalogProgress.Songs(sink.size, expectedSongCount))

        // A short first page is either the whole folder or a server that caps the page size.
        var step = pageSize
        if (first.size < pageSize) {
            val probe = searchPage(query, first.size, pageSize, folderId)
            if (probe.isEmpty()) return true
            probe.forEach { sink.putIfAbsent(it.id, it) }
            step = first.size
            if (probe.size < step) return true
        }

        var offset = if (step == pageSize) pageSize else step * 2
        while (true) {
            val offsets = List(parallelPages) { offset + it * step }
            val pages = coroutineScope {
                offsets.map { pageOffset -> async { searchPage(query, pageOffset, step, folderId) } }.awaitAll()
            }
            val before = sink.size
            var reachedEnd = false
            for (page in pages) {
                page.forEach { sink.putIfAbsent(it.id, it) }
                if (page.size < step) {
                    reachedEnd = true
                    break
                }
            }
            onProgress(NavidromeCatalogProgress.Songs(sink.size, expectedSongCount))
            if (reachedEnd) return true
            if (sink.size == before) {
                Timber.w("$TAG: search3 returns the same songs at every offset")
                return false
            }
            offset += parallelPages * step
        }
    }

    private suspend fun searchPage(query: String, offset: Int, count: Int, folderId: String?): List<NavidromeSong> =
        api.search3Songs(query = query, songCount = count, songOffset = offset, musicFolderId = folderId).getOrThrow()

    private suspend fun albumWalk(
        folderIds: List<String?>,
        onProgress: (NavidromeCatalogProgress) -> Unit
    ): NavidromeCatalog {
        val songs = LinkedHashMap<String, NavidromeSong>()
        val covers = HashMap<String, String>()
        for (folderId in folderIds) {
            val walked = walkFolder(folderId, onProgress)
            walked.songs.forEach { songs.putIfAbsent(it.id, it) }
            walked.albumCoverArt?.let(covers::putAll)
        }
        return NavidromeCatalog(songs.values.toList(), covers)
    }

    private suspend fun walkFolder(
        folderId: String?,
        onProgress: (NavidromeCatalogProgress) -> Unit
    ): NavidromeCatalog {
        val albums = fetchAlbumList(folderId)
        val songsByAlbum = arrayOfNulls<List<NavidromeSong>>(albums.size)
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        coroutineScope {
            repeat(albumParallelism.coerceAtMost(albums.size)) {
                launch {
                    while (true) {
                        val index = next.getAndIncrement()
                        if (index >= albums.size) break
                        val album = albums[index]
                        songsByAlbum[index] = NavidromeResponseParser.parseSongs(api.getAlbum(album.id).getOrThrow())
                        onProgress(NavidromeCatalogProgress.Albums(done.incrementAndGet(), albums.size))
                    }
                }
            }
        }
        return NavidromeCatalog(
            songs = songsByAlbum.flatMap { it.orEmpty() },
            albumCoverArt = albums.coverArtById()
        )
    }

    /** Every album of [folderId], by name; a failed page fails the whole list. */
    private suspend fun fetchAlbumList(folderId: String?): List<NavidromeAlbum> {
        val albums = LinkedHashMap<String, NavidromeAlbum>()
        var offset = 0
        while (true) {
            val page = api.getAlbumList2(
                type = SubsonicAlbumListType.ALPHABETICAL_BY_NAME,
                size = ALBUM_PAGE_SIZE,
                offset = offset,
                musicFolderId = folderId
            ).getOrThrow()
            page.forEach { album -> if (album.id.isNotBlank()) albums.putIfAbsent(album.id, album) }
            if (page.size < ALBUM_PAGE_SIZE) break
            offset += page.size
        }
        return albums.values.toList()
    }

    /** The album covers, for album artwork. Only cosmetic, so failure keeps the previous map. */
    private suspend fun albumCoverArtOrNull(folderIds: List<String?>): Map<String, String>? = try {
        buildMap { folderIds.forEach { putAll(fetchAlbumList(it).coverArtById()) } }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Timber.w(e, "$TAG: Could not read album covers")
        null
    }

    private fun List<NavidromeAlbum>.coverArtById(): Map<String, String> =
        mapNotNull { album -> album.coverArt?.takeIf { it.isNotBlank() }?.let { album.id to it } }.toMap()

    companion object {
        private const val TAG = "NavidromeCatalog"
        const val PAGE_SIZE = 500
        const val PARALLEL_PAGES = 3
        const val ALBUM_PARALLELISM = 5

        /** `getAlbumList2` returns at most 500 albums per call. */
        private const val ALBUM_PAGE_SIZE = 500
    }
}
