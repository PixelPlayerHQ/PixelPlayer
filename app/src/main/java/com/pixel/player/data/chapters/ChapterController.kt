package com.pixel.player.data.chapters

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.utils.MediaItemBuilder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Knows the chapters of the playing song and which of them plays. They are read once the song is
 * loaded, from the tags Media3 read anyway and, for MP4 files only, from the file. For a song
 * without chapters nothing runs after that.
 *
 * [chapters] changes when another chapter begins, not with the position. It follows the player the
 * session presents, so during a crossfade the incoming song.
 *
 * Main-thread only, like the players.
 */
@OptIn(UnstableApi::class)
@Singleton
class ChapterController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val mp4Reader: Mp4ChapterReader,
) {
    private val _chapters = MutableStateFlow<SongChapters?>(null)

    /** Null while the playing song has no chapters. */
    val chapters: StateFlow<SongChapters?> = _chapters.asStateFlow()

    private var scope: CoroutineScope? = null
    private var player: Player? = null
    private var areSkipped = true
    private var readJob: Job? = null
    private var followJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Its tracks are reported right after this, or once it is loaded.
            if (mediaItem?.mediaId != _chapters.value?.mediaId) forget()
        }

        override fun onTracksChanged(tracks: Tracks) = readChapters(tracks)

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) = followPosition()

        override fun onIsPlayingChanged(isPlaying: Boolean) = followPosition()

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = followPosition()
    }

    private val presentedPlayerListener: (Player) -> Unit = ::observe

    /** Starts following the engine's presented player, until [detach]. */
    fun attach(parentScope: CoroutineScope) {
        val scope = CoroutineScope(
            parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext.job) + Dispatchers.Main
        )
        this.scope = scope
        engine.addTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.addPlayerSwapListener(presentedPlayerListener)
        observe(engine.presentedPlayer)
        scope.launch {
            userPreferencesRepository.chapterSkipEnabledFlow.collect { enabled ->
                areSkipped = enabled
                _chapters.value = _chapters.value?.copy(areSkipped = enabled)
            }
        }
    }

    fun detach() {
        engine.removeTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.removePlayerSwapListener(presentedPlayerListener)
        player?.removeListener(listener)
        player = null
        forget()
        scope?.cancel()
        scope = null
    }

    /** The chapters of the song [mediaId], if that is the playing one and has any. */
    fun chaptersOf(mediaId: String?): SongChapters? = _chapters.value?.takeIf { it.mediaId == mediaId }

    private fun observe(next: Player) {
        if (player === next) return
        player?.removeListener(listener)
        player = next
        next.addListener(listener)
        // The same song on another player is a rebuilt player, or a repeat with a crossfade.
        if (next.currentMediaItem?.mediaId != _chapters.value?.mediaId) forget()
        readChapters(next.currentTracks)
    }

    private fun forget() {
        readJob?.cancel()
        followJob?.cancel()
        _chapters.value = null
    }

    private fun readChapters(tracks: Tracks) {
        // Also while the same song is loaded again, which changes nothing.
        if (tracks.isEmpty) return
        readJob?.cancel()
        val mediaItem = player?.currentMediaItem ?: return forget()
        val source = chapterSourceOf(mediaItem, tracks) ?: return forget()
        val durationMs = durationOf(mediaItem)
        readJob = scope?.launch {
            val chapters = withContext(Dispatchers.Default) {
                val found = when (source) {
                    is ChapterSource.Tags -> source.metadata.flatMap(MetadataChapters::read)
                    ChapterSource.Mp4File -> mp4Reader.read(mediaItem)
                }
                usableChapters(found, durationMs)
            }
            show(mediaItem.mediaId, chapters)
        }
    }

    private fun show(mediaId: String, chapters: List<SongChapter>) {
        val player = player ?: return
        if (chapters.isEmpty()) return forget()
        _chapters.value = SongChapters(
            mediaId = mediaId,
            chapters = chapters,
            currentIndex = chapterIndexAt(chapters, player.currentPosition),
            areSkipped = areSkipped
        )
        followPosition()
    }

    private fun durationOf(mediaItem: MediaItem): Long =
        player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: mediaItem.mediaMetadata.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION)
            ?: 0L

    /** Moves on to the chapter at the position, now and whenever playback reaches the next one. */
    private fun followPosition() {
        followJob?.cancel()
        updateCurrent() ?: return
        if (player?.isPlaying != true) return
        followJob = scope?.launch {
            while (true) {
                delay(msUntilNextChapter() ?: break)
                updateCurrent() ?: break
            }
        }
    }

    private fun updateCurrent(): SongChapters? {
        val shown = _chapters.value ?: return null
        val index = chapterIndexAt(shown.chapters, player?.currentPosition ?: return null)
        if (index == shown.currentIndex) return shown
        return shown.copy(currentIndex = index).also { _chapters.value = it }
    }

    private fun msUntilNextChapter(): Long? {
        val player = player ?: return null
        val shown = _chapters.value ?: return null
        val next = shown.chapters.getOrNull(shown.currentIndex + 1) ?: return null
        val untilNextMs = (next.startMs - player.currentPosition) / player.playbackParameters.speed
        // Skipped silence moves the position faster than the clock, and the clock stands still
        // while the CPU sleeps through an offloaded song.
        return untilNextMs.toLong().coerceIn(MIN_CHECK_DELAY_MS, MAX_CHECK_DELAY_MS)
    }

    private sealed interface ChapterSource {
        class Tags(val metadata: List<Metadata>) : ChapterSource
        data object Mp4File : ChapterSource
    }

    /** Null for a song that has no chapters, as nearly all. */
    private fun chapterSourceOf(mediaItem: MediaItem, tracks: Tracks): ChapterSource? {
        if (RadioStationMedia.isStation(mediaItem.mediaId)) return null
        // A CUE sheet has already divided this file.
        if (mediaItem.clippingConfiguration != MediaItem.ClippingConfiguration.UNSET) return null
        val formats = tracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> List(group.length, group::getTrackFormat) }
        val tagged = formats.mapNotNull { it.metadata }.filter(MetadataChapters::mayHaveChapters)
        return when {
            tagged.isNotEmpty() -> ChapterSource.Tags(tagged)
            formats.any { it.containerMimeType in MP4_CONTAINERS } -> ChapterSource.Mp4File
            else -> null
        }
    }

    private companion object {
        val MP4_CONTAINERS = setOf(MimeTypes.AUDIO_MP4, MimeTypes.VIDEO_MP4)
        const val MIN_CHECK_DELAY_MS = 20L
        const val MAX_CHECK_DELAY_MS = 2_000L
    }
}
