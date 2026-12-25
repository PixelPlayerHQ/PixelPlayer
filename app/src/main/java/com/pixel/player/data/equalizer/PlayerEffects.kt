package com.pixel.player.data.equalizer

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.pixel.player.utils.MediaItemBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What one player hears: the user's settings, with the preset of the playlist that player's own
 * song comes from. During a crossfade two players sound at once, possibly from different playlists.
 *
 * Created by [EqualizerManager.createPlayerEffects] before the player, whose sink needs [settings].
 */
class PlayerEffects internal constructor(private val manager: EqualizerManager) {

    internal val mutableSettings = MutableStateFlow(AudioEffectsSettings())
    val settings: StateFlow<AudioEffectsSettings> = mutableSettings.asStateFlow()

    // Guarded by the manager's lock.
    internal var player: Player? = null
    internal var playlistId: String? = null
    internal var playlistPreset: PlaylistPresetOverride? = null

    /** Follows the songs of [player] until it is released. Call it before the player gets any. */
    @OptIn(UnstableApi::class)
    fun follow(player: ExoPlayer) {
        manager.attach(this, player)
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
                manager.setPlaylist(this@PlayerEffects, mediaItem?.let(MediaItemBuilder::playlistIdOf))
            }

            override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
                manager.detach(this@PlayerEffects)
            }
        })
    }
}
