package com.pixel.player.data.media

import android.os.ParcelFileDescriptor
import androidx.media3.common.MediaItem
import com.kyant.taglib.TagLib
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.loudness.LoudnessStore
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.playback.YouTubeStreamProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/**
 * Finds the ReplayGain of a queue item and computes volume multipliers.
 *
 * The gain comes from the tags of the file the item plays from, a downloaded server song included.
 * [ReplayGainTags] lists the tags it understands, including the R128 ones of Opus files. A server
 * song that is streamed, or whose download has no gain tags, uses what its server reported. So does
 * a stream from YouTube Music; a download from there has no gain.
 *
 * The gain is converted to a linear volume multiplier: 10^(gainDb / 20)
 * and clamped to [0.0, 1.0] to avoid clipping.
 *
 * Songs without a track gain tag fall back to the loudness measured by the background scan
 * ([LoudnessStore]) while [useMeasuredLoudness] is on.
 */
@Singleton
class ReplayGainManager @Inject constructor(
    private val loudnessStore: LoudnessStore,
    private val playbackFiles: PlaybackFileResolver,
    private val navidromeDao: dagger.Lazy<NavidromeDao>,
    private val jellyfinDao: dagger.Lazy<JellyfinDao>,
    private val youTubeStreams: dagger.Lazy<YouTubeStreamProxy>,
) {

    /** Mirrors "Analyze loudness of untagged songs". */
    @Volatile
    var useMeasuredLoudness: Boolean = false

    /** What was read, [NO_GAIN] included, by file path or by the URI of a server song. */
    private val cache = object : LinkedHashMap<String, ReplayGainValues>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ReplayGainValues>) = size > 200
    }

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits when a gain that may be in use was changed and has to be read again. */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    companion object {
        private const val TAG = "ReplayGainManager"
        private val NO_GAIN = ReplayGainValues()

        const val DEFAULT_PRE_AMP_DB = 0.0f
    }

    data class ReplayGainValues(
        val trackGainDb: Float? = null,
        val albumGainDb: Float? = null
    )

    /**
     * The gain of [mediaItem] as far as it is known without any IO: null until
     * [readReplayGain] ran for it, empty values when the song has no gain.
     */
    fun cachedReplayGain(mediaItem: MediaItem): ReplayGainValues? {
        mediaItem.cloudUri()?.let { return cached(it) }
        val path = mediaItem.filePath() ?: return NO_GAIN
        return cached(path)?.let { withMeasuredFallback(path, mediaItem.cueSongId(), it) }
    }

    /** The gain of [mediaItem]; empty values when it has none. */
    suspend fun readReplayGain(mediaItem: MediaItem): ReplayGainValues = withContext(Dispatchers.IO) {
        val cloudUri = mediaItem.cloudUri()
        val path = playbackFiles.pathOf(mediaItem)
        val tagged = path?.let(::readFile) ?: NO_GAIN
        when {
            YouTubeIds.isSongUri(cloudUri) -> youTubeGain(checkNotNull(cloudUri), isDownloaded = path != null)
            cloudUri != null -> (tagged.takeIf { it != NO_GAIN } ?: serverGain(cloudUri))
                .also { remember(cloudUri, it) }
            path != null -> {
                if (useMeasuredLoudness) loudnessStore.load()
                withMeasuredFallback(path, mediaItem.cueSongId(), tagged)
            }
            else -> NO_GAIN
        }
    }

    /** Forgets the gain of the file at [filePath], whose tags were just rewritten. */
    fun invalidate(filePath: String) {
        synchronized(cache) { cache.remove(filePath) }
        _changes.tryEmit(Unit)
    }

    private fun cached(key: String): ReplayGainValues? = synchronized(cache) { cache[key] }

    private fun remember(key: String, values: ReplayGainValues) {
        synchronized(cache) { cache[key] = values }
    }

    private fun readFile(filePath: String): ReplayGainValues {
        cached(filePath)?.let { return it }
        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return NO_GAIN

        return try {
            val values = readTags(file) ?: NO_GAIN
            Timber.tag(TAG).d("ReplayGain for ${file.name}: track=${values.trackGainDb}dB, album=${values.albumGainDb}dB")
            values.also { remember(filePath, it) }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to read ReplayGain from: $filePath")
            NO_GAIN
        }
    }

    /** Nobody is asked about a download, which has to play without YouTube. */
    private suspend fun youTubeGain(songUri: String, isDownloaded: Boolean): ReplayGainValues {
        cached(songUri)?.let { return it }
        if (isDownloaded) return NO_GAIN
        // Not remembered while it is unknown: the song may just not have been reached yet.
        val gainDb = youTubeStreams.get().trackGainDb(songUri) ?: return NO_GAIN
        return ReplayGainValues(trackGainDb = gainDb).also { remember(songUri, it) }
    }

    /** What the server reported for the song when it was last synced. */
    private suspend fun serverGain(cloudUri: String): ReplayGainValues {
        val navidromeSong = NavidromeSongUri.parse(cloudUri)
        if (navidromeSong != null) {
            val accountId = navidromeSong.accountId ?: return NO_GAIN
            val song = navidromeDao.get().getSongByNavidromeId(accountId, navidromeSong.songId) ?: return NO_GAIN
            return ReplayGainValues(song.replayGainTrackDb, song.replayGainAlbumDb)
        }
        val song = jellyfinDao.get().getSongByJellyfinId(cloudUri.substringAfter("://")) ?: return NO_GAIN
        return ReplayGainValues(song.replayGainTrackDb, song.replayGainAlbumDb)
    }

    /**
     * Tags only, bypassing the playback cache and the measured fallback: how the loudness scan
     * tells untagged songs apart without evicting what playback needs.
     */
    fun readTagReplayGainUncached(file: File): ReplayGainValues? = try {
        readTags(file)
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Failed to read ReplayGain from: ${file.path}")
        null
    }

    private fun readTags(file: File): ReplayGainValues? =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val propertyMap = TagLib.getMetadata(fd.detachFd(), readPictures = false)?.propertyMap
                ?: return null
            val trackGain = ReplayGainTags.gainDb(propertyMap, ReplayGainTags.TRACK)
            val albumGain = ReplayGainTags.gainDb(propertyMap, ReplayGainTags.ALBUM)
            if (trackGain == null && albumGain == null) null
            else ReplayGainValues(trackGainDb = trackGain, albumGainDb = albumGain)
        }

    private fun withMeasuredFallback(
        filePath: String,
        cueSongId: String?,
        tagged: ReplayGainValues,
    ): ReplayGainValues {
        if (!useMeasuredLoudness || tagged.trackGainDb != null) return tagged
        val measured = loudnessStore.gainFor(filePath, cueSongId) ?: return tagged
        return ReplayGainValues(
            trackGainDb = measured.trackGainDb,
            albumGainDb = tagged.albumGainDb ?: measured.albumGainDb,
        )
    }

    /**
     * Converts a dB gain value to a linear volume multiplier, clamped to [0, 1].
     * Negative gain values reduce volume (which is the common case for loud tracks).
     * Positive gain values would increase volume but we cap at 1.0 to prevent clipping.
     */
    fun gainDbToVolume(gainDb: Float, preAmpDb: Float = DEFAULT_PRE_AMP_DB): Float {
        val totalGainDb = gainDb + preAmpDb
        val linear = 10f.pow(totalGainDb / 20f)
        return linear.coerceIn(0f, 2f)
    }

    /**
     * Returns the volume multiplier for a track given its ReplayGain values and the selected mode.
     * Falls back to: track -> album -> 1.0 (no adjustment)
     */
    fun getVolumeMultiplier(
        values: ReplayGainValues,
        useAlbumGain: Boolean = false,
        preAmpDb: Float = DEFAULT_PRE_AMP_DB
    ): Float {
        val gainDb = if (useAlbumGain) {
            values.albumGainDb ?: values.trackGainDb
        } else {
            values.trackGainDb ?: values.albumGainDb
        }

        return if (gainDb != null) {
            gainDbToVolume(gainDb, preAmpDb)
        } else {
            1f
        }
    }
}
