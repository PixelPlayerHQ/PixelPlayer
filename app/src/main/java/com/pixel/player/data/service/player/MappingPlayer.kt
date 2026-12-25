package com.pixel.player.data.service.player

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.utils.MediaItemBuilder

/**
 * Rewrites app-internal artwork URIs on outgoing media items to shareable content URIs, so
 * external session consumers (system media surfaces, notification listeners, etc.) can load
 * the artwork instead of receiving an unreadable custom scheme. The placeholders of missing tags
 * become text in the app's language, see [MediaItemBuilder.withNameLabels].
 *
 * [previous] is the wrapper this one replaces in the session. Its mapped items are reused, since
 * a crossfade hands the same queue to the other player.
 */
@OptIn(UnstableApi::class)
class MappingPlayer(
    val innerPlayer: Player,
    private val context: Context,
    previous: MappingPlayer? = null,
) : ForwardingPlayer(innerPlayer) {

    private val exposedArtworkUriCache = LruCache<String, Uri>(128)
    private var mappedTimeline: MappedTimeline? = previous?.mappedTimeline

    private fun resolveExposedArtworkUri(rawArtworkUri: String): Uri? {
        exposedArtworkUriCache.get(rawArtworkUri)?.let { return it }
        return MediaItemBuilder.externalControllerArtworkUri(
            context = context,
            rawArtworkUri = rawArtworkUri
        )?.also { exposedArtworkUriCache.put(rawArtworkUri, it) }
    }

    private fun mapMediaItem(mediaItem: MediaItem): MediaItem {
        val metadata = mediaItem.mediaMetadata
        val mappedMetadata = mapMetadata(metadata)
        if (mappedMetadata === metadata) return mediaItem
        return mediaItem.buildUpon()
            .setMediaMetadata(mappedMetadata)
            .build()
    }

    /** Returns [metadata] itself when nothing in it changes. */
    private fun mapMetadata(metadata: MediaMetadata): MediaMetadata =
        withExposedArtwork(MediaItemBuilder.withNameLabels(metadata, context.resources))

    private fun withExposedArtwork(metadata: MediaMetadata): MediaMetadata {
        val artworkUri = metadata.artworkUri ?: return metadata
        val exposedArtworkUri = resolveExposedArtworkUri(artworkUri.toString()) ?: return metadata
        val hasRawArtworkBytes = metadata.artworkData != null
        if (exposedArtworkUri == artworkUri && !hasRawArtworkBytes) return metadata

        // Clear any embedded artworkData bytes once a shareable artworkUri is published so
        // oversized raw ID3/MP4/Vorbis pictures are never pushed over Binder/Bluetooth AVRCP.
        return metadata.buildUpon()
            .setArtworkUri(exposedArtworkUri)
            .setArtworkData(null, null)
            .build()
    }

    /** The player's timeline with mapped items, or null while the queue is empty. */
    private fun mappedTimeline(): MappedTimeline? {
        val timeline = super.getCurrentTimeline()
        val current = mappedTimeline
        if (current?.source === timeline) return current
        return (if (timeline.isEmpty) null else MappedTimeline(timeline, current, ::mapMediaItem))
            .also { mappedTimeline = it }
    }

    private fun mappedItemAt(index: Int, item: MediaItem): MediaItem =
        mappedTimeline()?.mapped(index, item) ?: mapMediaItem(item)

    /** The current item's artwork reaches System UI through the platform session metadata. */
    private fun publish(exposedArtworkUri: Uri) {
        SharedArtworkContentProvider.publishSessionArtwork(context.packageName, exposedArtworkUri.toString())
    }

    override fun getCurrentMediaItem(): MediaItem? {
        val item = super.getCurrentMediaItem() ?: return null
        item.mediaMetadata.artworkUri?.let { resolveExposedArtworkUri(it.toString()) }?.let(::publish)
        return mappedItemAt(currentMediaItemIndex, item)
    }

    override fun getMediaItemAt(index: Int): MediaItem = mappedItemAt(index, super.getMediaItemAt(index))

    override fun getMediaMetadata(): MediaMetadata {
        val metadata = super.getMediaMetadata()
        metadata.artworkUri?.let { resolveExposedArtworkUri(it.toString()) }?.let(::publish)
        return mapMetadata(metadata)
    }

    override fun getCurrentTimeline(): Timeline = mappedTimeline() ?: super.getCurrentTimeline()
}
