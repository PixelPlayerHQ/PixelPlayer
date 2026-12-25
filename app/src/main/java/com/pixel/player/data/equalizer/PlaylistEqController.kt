package com.pixel.player.data.equalizer

import androidx.media3.common.Player
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connects [EqualizerManager]'s playlist presets to playback while the service runs: hands it the
 * stored assignments and tells it which player the session presents. Which playlist each player is
 * in comes from [PlayerEffects].
 */
@Singleton
class PlaylistEqController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val equalizerManager: EqualizerManager,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
) {
    // Recreated on every initialize(): the service can be destroyed and created again while
    // this singleton lives on, and a cancelled scope would ignore the second start.
    private var scope: CoroutineScope? = null

    /** A new instance, or a crossfade's incoming player. */
    private val presentedPlayerListener: (Player) -> Unit = { equalizerManager.present(it) }

    fun initialize() {
        if (scope != null) return
        val newScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        scope = newScope

        engine.addTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.addPlayerSwapListener(presentedPlayerListener)
        presentedPlayerListener(engine.presentedPlayer)

        newScope.launch {
            combine(
                equalizerPreferencesRepository.playlistEqAssignmentsFlow,
                userPreferencesRepository.movedPlaylistIdsFlow
            ) { assignments, movedIds ->
                // A queue keeps the id its playlist had when it was started.
                val underOldIds = movedIds.mapNotNull { (oldId, newId) ->
                    assignments.presetNames[newId]?.let { oldId to it }
                }
                assignments.copy(presetNames = assignments.presetNames + underOldIds)
            }.collect(equalizerManager::setPlaylistAssignments)
        }
    }

    fun release() {
        engine.removeTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.removePlayerSwapListener(presentedPlayerListener)
        scope?.cancel()
        scope = null
        equalizerManager.present(null)
    }
}
