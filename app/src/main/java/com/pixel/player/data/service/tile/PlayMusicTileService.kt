package com.pixel.player.data.service.tile

import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixel.player.R
import com.pixel.player.data.service.AutoPlayStarter
import com.pixel.player.data.service.AutoPlayTrigger
import com.pixel.player.utils.AppLocaleManager

/**
 * Quick Settings tile that plays music without opening the app, and pauses it when tapped
 * while music plays. Unlike [ShuffleAllTileService] and [LastPlaylistTileService], which open
 * the app, it drives [com.pixel.player.data.service.MusicService] directly; what it
 * starts is set in Settings > Playback > Quick Settings tile.
 */
class PlayMusicTileService : TileService() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    override fun onStartListening() {
        qsTile?.apply {
            label = getString(R.string.tile_play_music)
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        AutoPlayStarter.start(this, AutoPlayTrigger.QS_TILE)
    }
}
