package com.pixel.player.presentation.components.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Which panel is open with the full player: lyrics over it, or the lyrics or queue pane beside it
 * on wide windows. It is held above the player's layouts, so a fold or resize can carry an open
 * panel over to the other layout and the sheet knows who back belongs to.
 */
@Stable
class PlayerPanelState(
    sidePane: FoldableRightPane? = null,
    isLyricsSheetOpen: Boolean = false
) {
    var sidePane by mutableStateOf(sidePane)
    var isLyricsSheetOpen by mutableStateOf(isLyricsSheetOpen)

    /** The menu of the queue pane. The pane reports it and closes it with back itself. */
    var isSidePaneMenuOpen by mutableStateOf(false)

    /** Whether back closes something in the player before it closes the player. */
    val handlesBack: Boolean get() = isLyricsSheetOpen || isSidePaneMenuOpen

    /**
     * Moves an open queue or lyrics panel to its place in the new layout.
     *
     * @return whether the queue sheet, which is not kept here, has to be opened.
     */
    fun onLayoutChanged(isTwoPane: Boolean, isQueueSheetOpen: Boolean): Boolean {
        if (isTwoPane) {
            when {
                isQueueSheetOpen -> sidePane = FoldableRightPane.QUEUE
                isLyricsSheetOpen -> sidePane = FoldableRightPane.LYRICS
            }
            isLyricsSheetOpen = false
            return false
        }
        val openPane = sidePane
        sidePane = null
        if (openPane == FoldableRightPane.LYRICS) isLyricsSheetOpen = true
        return openPane == FoldableRightPane.QUEUE
    }

    fun closeAll() {
        sidePane = null
        isLyricsSheetOpen = false
    }

    companion object {
        val Saver: Saver<PlayerPanelState, Any> = listSaver(
            save = { listOf(it.sidePane, it.isLyricsSheetOpen) },
            restore = { PlayerPanelState(it[0] as FoldableRightPane?, it[1] as Boolean) }
        )
    }
}

@Composable
fun rememberPlayerPanelState(): PlayerPanelState =
    rememberSaveable(saver = PlayerPanelState.Saver) { PlayerPanelState() }
