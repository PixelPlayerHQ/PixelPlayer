package com.lostf1sh.pixelplayeross.data.navidrome

import androidx.room.withTransaction
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.OfflineTrackDao
import com.lostf1sh.pixelplayeross.data.database.PixelPlayerDatabase
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The database half of moving the single-server data to the account list, run once before any
 * Navidrome code reads or writes the database ([NavidromeAccountStore] does the credential half).
 *
 * For the migrated account it
 * - gives it the cached rows and remembered ids the v7 -> v8 Room migration left without an account;
 * - rewrites its library songs, albums and downloads from `navidrome://<id>` and
 *   `navidrome_cover://<id>` to the URIs with its account, keeping their unified ids;
 * - moves the music folder selection from the app settings into the account.
 * With no saved account, the leftover rows are dropped.
 */
@Singleton
class NavidromeLegacyDataMigration @Inject constructor(
    private val store: NavidromeAccountStore,
    private val database: PixelPlayerDatabase,
    private val navidromeDao: NavidromeDao,
    private val musicDao: MusicDao,
    private val offlineTrackDao: OfflineTrackDao,
    private val userPreferencesRepository: UserPreferencesRepository
) {
    private val mutex = Mutex()

    @Volatile
    private var done = false

    suspend fun ensureDone() {
        if (done) return
        mutex.withLock {
            if (done) return
            val pending = store.pendingLegacyDataMigration
            if (pending != null) migrate(pending.ifEmpty { null })
            done = true
        }
    }

    private suspend fun migrate(accountId: String?) {
        database.withTransaction {
            navidromeDao.adoptUnassignedRows(accountId)
            if (accountId != null) rewriteUris(accountId)
        }
        if (accountId != null) {
            val folders = userPreferencesRepository.navidromeSelectedMusicFolderIdsFlow.first()
            if (folders.isNotEmpty()) store.update(accountId) { it.copy(musicFolderIds = folders) }
        }
        userPreferencesRepository.clearNavidromeSelectedMusicFolderIds()
        store.markLegacyDataMigrated()
        Timber.i("NavidromeAccounts: single-server data moved to its account")
    }

    private suspend fun rewriteUris(accountId: String) {
        musicDao.getAllNavidromeSongUris().forEach { song ->
            val newContentUri = canonicalSongUri(song.contentUriString, accountId)
            val newArtUri = song.albumArtUriString?.let { canonicalCoverUri(it, accountId) }
            if (newContentUri != song.contentUriString || newArtUri != song.albumArtUriString) {
                musicDao.updateSongUris(song.id, newContentUri, newArtUri)
            }
        }
        musicDao.getNavidromeAlbumArtUris().forEach { album ->
            val newArtUri = canonicalCoverUri(album.albumArtUriString, accountId)
            if (newArtUri != album.albumArtUriString) musicDao.updateAlbumArtUri(album.id, newArtUri)
        }
        offlineTrackDao.getNavidromeSourceUris().forEach { sourceUri ->
            val newUri = canonicalSongUri(sourceUri, accountId)
            if (newUri != sourceUri) offlineTrackDao.updateSourceUri(sourceUri, newUri)
        }
    }

    internal companion object {
        /** [uri] with legacy song URIs given [accountId]; other URIs unchanged. */
        fun canonicalSongUri(uri: String, accountId: String): String {
            val ref = NavidromeSongUri.parse(uri) ?: return uri
            return if (ref.accountId == null) NavidromeSongUri.build(accountId, ref.songId) else uri
        }

        /** [uri] with legacy cover URIs given [accountId], keeping a `?size=`; other URIs unchanged. */
        fun canonicalCoverUri(uri: String, accountId: String): String {
            val ref = NavidromeCoverUri.parse(uri) ?: return uri
            if (ref.accountId != null) return uri
            val query = uri.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
            return NavidromeCoverUri.build(accountId, ref.coverArtId) + query
        }
    }
}
