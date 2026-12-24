package com.pixel.player.data.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.PlaybackPendingIntentBuilder
import com.pixel.player.PixelPlayerApplication
import com.pixel.player.R

/**
 * Offers to play what Android kept from starting. Since Android 17 a foreground service that an
 * automation app or a Bluetooth connection starts in the background gets no audio focus, unless
 * the user had a hand in it, and tapping a notification counts as that.
 */
internal class PlaybackStartRefusedNotification(private val context: Context) {

    /** True at first: one from before the process died may still be there. */
    private var mayBeShown = true

    @OptIn(UnstableApi::class)
    @SuppressLint("MissingPermission") // Checked in canPost.
    fun show() {
        if (!canPost()) return
        // The key that a headset sends, so that a closed app also brings its saved queue back.
        val play = PlaybackPendingIntentBuilder(context, Player.COMMAND_PLAY_PAUSE, MusicService::class.java)
            .setStartAsForegroundService(true)
            .build()
        val notification = NotificationCompat.Builder(context, PixelPlayerApplication.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(context.getString(R.string.playback_start_refused_title))
            .setContentText(context.getString(R.string.playback_start_refused_text))
            .setContentIntent(play)
            .setAutoCancel(true)
            .build()
        mayBeShown = true
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun cancel() {
        if (!mayBeShown) return
        mayBeShown = false
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun canPost(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private companion object {
        const val NOTIFICATION_ID = 0x5171
    }
}
