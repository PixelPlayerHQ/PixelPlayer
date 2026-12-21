package com.lostf1sh.pixelplayeross.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.lostf1sh.pixelplayeross.R

/** The progress notification a long Navidrome / Subsonic sync runs in the foreground with. */
internal object NavidromeSyncNotification {
    private const val CHANNEL_ID = "navidrome_sync"
    private const val NOTIFICATION_ID = 0x5570

    fun foregroundInfo(context: Context, message: String?, fraction: Float?): ForegroundInfo {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.navidrome_sync_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(context.getString(R.string.navidrome_sync_notification_title))
            .setContentText(message)
            .setProgress(PROGRESS_MAX, ((fraction ?: 0f) * PROGRESS_MAX).toInt(), fraction == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private const val PROGRESS_MAX = 100
}
