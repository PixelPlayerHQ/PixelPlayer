package com.lostf1sh.pixelplayeross.data.equalizer

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies the equalizer preset assigned to the playlist that is playing on [EqualizerManager].
 * The playlist comes from the [MediaItemBuilder.EXTRA_PLAYLIST_ID] tag of the current item, so
 * the user's own settings come back as soon as playback leaves the playlist.
 */
@Singleton
class PlaylistEqController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val equalizerManager: EqualizerManager,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
) {
    // Recreated on every initialize(): the service can be destroyed and created again while
    // this singleton lives on, and a cancelled scope would ignore the second start.
    private var scope: CoroutineScope? = null
    private var observedPlayer: Player? = null
    private val playingPlaylistId = MutableStateFlow<String?>(null)

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            publish(mediaItem)
        }
    }

    private val swapListener: (Player) -> Unit = { newPlayer ->
        observedPlayer?.removeListener(playerListener)
        observedPlayer = newPlayer
        newPlayer.addListener(playerListener)
        publish(newPlayer.currentMediaItem)
    }

    fun initialize() {
        if (scope != null) return
        val newScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        scope = newScope

        val player = engine.masterPlayer
        observedPlayer = player
        player.addListener(playerListener)
        engine.addPlayerSwapListener(swapListener)
        publish(player.currentMediaItem)

        newScope.launch {
            applyPlaylistPresets(
                playlistIds = playingPlaylistId,
                assignments = equalizerPreferencesRepository.playlistEqAssignmentsFlow,
                equalizerManager = equalizerManager,
            )
        }
    }

    fun release() {
        engine.removePlayerSwapListener(swapListener)
        observedPlayer?.removeListener(playerListener)
        observedPlayer = null
        scope?.cancel()
        scope = null
        equalizerManager.setPlaylistPreset(null, null)
    }

    private fun publish(mediaItem: MediaItem?) {
        playingPlaylistId.value = mediaItem?.let(MediaItemBuilder::playlistIdOf)
    }
}

/**
 * Keeps [equalizerManager]'s playlist preset in line with the playlist that plays and with the
 * stored assignments, so assigning, renaming or deleting a preset applies right away.
 */
internal suspend fun applyPlaylistPresets(
    playlistIds: Flow<String?>,
    assignments: Flow<PlaylistEqAssignments>,
    equalizerManager: EqualizerManager,
) {
    combine(playlistIds, assignments) { playlistId, current -> playlistId to current.presetFor(playlistId) }
        .distinctUntilChanged()
        .collect { (playlistId, preset) ->
            Timber.tag("PlaylistEqController").d("Playlist %s preset -> %s", playlistId, preset?.name)
            equalizerManager.setPlaylistPreset(playlistId, preset)
        }
}
