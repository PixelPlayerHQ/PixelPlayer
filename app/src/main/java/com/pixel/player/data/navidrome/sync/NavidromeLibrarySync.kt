package com.pixel.player.data.navidrome.sync

import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.stream.CloudArtistCredit
import com.pixel.player.data.stream.cloudArtistCreditOf
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.security.MessageDigest

/** The server returned no songs although the cached library has some and the server reports songs. */
internal class NavidromeEmptyCatalogException : Exception("The server returned no songs; the library was kept")

/**
 * The library half of a sync: the change check, then (when needed) a complete catalog pass that
 * replaces the cached library songs in one transaction. A failed pass keeps the previous library
 * and marks it incomplete, which stops the unified library from deleting songs until a pass succeeds.
 *
 * So does a pass during which the server may have scanned its files, since a scan hides songs for a
 * while: the cached library then only gains songs, and keeps the ones the pass didn't list. A few
 * servers report a scan forever; once such a server has listed the same songs for [STUCK_SCAN_MS],
 * its catalog counts as complete anyway.
 */
internal class NavidromeLibrarySync(
    private val accountId: String,
    private val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val stateStore: NavidromeSyncStateStore,
    private val songCacheLock: NavidromeSongCacheLock,
    private val fetcher: NavidromeCatalogFetcher = NavidromeCatalogFetcher(api),
    private val clock: () -> Long = System::currentTimeMillis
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
        val scanBefore = api.getScanStatus()
        val fingerprint =
            readNavidromeLibraryFingerprint(api, capabilities, folderIds, scanBefore.getOrNull(), state.libraryFingerprint)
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

        val now = clock()
        val listedSongs = catalogDigest(catalog.songs.map { it.id })
        val scanningSince = when {
            !mayHaveScannedBetween(scanBefore, api.getScanStatus()) -> 0L
            state.scanningSince > 0L && state.songsListedWhileScanning == listedSongs -> state.scanningSince
            else -> now
        }
        val complete = scanningSince == 0L || now - scanningSince >= STUCK_SCAN_MS
        val entities = dao.cacheRows(accountId, NavidromeRepository.LIBRARY_PLAYLIST_ID, catalog.songs, now)
        val artistCredits = catalog.songs.mapNotNull { song ->
            cloudArtistCreditOf(
                artist = song.artist,
                albumArtist = song.albumArtist,
                artists = song.artists.map { it.name },
                albumArtists = song.albumArtists.map { it.name }
            )?.let { song.id to it }
        }.toMap()
        songCacheLock.write(serverKey) {
            songCacheLock.markSongsChanged(serverKey)
            // Until the new rows are described below, nothing may be deleted because of them.
            stateStore.update(serverKey) { it.copy(catalogComplete = false) }
            val cachedCredits: Map<String, CloudArtistCredit>
            val cachedCovers: Map<String, String>
            if (complete) {
                dao.replaceLibrarySongs(accountId, entities)
                cachedCredits = emptyMap()
                cachedCovers = emptyMap()
            } else {
                dao.insertSongs(entities)
                cachedCredits = stateStore.readArtistCredits(serverKey) - catalog.songs.mapTo(HashSet()) { it.id }
                cachedCovers = stateStore.readAlbumCoverArt(serverKey)
            }
            // Under the same revision bump as the rows they describe.
            stateStore.writeArtistCredits(serverKey, cachedCredits + artistCredits)
            val songCount = if (complete) entities.size else dao.getLibrarySongCountOnce(accountId)
            stateStore.update(serverKey) {
                it.copy(
                    libraryFingerprint = fingerprint,
                    catalogComplete = complete,
                    scanningSince = scanningSince,
                    songsListedWhileScanning = listedSongs.takeIf { scanningSince > 0L },
                    librarySongCount = songCount
                )
            }
            catalog.albumCoverArt?.let { stateStore.writeAlbumCoverArt(serverKey, cachedCovers + it) }
        }
        Timber.i("$TAG: Committed ${entities.size} library songs, complete=$complete")
        return Outcome.Committed(entities.size)
    }

    private fun catalogDigest(songIds: List<String>): String = MessageDigest.getInstance("SHA-256").run {
        songIds.sorted().forEach { id ->
            update(id.toByteArray(Charsets.UTF_8))
            update(0)
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    internal companion object {
        private const val TAG = "NavidromeLibrarySync"
        const val STUCK_SCAN_MS = 24 * 60 * 60 * 1000L
    }
}
