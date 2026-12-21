package com.lostf1sh.pixelplayeross.data.service.player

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
import com.lostf1sh.pixelplayeross.data.provider.SharedArtworkContentProvider
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder

/**
 * Rewrites app-internal artwork URIs on outgoing media items to shareable content URIs, so
 * external session consumers (system media surfaces, notification listeners, etc.) can load
 * the artwork instead of receiving an unreadable custom scheme.
 */
@OptIn(UnstableApi::class)
class MappingPlayer(
    val innerPlayer: Player,
    private val context: Context
) : ForwardingPlayer(innerPlayer) {

    private val mappedItemCache = LruCache<MediaItem, MediaItem>(64)
    private val exposedArtworkUriCache = LruCache<String, Uri>(128)
    private var cachedSourceTimeline: Timeline? = null
    private var cachedMappedTimeline: Timeline? = null

    private fun resolveExposedArtworkUri(rawArtworkUri: String): Uri? {
        exposedArtworkUriCache.get(rawArtworkUri)?.let { return it }
        return MediaItemBuilder.externalControllerArtworkUri(
            context = context,
            rawArtworkUri = rawArtworkUri
        )?.also { exposedArtworkUriCache.put(rawArtworkUri, it) }
    }

    private fun mapMediaItem(mediaItem: MediaItem?, publishesToSession: Boolean = false): MediaItem? {
        if (mediaItem == null) return null
        val metadata = mediaItem.mediaMetadata
        val artworkUri = metadata.artworkUri ?: return mediaItem
        val exposedArtworkUri = resolveExposedArtworkUri(artworkUri.toString()) ?: return mediaItem
        if (publishesToSession) publish(exposedArtworkUri)
        val hasRawArtworkBytes = metadata.artworkData != null
        if (exposedArtworkUri == artworkUri && !hasRawArtworkBytes) return mediaItem

        mappedItemCache.get(mediaItem)?.let { return it }

        // Clear any embedded artworkData bytes once a shareable artworkUri is published so
        // oversized raw ID3/MP4/Vorbis pictures are never pushed over Binder/Bluetooth AVRCP.
        val mappedMetadata = metadata.buildUpon()
            .setArtworkUri(exposedArtworkUri)
            .setArtworkData(null, null)
            .build()
        return mediaItem.buildUpon()
            .setMediaMetadata(mappedMetadata)
            .build()
            .also { mappedItemCache.put(mediaItem, it) }
    }

    /** The current item's artwork reaches System UI through the platform session metadata. */
    private fun publish(exposedArtworkUri: Uri) {
        SharedArtworkContentProvider.publishSessionArtwork(context.packageName, exposedArtworkUri.toString())
    }

    override fun getCurrentMediaItem(): MediaItem? {
        return mapMediaItem(super.getCurrentMediaItem(), publishesToSession = true)
    }

    override fun getMediaItemAt(index: Int): MediaItem {
        return mapMediaItem(super.getMediaItemAt(index))!!
    }

    override fun getMediaMetadata(): MediaMetadata {
        val metadata = super.getMediaMetadata()
        val artworkUri = metadata.artworkUri ?: return metadata
        val exposedArtworkUri = resolveExposedArtworkUri(artworkUri.toString()) ?: return metadata
        publish(exposedArtworkUri)
        val hasRawArtworkBytes = metadata.artworkData != null
        if (exposedArtworkUri == artworkUri && !hasRawArtworkBytes) return metadata

        return metadata.buildUpon()
            .setArtworkUri(exposedArtworkUri)
            .setArtworkData(null, null)
            .build()
    }

    override fun getCurrentTimeline(): Timeline {
        val timeline = super.getCurrentTimeline()
        if (timeline.isEmpty) return timeline
        if (cachedSourceTimeline === timeline) {
            cachedMappedTimeline?.let { return it }
        }
        val mapped = object : Timeline() {
            override fun getWindowCount(): Int = timeline.windowCount
            override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
                val w = timeline.getWindow(windowIndex, window, defaultPositionProjectionUs)
                w.mediaItem = mapMediaItem(w.mediaItem) ?: MediaItem.EMPTY
                return w
            }
            override fun getPeriodCount(): Int = timeline.periodCount
            override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
                return timeline.getPeriod(periodIndex, period, setIds)
            }
            override fun getIndexOfPeriod(periodUid: Any): Int = timeline.getIndexOfPeriod(periodUid)
            override fun getUidOfPeriod(periodIndex: Int): Any = timeline.getUidOfPeriod(periodIndex)
        }
        cachedSourceTimeline = timeline
        cachedMappedTimeline = mapped
        return mapped
    }
}
