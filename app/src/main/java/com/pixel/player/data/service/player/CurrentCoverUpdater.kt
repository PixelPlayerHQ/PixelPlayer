package com.pixel.player.data.service.player

import com.pixel.player.utils.MediaItemBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Keeps the cover address on the playing queue item in step with the library. The address changes
 * with the song's file, while the queue still has the one the song was queued with; notification,
 * widgets and connected devices take the cover from the item and would go on showing the old one.
 *
 * Main-thread only, like the players.
 */
internal class CurrentCoverUpdater(
    private val engine: DualPlayerEngine,
    private val scope: CoroutineScope,
    private val packageName: String,
    private val coverOf: (songId: String) -> Flow<String?>,
) {
    private var following: Job? = null
    private var songId: String? = null
    private var cover: String? = null

    fun onSongStarted(songId: String?) {
        if (songId == this.songId && following?.isActive == true) {
            // It repeats, or another queue brought its own item of the same song.
            updateItem()
            return
        }
        following?.cancel()
        this.songId = songId
        cover = null
        if (songId == null) return
        following = scope.launch {
            coverOf(songId).filterNotNull().distinctUntilChanged().collect {
                cover = it
                updateItem()
            }
        }
    }

    /** The queue is left alone while two players share it, so the change is made up for here. */
    fun onTransitionFinished() = updateItem()

    private fun updateItem() {
        val newCover = cover ?: return
        if (engine.isTransitionRunning()) return
        val player = engine.masterPlayer
        val item = player.currentMediaItem?.takeIf { it.mediaId == songId } ?: return
        val updated = MediaItemBuilder.withArtwork(item, newCover, packageName) ?: return
        // Only the metadata differs, so the player goes on without loading the song again.
        player.replaceMediaItem(player.currentMediaItemIndex, updated)
    }
}
