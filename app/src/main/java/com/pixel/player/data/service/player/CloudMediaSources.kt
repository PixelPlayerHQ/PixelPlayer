package com.pixel.player.data.service.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingSeekMap
import androidx.media3.extractor.SeekMap
import com.pixel.player.data.stream.StreamLength

/**
 * Whether the server of a cloud song can't be reached for now, which says nothing about the song.
 * The stream proxy answers 502 for that, so the connection errors alone don't tell. Other server
 * errors, such as 500 for a file it can't read, are about the song.
 */
@OptIn(UnstableApi::class)
internal fun isServerUnreachable(error: Throwable?): Boolean {
    val httpError = generateSequence(error) { it.cause }
        .filterIsInstance<HttpDataSource.HttpDataSourceException>()
        .firstOrNull() ?: return false
    if (httpError is HttpDataSource.InvalidResponseCodeException) {
        return httpError.responseCode in UNREACHABLE_STATUS_CODES
    }
    // SafeHttpDataSource reports an address it must not open with this code.
    return httpError.reason != PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED
}

private val UNREACHABLE_STATUS_CODES = setOf(408, 429, 502, 503, 504)

/**
 * Keeps trying to load a cloud song while its server can't be reached. The player stays on the
 * song, buffering at its position, and goes on by itself once the server is back. After
 * [MAX_WAIT_MS] without any progress the error reaches the player, when its buffer is used up.
 * Any other error is given up on soon, so that a song missing on the server is skipped quickly.
 *
 * Belongs to one player; Media3 calls it on that player's playback thread only.
 */
@OptIn(UnstableApi::class)
internal class CloudLoadErrorPolicy(
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime
) : DefaultLoadErrorHandlingPolicy() {
    /** A lost server: since when, and how much the load had received by its latest error. */
    private class Outage(val startMs: Long, val bytesLoaded: Long)

    /** The running loads that lost their server, by task id. */
    private val outages = HashMap<Long, Outage>()

    override fun getMinimumLoadableRetryCount(dataType: Int): Int {
        val now = elapsedRealtimeMs()
        return if (outages.values.any { now - it.startMs >= MAX_WAIT_MS }) 0 else Int.MAX_VALUE
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (!isServerUnreachable(error)) {
            val isFinal = error is HttpDataSource.InvalidResponseCodeException ||
                loadErrorInfo.errorCount > DEFAULT_MIN_LOADABLE_RETRY_COUNT
            return if (isFinal) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
        }
        val taskId = loadErrorInfo.loadEventInfo.loadTaskId
        val bytesLoaded = loadErrorInfo.loadEventInfo.bytesLoaded
        val outage = outages[taskId]
        // The error count can't tell: Media3 raises it before it asks, and resets it only after
        // that, so the first error after some progress still counts on from the earlier outage.
        val isNewOutage = outage == null || bytesLoaded - outage.bytesLoaded > PROGRESS_BYTES
        outages[taskId] = Outage(if (isNewOutage) elapsedRealtimeMs() else outage.startMs, bytesLoaded)
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun onLoadTaskConcluded(loadTaskId: Long) {
        outages.remove(loadTaskId)
    }

    internal companion object {
        const val MAX_WAIT_MS = 3 * 60_000L

        /** More than what each try can receive again without getting further, such as part of an Ogg page. */
        const val PROGRESS_BYTES = 128 * 1024L
    }
}

/**
 * Uses [cloud] for the songs of a server and [other] for local files and radio. [isHeldBack] says
 * whether a server song may not be opened ahead of its turn; see [HeldBackMediaSource].
 */
@OptIn(UnstableApi::class)
internal class CloudAwareMediaSourceFactory(
    private val cloud: MediaSource.Factory,
    private val other: MediaSource.Factory,
    private val isHeldBack: () -> Boolean
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory = apply {
        cloud.setDrmSessionManagerProvider(provider)
        other.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory = apply {
        cloud.setLoadErrorHandlingPolicy(policy)
        other.setLoadErrorHandlingPolicy(policy)
    }

    override fun getSupportedTypes(): IntArray = other.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val isCloudSong = isCanonicalCloudPlaybackUri(mediaItem.localConfiguration?.uri?.toString())
        if (!isCloudSong) return other.createMediaSource(mediaItem)
        return HeldBackMediaSource(cloud.createMediaSource(mediaItem), isHeldBack)
    }
}

/**
 * Keeps the length an extractor works out from the bytes within the one the stream proxy reports.
 * The proxy fills up a transcode of estimated size, and the player would count that as part of
 * the song and stay silent for as long before it goes on to the next one.
 */
@OptIn(UnstableApi::class)
internal class SongLengthExtractorsFactory(private val delegate: ExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = delegate.createExtractors()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
        val extractors = delegate.createExtractors(uri, responseHeaders)
        val songSeconds = responseHeaders.entries
            .firstOrNull { it.key.equals(StreamLength.SONG_SECONDS_HEADER, ignoreCase = true) }
            ?.value?.firstOrNull()?.toDoubleOrNull()
            ?: return extractors
        val songUs = (songSeconds * C.MICROS_PER_SECOND).toLong()
        return Array(extractors.size) { index -> SongLengthExtractor(extractors[index], songUs) }
    }

    private class SongLengthExtractor(extractor: Extractor, private val songUs: Long) : ForwardingExtractor(extractor) {
        override fun init(output: ExtractorOutput) = super.init(object : ForwardingExtractorOutput(output) {
            override fun seekMap(seekMap: SeekMap) =
                super.seekMap(if (seekMap.durationUs > songUs) ShortenedSeekMap(seekMap, songUs) else seekMap)
        })
    }

    private class ShortenedSeekMap(seekMap: SeekMap, private val songUs: Long) : ForwardingSeekMap(seekMap) {
        override fun getDurationUs(): Long = songUs
    }
}

/**
 * Finds the bytes of a cloud song: its download, or else its stream. Media3 creates one data
 * source for each play of an item and opens it again after a seek. The copy that a play started
 * with stays until its end, because a download that finishes meanwhile can have another quality,
 * where the same position in the song is at another byte.
 */
@OptIn(UnstableApi::class)
internal class CloudSourceResolver(
    private val findDownload: (Uri) -> Uri?,
    private val resolveStream: (Uri) -> Uri
) : ResolvingDataSource.Resolver {
    private var isChosen = false
    private var download: Uri? = null

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (!isCanonicalCloudPlaybackUri(uri.toString())) return dataSpec
        if (!isChosen) {
            download = findDownload(uri)
            isChosen = true
        }
        return dataSpec.withUri(download ?: resolveStream(uri))
    }
}
