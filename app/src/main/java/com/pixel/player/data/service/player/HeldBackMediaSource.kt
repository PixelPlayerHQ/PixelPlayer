package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * A server song whose stream is not opened ahead while [isHeldBack], on the playback thread, says
 * that the other player is going to play it.
 *
 * ExoPlayer prepares the next song as soon as the current one is loaded, without asking the load
 * control. That alone downloads much of a stream, or all of a short one: once it is open, the
 * stream proxy and the sockets read ahead whether the player reads or not.
 */
@OptIn(UnstableApi::class)
internal class HeldBackMediaSource(
    source: MediaSource,
    private val isHeldBack: () -> Boolean,
) : WrappingMediaSource(source) {
    override fun createPeriod(
        id: MediaSource.MediaPeriodId,
        allocator: Allocator,
        startPositionUs: Long
    ): MediaPeriod = HeldBackMediaPeriod(super.createPeriod(id, allocator, startPositionUs), isHeldBack)

    override fun releasePeriod(mediaPeriod: MediaPeriod) =
        super.releasePeriod((mediaPeriod as HeldBackMediaPeriod).period)
}

/**
 * Prepares [period] only once the load control lets it load, which is what [continueLoading]
 * means, if it is held back when ExoPlayer asks for it.
 */
@OptIn(UnstableApi::class)
internal class HeldBackMediaPeriod(
    val period: MediaPeriod,
    private val isHeldBack: () -> Boolean,
) : MediaPeriod by period {
    private var pendingPrepare: (() -> Unit)? = null

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        if (isHeldBack()) {
            pendingPrepare = { period.prepare(callback, positionUs) }
            // ExoPlayer may already count this period as loading and would not ask again by itself.
            callback.onContinueLoadingRequested(this)
        } else {
            period.prepare(callback, positionUs)
        }
    }

    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        val prepare = pendingPrepare ?: return period.continueLoading(loadingInfo)
        pendingPrepare = null
        prepare()
        return true
    }

    // Kotlin does not delegate the default methods of a Java interface.
    override fun getStreamKeys(trackSelections: List<ExoTrackSelection>): List<StreamKey> =
        period.getStreamKeys(trackSelections)

    override fun setEndPositionUs(endPositionUs: Long): Long =
        if (pendingPrepare == null) period.setEndPositionUs(endPositionUs) else C.TIME_END_OF_SOURCE
}
