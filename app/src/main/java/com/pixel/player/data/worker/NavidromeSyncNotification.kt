package com.pixel.player.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.pixel.player.R

/**
 * The progress notifications long Navidrome / Subsonic syncs run in the foreground with, one per
 * account, since several servers can sync at once.
 */
internal object NavidromeSyncNotification {
    private const val CHANNEL_ID = "navidrome_sync"
    private const val NOTIFICATION_ID_BASE = 0x5570_0000

    fun foregroundInfo(
        context: Context,
        accountId: String,
        serverName: String,
        message: String?,
        fraction: Float?
    ): ForegroundInfo {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.navidrome_sync_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(context.getString(R.string.navidrome_sync_notification_title, serverName))
            .setContentText(message)
            .setProgress(PROGRESS_MAX, ((fraction ?: 0f) * PROGRESS_MAX).toInt(), fraction == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val notificationId = NOTIFICATION_ID_BASE or (accountId.hashCode() and 0xFFFF)
        return ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private const val PROGRESS_MAX = 100
}
