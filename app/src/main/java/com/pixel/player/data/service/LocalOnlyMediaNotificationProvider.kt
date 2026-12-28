package com.pixel.player.data.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import timber.log.Timber

/**
 * Wraps Media3's default provider and marks playback notifications as local-only.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class LocalOnlyMediaNotificationProvider(
    private val context: Context,
    private val delegate: DefaultMediaNotificationProvider = DisplayTitleNotificationProvider(context),
) : MediaNotification.Provider {

    fun setSmallIcon(iconResId: Int) {
        delegate.setSmallIcon(iconResId)
    }

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        callback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val notification = delegate.createNotification(
            mediaSession,
            customLayout,
            actionFactory,
        ) { updated -> showUpdated(updated.localOnly(), callback) }
        return notification.localOnly()
    }

    /**
     * The cover arrives after the notification, and Media3 then brings the service to the
     * foreground again. Android can refuse that to an app in the background, and unlike the first
     * time Media3 lets the exception through to the main thread. The player keeps its controls as
     * a plain notification.
     */
    private fun showUpdated(updated: MediaNotification, callback: MediaNotification.Provider.Callback) {
        try {
            callback.onNotificationChanged(updated)
        } catch (refused: IllegalStateException) {
            Timber.tag("MediaNotification").w(refused, "The service could not go to the foreground")
            context.getSystemService(NotificationManager::class.java)
                .notify(updated.notificationId, updated.notification)
        }
    }

    private fun MediaNotification.localOnly(): MediaNotification {
        val localOnlyNotification = runCatching {
            Notification.Builder.recoverBuilder(context, notification)
                .setLocalOnly(true)
                .build()
        }.getOrElse {
            notification
        }
        return MediaNotification(notificationId, localOnlyNotification)
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle,
    ): Boolean = delegate.handleCustomCommand(session, action, extras)

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        delegate.getNotificationChannelInfo()
}

/** Titles the notification like the lock screen, which prefers the display title: the chapter's name. */
@androidx.annotation.OptIn(UnstableApi::class)
private class DisplayTitleNotificationProvider(context: Context) : DefaultMediaNotificationProvider(context) {
    override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? =
        metadata.displayTitle ?: super.getNotificationContentTitle(metadata)
}
