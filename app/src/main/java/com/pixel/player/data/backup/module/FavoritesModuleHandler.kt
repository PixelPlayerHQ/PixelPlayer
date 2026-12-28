package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One backed-up favorite. [metadata] lets restore match a local song on another device, where the
 * MediaStore [songId] means nothing (see [BackupSongResolver]). Cloud songs and backups made before
 * metadata was added don't have it.
 */
private data class FavoriteBackupEntry(
    @SerializedName(value = "songId", alternate = ["song_id"])
    val songId: Long,
    @SerializedName(value = "isFavorite", alternate = ["is_favorite"])
    val isFavorite: Boolean? = null,
    @SerializedName(value = "timestamp", alternate = ["addedAt", "added_at"])
    val timestamp: Long? = null,
    /** Null in backups from before the Liked list had an order of the user's own. */
    @SerializedName("customPosition")
    val customPosition: Int? = null,
    @SerializedName("metadata")
    val metadata: BackupSongMetadata? = null
) {
    /** @param current the row [songId] has now, whose place stays when the backup knows none. */
    fun toEntity(songId: Long, current: FavoritesEntity?) = FavoritesEntity(
        songId = songId,
        isFavorite = isFavorite ?: true,
        timestamp = timestamp ?: System.currentTimeMillis(),
        customPosition = customPosition ?: current?.customPosition ?: 0
    )
}

@Singleton
class FavoritesModuleHandler @Inject constructor(
    private val favoritesDao: FavoritesDao,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.FAVORITES

    // An old backup's bare id must at least name a song that is here to be kept as a favorite.
    private val rows = SongRowRestorer(
        section, FavoriteBackupEntry::class.java, pendingStore, gson,
        songIdOf = { it.songId.toString() },
        findSong = BackupSongResolver.Matcher::matchInLibrary
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val favorites = favoritesDao.getAllFavoritesOnce().filter { it.isFavorite }
        val metadata = songResolver.metadataFor(favorites.map { it.songId.toString() })
        gson.toJson(
            favorites.map { favorite ->
                FavoriteBackupEntry(
                    songId = favorite.songId,
                    isFavorite = favorite.isFavorite,
                    timestamp = favorite.timestamp,
                    customPosition = favorite.customPosition,
                    metadata = metadata[favorite.songId.toString()]
                )
            },
            out
        )
    }

    // Rollback restores this device's own rows, so its ids need no matching.
    override suspend fun snapshot(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(favoritesDao.getAllFavoritesOnce(), out)
    }

    /**
     * Local favorites are resolved against the current library, since keeping their backup id could
     * mark a different song as favorite (MediaStore ids differ between devices and get reused).
     * Those without a match wait for the library to gain their song.
     *
     * Cloud songs (Navidrome, Jellyfin; negative ids) have ids derived from the server's own ids,
     * so they are kept as-is, also before their server is signed in: they have to be there when its
     * songs arrive, or the first sync of likes would miss them. The current cloud favorites are kept
     * too: they sync with the server's stars, and dropping them would unstar them on the server.
     */
    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val type = TypeToken.getParameterized(List::class.java, FavoriteBackupEntry::class.java).type
            val entries: List<FavoriteBackupEntry> = gson.fromJson(payload, type) ?: emptyList()
            val (cloudEntries, localEntries) = entries.partition { isCloudSongId(it.songId) }
            val songs = HashMap(songMetadata)
            localEntries.forEach { entry -> entry.metadata?.let { songs[entry.songId.toString()] = it } }

            val current = favoritesDao.getAllFavoritesOnce().associateBy { it.songId }
            val restored = ArrayList<FavoritesEntity>()
            val localRows = localEntries.map { it.copy(metadata = null) }
            rows.restore(localRows.iterator(), songResolver.matcher(songs)) { matched ->
                matched.mapTo(restored) { (songId, entry) -> entry.toEntity(songId.toLong(), current[songId.toLong()]) }
            }
            // Before the library has been scanned no local song resolves; replacing then would wipe
            // the existing local favorites for no gain, so keep them instead.
            val keepsLocal = localEntries.isNotEmpty() && restored.isEmpty()
            if (keepsLocal) {
                Timber.tag(TAG).w("Favorites restore: none of ${localEntries.size} local entries resolved; keeping current ones")
                if (cloudEntries.isEmpty()) return@withContext
            }

            cloudEntries.mapTo(restored) { it.toEntity(it.songId, current[it.songId]) }
            val kept = current.values.filter { keepsLocal || isCloudSongId(it.songId) }
            favoritesDao.replaceAll((restored + kept).distinctBy { it.songId })
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        val type = TypeToken.getParameterized(List::class.java, FavoritesEntity::class.java).type
        val favorites: List<FavoritesEntity> = gson.fromJson(snapshot, type)
        favoritesDao.replaceAll(favorites)
    }

    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        rows.applyPending(waiting, songResolver) { matched ->
            val current = favoritesDao.getAllFavoritesOnce().associateBy { it.songId }
            favoritesDao.insertAll(
                matched.map { (songId, entry) -> entry.toEntity(songId.toLong(), current[songId.toLong()]) }
                    .filter { current[it.songId]?.isFavorite != true }
                    .distinctBy { it.songId }
            )
        }
    }

    private companion object {
        const val TAG = "FavoritesBackup"

        /** Navidrome and Jellyfin unified song ids are negative; MediaStore ids are positive. */
        fun isCloudSongId(songId: Long) = songId < 0
    }
}
