package com.pixel.player.video

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.pixel.player.R

/** Keeps a video's sound playing, with its media controls, while the player is off screen. */
@OptIn(UnstableApi::class)
class VideoAudioService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId("video_audio")
                .setChannelName(R.string.video_audio_only)
                .build()
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = current
        if (session == null) stopSelf() else if (!isSessionAdded(session)) addSession(session)
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    override fun onTaskRemoved(rootIntent: Intent?) {
        current?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        // The player's activity owns the session and releases it.
        sessions.toList().forEach(::removeSession)
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 4201

        /** The session of the player whose sound goes on, set by its activity. */
        var current: MediaSession? = null
    }
}
