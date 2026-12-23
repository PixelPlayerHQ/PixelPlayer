package com.pixel.player.data.service.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlayerRebuildPolicyTest {

    @Test
    fun activeCrossfade_rebuildsFromPresentedAuxiliaryPlayer() {
        val useAuxiliary = shouldUsePresentedAuxiliaryForPlayerRebuild(
            transitionRunning = true,
            auxiliaryPlayerPresented = true,
            auxiliaryMediaItemCount = 1
        )

        assertThat(useAuxiliary).isTrue()
    }

    @Test
    fun transitionBeforeAuxiliaryIsPresented_keepsMasterPlayer() {
        val useAuxiliary = shouldUsePresentedAuxiliaryForPlayerRebuild(
            transitionRunning = true,
            auxiliaryPlayerPresented = false,
            auxiliaryMediaItemCount = 1
        )

        assertThat(useAuxiliary).isFalse()
    }

    @Test
    fun missingAuxiliaryTimeline_keepsMasterPlayer() {
        val useAuxiliary = shouldUsePresentedAuxiliaryForPlayerRebuild(
            transitionRunning = true,
            auxiliaryPlayerPresented = true,
            auxiliaryMediaItemCount = 0
        )

        assertThat(useAuxiliary).isFalse()
    }
}
