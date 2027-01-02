package com.pixel.player.data.backup.restore

import android.content.Context
import com.pixel.player.data.backup.format.BackupArchiver
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.module.isMediaStoreSongId
import com.pixel.player.data.database.AlbumArtThemeDao
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.isAppPlaylistSource
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistRef
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.youtube.YouTubeIds
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Takes over the database that Android's cloud backup or phone-to-phone copy brought from another
 * phone. It names local songs by ids only the other phone's MediaStore knows: the first scan here
 * would delete those songs with their likes and lyrics, or give them to whichever song has the same
 * id. So before that scan, everything that names songs is taken out into a backup that describes
 * them, and restored like any other backup: what the library doesn't have yet waits for it.
 */
@Singleton
class TransferredLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val albumArtThemeDao: AlbumArtThemeDao,
    private val offlineTrackDao: OfflineTrackDao,
    private val archiver: BackupArchiver,
    private val backupReader: BackupReader,
    private val restorePlanner: RestorePlanner,
    private val restoreExecutor: RestoreExecutor
) {
    private val mutex = Mutex()
    private var hasFailed = false

    /** Not backed up by Android, so it is missing on the first start with another phone's data. */
    private val checkedMarker: File
        get() = checkedMarkerIn(context)

    private val workDirectory: File
        get() = File(context.noBackupFilesDir, "transferred_library")

    private val archive: File
        get() = File(workDirectory, "library.pxpl")

    /**
     * Must have returned before the library is scanned. Only does something on the first start, or
     * when the process died in the middle; a failed attempt is repeated at the next start, even
     * when setup was finished meanwhile: by then only the packed library still has everything.
     */
    suspend fun takeOver() = withContext(Dispatchers.IO) {
        if (checkedMarker.exists()) return@withContext
        mutex.withLock {
            if (hasFailed || checkedMarker.exists()) return@withLock
            try {
                // Once setup is done or a backup restored, the database has this phone's own data.
                val isSetUp = userPreferencesRepository.initialSetupDoneFlow.first()
                if (!isSetUp && !archive.exists() && musicDao.getSongCountOnce() > 0) packLibrary()
                if (archive.exists()) {
                    val hasNewData = isSetUp || BackupSection.entries.any { keptMarker(it).exists() }
                    if (!hasNewData) clearLibrary()
                    restoreLibrary()
                }
                workDirectory.deleteRecursively()
                checkedMarker.createNewFile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Could not take over the library of another phone")
                hasFailed = true
            }
        }
    }

    /**
     * Leaves [sections] alone from now on, because the user restored them from a backup while the
     * packed library still waits for another attempt.
     */
    suspend fun keepRestored(sections: Set<BackupSection>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!archive.exists()) return@withLock
            try {
                sections.forEach { keptMarker(it).createNewFile() }
            } catch (e: IOException) {
                Timber.tag(TAG).e(e, "Could not note the restored sections")
            }
        }
    }

    private fun keptMarker(section: BackupSection) = File(workDirectory, "${section.key}.kept")

    private suspend fun packLibrary() {
        Timber.tag(TAG).i("Found the library of another phone, packing it")
        workDirectory.deleteRecursively()
        if (!workDirectory.mkdirs()) throw IOException("Could not create $workDirectory")
        keepUnsentServerPlaylists()
        val unfinished = File(workDirectory, "library.tmp")
        archiver.pack(unfinished, SECTIONS, scratch = File(workDirectory, "check"))
        if (!unfinished.renameTo(archive)) throw IOException("Could not move $unfinished")
    }

    /**
     * Playlists the other phone was still to create on a server. The queue that would have sent
     * them isn't transferred, so that they aren't sent twice; here they become playlists of the app.
     */
    private suspend fun keepUnsentServerPlaylists() {
        playlistPreferencesRepository.getPlaylistsOnce()
            .filter { playlist ->
                !isAppPlaylistSource(playlist.source) &&
                    (NavidromeAppPlaylistIds.parse(playlist.id) is NavidromeAppPlaylistRef.Pending ||
                        JellyfinPlaylistWriteBack.isPendingPlaylistId(playlist.id))
            }
            .forEach { playlistPreferencesRepository.rekeyPlaylist(it.id, UUID.randomUUID().toString(), "LOCAL") }
    }

    /**
     * Empties the library before [restoreLibrary]. The songs of servers go too, because their
     * accounts aren't transferred; the likes and lyrics of those stay under ids that are the same
     * once the user signs in again. Songs of YouTube Music stay: they have no account and the same
     * ids on every phone. [archive] has the rest, so a process killed in here starts over with it.
     */
    private suspend fun clearLibrary() {
        // Favorites that match nothing yet don't replace the current ones, so those go first.
        favoritesDao.replaceAll(
            favoritesDao.getAllFavoritesOnce().filterNot { isMediaStoreSongId(it.songId.toString()) }
        )
        musicDao.deleteLocalLyricsLookups()
        musicDao.hideSongsKeepingUserData(musicDao.getAllSongIds().filterNot { YouTubeIds.isSongId(it) })
        musicDao.deleteAllRemovedSongs()
        musicDao.deleteHiddenArtistsOfLocalSongs()
        albumArtThemeDao.deleteLocalArtworkThemes()
        // The downloaded files themselves are never transferred.
        offlineTrackDao.deleteAll()
        // Their account brings them back, like after restoring a backup on another phone.
        playlistPreferencesRepository.getPlaylistRowsOnce()
            .filterNot { isAppPlaylistSource(it.source) }
            .forEach { playlistPreferencesRepository.deletePlaylist(it.id) }
    }

    private suspend fun restoreLibrary() {
        val backup = backupReader.unpack(archive, File(workDirectory, "unpacked"))
        val plan = restorePlanner.buildRestorePlan(backup, backupUri = archive.path)
        val sections = plan.selectedModules.filterNotTo(HashSet()) { keptMarker(it).exists() }
        if (sections.isEmpty()) return
        val result = restoreExecutor.execute(backup, plan.copy(selectedModules = sections)) { }
        if (result !is RestoreResult.Success) throw IOException("Restoring the packed library failed: $result")
        Timber.tag(TAG).i("Library of another phone is waiting for the first scan")
    }

    companion object {
        private const val TAG = "TransferredLibrary"

        /** Whether [takeOver] still has to look, without building the backup classes. Reads the disk. */
        fun isUnchecked(context: Context): Boolean = !checkedMarkerIn(context).exists()

        private fun checkedMarkerIn(context: Context) = File(context.noBackupFilesDir, "library_origin_checked")

        /** The sections kept in the database that name songs or artists. */
        private val SECTIONS = setOf(
            BackupSection.PLAYLISTS,
            BackupSection.FAVORITES,
            BackupSection.LYRICS,
            BackupSection.TRANSITIONS,
            BackupSection.ENGAGEMENT_STATS,
            BackupSection.PLAYBACK_HISTORY,
            BackupSection.ARTIST_IMAGES,
            BackupSection.AUDIO_BOOKMARKS,
            BackupSection.HIDDEN_SONGS
        )
    }
}
