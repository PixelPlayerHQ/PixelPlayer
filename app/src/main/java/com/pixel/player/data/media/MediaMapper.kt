package com.pixel.player.data.media

import android.content.Context
import androidx.media3.common.MediaItem
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Helper to map MediaItem to Song.
 * Note: This does NOT have access to the full song library master list,
 * so it should be used for strictly metadata-based mapping or fallback.
 * The ViewModel should try lookup by ID first.
 */
@Singleton
class MediaMapper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun resolveSongFromMediaItem(mediaItem: MediaItem): Song? {
        val metadata = MediaItemBuilder.withStoredNames(mediaItem).mediaMetadata
        val extras = mediaItem.mediaMetadata.extras
        val contentUri = extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_CONTENT_URI)
            ?: mediaItem.localConfiguration?.uri?.toString()
            ?: return null

        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.unknown_song_title)
        val artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.unknown_artist)
        val album = extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM)?.takeIf { it.isNotBlank() }
            ?: metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.unknown_album)
        val albumId = -1L
        val duration = extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION) ?: 0L
        val dateAdded = extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DATE_ADDED) ?: System.currentTimeMillis()
        val filePath = extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_FILE_PATH)
            ?.takeIf { it.isNotBlank() }
            ?: mediaItem.localConfiguration?.uri
                ?.takeIf { it.scheme.equals("file", ignoreCase = true) }
                ?.path
                .orEmpty()
        val id = mediaItem.mediaId
        val cueStart = extras?.takeIf {
            it.containsKey(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS)
        }?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_START_MS)
        val cueEnd = extras?.takeIf {
            it.containsKey(MediaItemBuilder.EXTERNAL_EXTRA_CUE_END_MS)
        }?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_CUE_END_MS)
            ?.takeIf { end -> cueStart != null && end > cueStart }

        return Song(
            id = id,
            title = title,
            artist = artist,
            artistId = -1L,
            album = album,
            albumId = albumId,
            path = filePath,
            contentUriString = contentUri,
            albumArtUriString = metadata.artworkUri?.toString()?.let { artworkUri ->
                SharedArtworkContentProvider.toInternalArtworkUri(artworkUri, context.packageName)
            },
            duration = duration,
            dateAdded = dateAdded,
            mimeType = null, 
            bitrate = null,
            sampleRate = null,
            cueStartMs = cueStart?.takeIf { cueEnd != null },
            cueEndMs = cueEnd
        )
    }
}
