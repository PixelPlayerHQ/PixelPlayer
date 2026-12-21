package com.lostf1sh.pixelplayeross.presentation.viewmodel

/**
 * Speeds saved for single songs during this session. A song with a saved speed plays at it;
 * every other song plays at the default speed. A song gets a saved speed when "this song only"
 * is turned on while it plays, and keeps it when it is played again later.
 */
internal class PlaybackSpeedScope {
    private var scopedSongId: String? = null
    private val savedSpeedsBySongId = HashMap<String, Float>()

    /**
     * Turns "this song only" on or off for [currentSongId]. Returns the song's own speed, or null
     * when the song follows the default speed.
     */
    fun setCurrentSongOnlyEnabled(
        enabled: Boolean,
        currentSongId: String?,
        currentSpeed: Float
    ): Float? {
        val songId = currentSongId?.takeIf { it.isNotBlank() } ?: return null
        if (enabled) {
            savedSpeedsBySongId[songId] = currentSpeed
            scopedSongId = songId
            return currentSpeed
        }
        savedSpeedsBySongId.remove(songId)
        if (scopedSongId == songId) scopedSongId = null
        return null
    }

    /**
     * Records a speed change while [currentSongId] plays. Returns true when the change belongs
     * to that song only, false when it changes the default speed.
     */
    fun onSpeedChanged(currentSongId: String?, speed: Float): Boolean {
        val songId = currentSongId?.takeIf { it.isNotBlank() } ?: return false
        if (scopedSongId != songId || !savedSpeedsBySongId.containsKey(songId)) return false
        savedSpeedsBySongId[songId] = speed
        return true
    }

    /** Returns the saved speed of the song now playing, or null when it follows the default. */
    fun onCurrentSongChanged(currentSongId: String?): Float? {
        val songId = currentSongId?.takeIf { it.isNotBlank() }
        val savedSpeed = songId?.let(savedSpeedsBySongId::get)
        scopedSongId = if (savedSpeed != null) songId else null
        return savedSpeed
    }

    /**
     * Reconciles local scope state with an active override reported by `MusicService`
     * (for example, after `PlayerViewModel` is recreated while a scoped track is still playing).
     */
    fun syncFromService(
        serviceSongId: String?,
        serviceSpeed: Float?,
        currentSongId: String?,
    ): Float? {
        val activeSongId = serviceSongId?.takeIf { it.isNotBlank() }
        if (activeSongId != null && serviceSpeed != null) {
            savedSpeedsBySongId[activeSongId] = serviceSpeed
            scopedSongId = activeSongId
            return if (currentSongId == null || currentSongId == activeSongId) serviceSpeed else null
        }
        val songId = currentSongId?.takeIf { it.isNotBlank() }
        if (songId != null && scopedSongId == songId) {
            savedSpeedsBySongId.remove(songId)
            scopedSongId = null
        } else if (songId == null) {
            scopedSongId = null
        }
        return null
    }
}
