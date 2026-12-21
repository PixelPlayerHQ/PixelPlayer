package com.lostf1sh.pixelplayeross.data.service.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * Pausing or closing the player during a crossfade must silence both engine players.
 * The MediaSession presents only one of them, so what the pause/stop still has to do
 * depends on which one it presents.
 */
class TransitionPauseCancelPolicyTest {

    @Test
    fun noTransition_pauseIsLeftToTheSessionPlayer() {
        assertThat(
            transitionPauseCancelAction(
                transitionRunning = false,
                auxiliaryPlayerPresented = false
            )
        ).isEqualTo(TransitionPauseCancelAction.NONE)
        assertThat(
            transitionPauseCancelAction(
                transitionRunning = false,
                auxiliaryPlayerPresented = true
            )
        ).isEqualTo(TransitionPauseCancelAction.NONE)
    }

    @Test
    fun transitionBeforeAuxiliaryIsPresented_cancelsWithoutPausingMaster() {
        // The session still presents the master, so its pause fade (or forwarded stop)
        // silences the audible player; cancelling stops the incoming one and keeps the
        // transition from starting both players and undoing the pause.
        assertThat(
            transitionPauseCancelAction(
                transitionRunning = true,
                auxiliaryPlayerPresented = false
            )
        ).isEqualTo(TransitionPauseCancelAction.CANCEL_TRANSITION)
    }

    @Test
    fun transitionWithAuxiliaryPresented_pausesMasterBeforeCancelling() {
        // The session presents the incoming player, so the pause never reaches the
        // outgoing master; it has to be paused explicitly or it stays audible for the
        // rest of the crossfade.
        assertThat(
            transitionPauseCancelAction(
                transitionRunning = true,
                auxiliaryPlayerPresented = true
            )
        ).isEqualTo(TransitionPauseCancelAction.PAUSE_MASTER_AND_CANCEL_TRANSITION)
    }
}
