package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.toEntity
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.stream.cloudArtistCreditOf
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** The server returned no songs although the cached library has some and the server reports songs. */
internal class NavidromeEmptyCatalogException : Exception("The server returned no songs; the library was kept")

/**
 * The library half of a sync: the change check, then (when needed) a complete catalog pass that
 * replaces the cached library songs in one transaction. A failed pass keeps the previous library
 * and marks it incomplete, which stops the unified library from deleting songs until a pass succeeds.
 */
internal class NavidromeLibrarySync(
    private val accountId: String,
    private val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val stateStore: NavidromeSyncStateStore,
    private val songCacheLock: NavidromeSongCacheLock,
    private val fetcher: NavidromeCatalogFetcher = NavidromeCatalogFetcher(api)
) {

    sealed interface Outcome {
        val songCount: Int

        /** The server reports the library unchanged since the cached, complete pass. */
        data class Unchanged(override val songCount: Int) : Outcome

        data class Committed(override val songCount: Int) : Outcome
    }

    /**
     * @param folderIds Music folders to sync, `listOf(null)` for the whole library.
     * @param force Run the catalog pass even when the change check says nothing changed.
     * @param onCatalogPass Called once before a catalog pass starts (which can take minutes).
     */
    suspend fun sync(
        serverKey: String,
        folderIds: List<String?>,
        force: Boolean,
        onCatalogPass: () -> Unit = {},
        onProgress: (NavidromeCatalogProgress) -> Unit = {}
    ): Outcome {
        val capabilities = api.serverCapabilities().getOrThrow()
        val state = stateStore.read(serverKey)
        val fingerprint = readNavidromeLibraryFingerprint(api, capabilities, folderIds, state.libraryFingerprint)
        val cachedSongCount = dao.getLibrarySongCountOnce(accountId)
        // A cache from before artist lists were recorded needs one pass to record them.
        if (!force && stateStore.hasArtistCredits(serverKey) &&
            isNavidromeLibraryUnchanged(state, fingerprint, cachedSongCount)
        ) {
            Timber.d("$TAG: Library unchanged since the last catalog pass")
            return Outcome.Unchanged(cachedSongCount)
        }

        onCatalogPass()
        val catalog = try {
            val catalog = fetcher.fetch(
                strategy = capabilities.librarySync,
                folderIds = folderIds,
                // The server's count covers every folder, so it only describes an unfiltered pass.
                expectedSongCount = fingerprint.songCount.takeIf { folderIds == listOf(null) },
                onProgress = onProgress
            )
            if (catalog.songs.isEmpty() && cachedSongCount > 0 && fingerprint.songCount != 0L) {
                throw NavidromeEmptyCatalogException()
            }
            catalog
        } catch (e: Exception) {
            if (e !is CancellationException && songCacheLock.isCurrentAccount(serverKey)) {
                stateStore.update(serverKey) { it.copy(catalogComplete = false) }
            }
            throw e
        }

        val now = System.currentTimeMillis()
        val entities = catalog.songs.map { it.toEntity(accountId, NavidromeRepository.LIBRARY_PLAYLIST_ID, now) }
        val artistCredits = catalog.songs.mapNotNull { song ->
            cloudArtistCreditOf(
                artist = song.artist,
                albumArtist = song.albumArtist,
                artists = song.artists.map { it.name },
                albumArtists = song.albumArtists.map { it.name }
            )?.let { song.id to it }
        }.toMap()
        songCacheLock.write(serverKey) {
            dao.replaceLibrarySongs(accountId, entities)
            // Under the same revision bump as the rows they describe.
            stateStore.writeArtistCredits(serverKey, artistCredits)
        }
        if (songCacheLock.isCurrentAccount(serverKey)) {
            stateStore.update(serverKey) {
                it.copy(libraryFingerprint = fingerprint, catalogComplete = true, librarySongCount = entities.size)
            }
            catalog.albumCoverArt?.let { stateStore.writeAlbumCoverArt(serverKey, it) }
        }
        Timber.i("$TAG: Committed ${entities.size} library songs")
        return Outcome.Committed(entities.size)
    }

    private companion object {
        const val TAG = "NavidromeLibrarySync"
    }
}
