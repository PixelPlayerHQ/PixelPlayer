package com.lostf1sh.pixelplayeross.data.backup.module

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.FavoritesEntity
import com.lostf1sh.pixelplayeross.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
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
    @SerializedName("metadata")
    val metadata: BackupSongMetadata? = null
) {
    fun toEntity(songId: Long) = FavoritesEntity(
        songId = songId,
        isFavorite = isFavorite ?: true,
        timestamp = timestamp ?: System.currentTimeMillis()
    )
}

@Singleton
class FavoritesModuleHandler @Inject constructor(
    private val favoritesDao: FavoritesDao,
    private val songResolver: BackupSongResolver,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.FAVORITES

    override suspend fun export(): String = withContext(Dispatchers.IO) {
        val favorites = favoritesDao.getAllFavoritesOnce()
        val metadata = songResolver.metadataFor(favorites.map { it.songId.toString() })
        gson.toJson(
            favorites.map { favorite ->
                FavoriteBackupEntry(
                    songId = favorite.songId,
                    isFavorite = favorite.isFavorite,
                    timestamp = favorite.timestamp,
                    metadata = metadata[favorite.songId.toString()]
                )
            }
        )
    }

    override suspend fun countEntries(): Int = withContext(Dispatchers.IO) {
        favoritesDao.getAllFavoritesOnce().size
    }

    override suspend fun snapshot(): String = export()

    /**
     * Local favorites are resolved against the current library: unresolved entries are dropped,
     * since keeping their backup id could mark a different song as favorite (MediaStore ids differ
     * between devices and get reused). Legacy entries without metadata only resolve when the id
     * still exists locally.
     *
     * Cloud songs (Navidrome, Jellyfin; negative ids) have ids derived from the server's own ids,
     * so they are kept as-is when the song is in the library. The current cloud favorites are kept
     * too: they sync with the server's stars, and dropping them would unstar them on the server.
     */
    override suspend fun restore(payload: String) = withContext(Dispatchers.IO) {
        val type = TypeToken.getParameterized(List::class.java, FavoriteBackupEntry::class.java).type
        val entries: List<FavoriteBackupEntry> = gson.fromJson(payload, type) ?: emptyList()
        val (cloudEntries, localEntries) = entries.partition { isCloudSongId(it.songId) }

        val library = songResolver.library()
        val restoredLocal = localEntries.mapNotNull { entry ->
            library.resolve(entry.songId.toString(), entry.metadata)?.toLongOrNull()?.let(entry::toEntity)
        }
        val presentCloudIds = songResolver.songsFor(cloudEntries.map { it.songId.toString() }).keys
        val restoredCloud = cloudEntries
            .filter { it.songId.toString() in presentCloudIds }
            .map { it.toEntity(it.songId) }
        val restored = restoredLocal + restoredCloud

        // Restoring before the library has been scanned resolves nothing; replacing then would
        // wipe the existing favorites for no gain, so keep them instead.
        if (entries.isNotEmpty() && restored.isEmpty()) {
            Timber.tag(TAG).w("Favorites restore: none of ${entries.size} entries resolved; keeping current favorites")
            return@withContext
        }
        val dropped = entries.size - restored.size
        if (dropped > 0) {
            Timber.tag(TAG).w("Favorites restore: ${restored.size}/${entries.size} resolved, $dropped dropped")
        }

        val currentCloud = favoritesDao.getAllFavoritesOnce().filter { isCloudSongId(it.songId) }
        favoritesDao.replaceAll((restored + currentCloud).distinctBy { it.songId })
    }

    override suspend fun rollback(snapshot: String) = restore(snapshot)

    private companion object {
        const val TAG = "FavoritesBackup"

        /** Navidrome and Jellyfin unified song ids are negative; MediaStore ids are positive. */
        fun isCloudSongId(songId: Long) = songId < 0
    }
}
