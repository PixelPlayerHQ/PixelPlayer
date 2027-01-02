package com.pixel.player.desktop.player

import com.pixel.player.desktop.model.Track
import dev.nucleusframework.media.control.MediaControlEvent
import dev.nucleusframework.media.control.MediaControlService
import dev.nucleusframework.media.control.MediaMetadata
import dev.nucleusframework.media.control.MediaPlaybackState
import dev.nucleusframework.media.control.MediaPlaybackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Shows the song in the system's Now Playing and takes the media keys. Only from the first song
 * that plays on, so that an app which just starts does not take the keys away from another one.
 *
 * [coverUrl] gives a `file://` URL for the cover of a song, or null. [onRaise] and [onQuit] are for
 * the desktops of Linux, whose players offer both.
 */
class SystemMedia(
    private val player: PlayerImpl,
    private val onRaise: () -> Unit = {},
    private val onQuit: () -> Unit = {},
    private val coverUrl: suspend (Track) -> String?,
) : AutoCloseable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        scope.launch {
            player.state.first { it.isPlaying }
            if (!MediaControlService.isAvailable()) return@launch
            MediaControlService.configure()
            MediaControlService.attach(::onEvent)
            launch { player.state.map { it.current }.distinctUntilChanged().collectLatest(::publish) }
            // Only the desktops of Linux show it.
            launch { player.settings.map { it.volume }.distinctUntilChanged().collect { MediaControlService.setVolume(it.toDouble()) } }
            // The system counts on by itself from each of these.
            combine(player.state.map { it.isPlaying to it.current?.id }.distinctUntilChanged(), player.jumps) { (isPlaying, id), _ ->
                MediaPlaybackState(
                    status = when {
                        id == null -> MediaPlaybackStatus.STOPPED
                        isPlaying -> MediaPlaybackStatus.PLAYING
                        else -> MediaPlaybackStatus.PAUSED
                    },
                    positionMs = player.positionMs(),
                )
            }.collect(MediaControlService::setPlaybackState)
        }
    }

    private suspend fun publish(track: Track?) {
        if (track == null) {
            MediaControlService.setMetadata(MediaMetadata())
            return
        }
        val metadata = MediaMetadata(track.title, track.artist, track.album, coverUrl = null, duration = track.durationMs)
        MediaControlService.setMetadata(metadata)
        coverUrl(track)?.let { MediaControlService.setMetadata(metadata.copy(coverUrl = it)) }
    }

    private fun onEvent(event: MediaControlEvent) {
        val isPlaying = player.state.value.isPlaying
        when (event) {
            MediaControlEvent.Play -> if (!isPlaying) player.togglePlay()
            MediaControlEvent.Pause, MediaControlEvent.Stop -> if (isPlaying) player.togglePlay()
            MediaControlEvent.Toggle -> player.togglePlay()
            MediaControlEvent.Next -> player.next()
            MediaControlEvent.Previous -> player.previous()
            is MediaControlEvent.SetPosition -> player.seekTo(event.positionMs)
            is MediaControlEvent.SeekBy -> player.seekTo(player.positionMs() + event.offsetMs)
            is MediaControlEvent.SetVolume -> player.setVolume(event.volume.toFloat())
            MediaControlEvent.Raise -> onRaise()
            MediaControlEvent.Quit -> onQuit()
            else -> Unit
        }
    }

    override fun close() {
        scope.cancel()
        if (MediaControlService.isAvailable()) MediaControlService.detach()
    }
}
