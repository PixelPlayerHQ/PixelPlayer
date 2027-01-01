package com.pixel.player.data.media

import androidx.media3.common.MediaItem
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.service.player.isCanonicalCloudPlaybackUri
import com.pixel.player.data.service.player.selectCanonicalCloudPlaybackUri
import com.pixel.player.utils.MediaItemBuilder
import javax.inject.Inject
import javax.inject.Singleton

/** Finds the file on this device that a queue item plays from. */
@Singleton
class PlaybackFileResolver @Inject constructor(
    private val offlineRepository: dagger.Lazy<CloudOfflineRepository>,
) {
    /**
     * Path of that file, or null for a stream. The path a server song carries names a file on the
     * server, so for those only a finished download counts.
     */
    suspend fun pathOf(mediaItem: MediaItem): String? {
        val cloudUri = mediaItem.cloudUri() ?: return mediaItem.filePath()
        return offlineRepository.get().resolveLocalUri(cloudUri)?.path
    }
}

/** The `navidrome://`, `jellyfin://` or `youtube://` URI of a cloud song; null for any other item. */
internal fun MediaItem.cloudUri(): String? = selectCanonicalCloudPlaybackUri(
    playerUri = localConfiguration?.uri?.toString(),
    originalContentUri = mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI),
)?.takeIf(::isCanonicalCloudPlaybackUri)

/** The song id of a CUE sheet's track, which shares its file with the other tracks; null for any other item. */
internal fun MediaItem.cueSongId(): String? =
    mediaId.takeIf { mediaMetadata.extras?.containsKey(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS) == true }

/** The path the item was queued with. For a server song that is not a file on this device. */
internal fun MediaItem.filePath(): String? =
    mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH)?.takeIf { it.isNotBlank() }
