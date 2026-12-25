package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlayerPanelStateTest {

    @Test
    fun `an open queue sheet becomes the queue pane when the device unfolds`() {
        val panels = PlayerPanelState()

        val opensQueueSheet = panels.onLayoutChanged(isTwoPane = true, isQueueSheetOpen = true)

        assertThat(opensQueueSheet).isFalse()
        assertThat(panels.sidePane).isEqualTo(FoldableRightPane.QUEUE)
    }

    @Test
    fun `open lyrics move beside the player and back over it`() {
        val panels = PlayerPanelState(isLyricsSheetOpen = true)

        panels.onLayoutChanged(isTwoPane = true, isQueueSheetOpen = false)
        assertThat(panels.sidePane).isEqualTo(FoldableRightPane.LYRICS)
        assertThat(panels.isLyricsSheetOpen).isFalse()

        val opensQueueSheet = panels.onLayoutChanged(isTwoPane = false, isQueueSheetOpen = false)
        assertThat(opensQueueSheet).isFalse()
        assertThat(panels.sidePane).isNull()
        assertThat(panels.isLyricsSheetOpen).isTrue()
    }

    @Test
    fun `the queue pane becomes the queue sheet when the device folds`() {
        val panels = PlayerPanelState(sidePane = FoldableRightPane.QUEUE)

        val opensQueueSheet = panels.onLayoutChanged(isTwoPane = false, isQueueSheetOpen = false)

        assertThat(opensQueueSheet).isTrue()
        assertThat(panels.sidePane).isNull()
        assertThat(panels.isLyricsSheetOpen).isFalse()
    }
}
