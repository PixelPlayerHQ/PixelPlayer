package com.pixel.player.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.BulkTagEditProgress

/** The progress notification a bulk tag edit runs in the foreground with. */
internal object BulkTagEditNotification {
    private const val CHANNEL_ID = "bulk_tag_edit"
    private const val NOTIFICATION_ID = 0x7A65

    /** Without [progress] the edit is already over, and the notification goes away again. */
    fun foregroundInfo(context: Context, progress: BulkTagEditProgress?): ForegroundInfo {
        val channelName = context.getString(R.string.bulk_tag_edit_notification_channel)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, channelName, NotificationManager.IMPORTANCE_LOW)
        )
        val title = progress
            ?.let { context.getString(R.string.bulk_tag_edit_progress, it.current, it.total) }
            ?: channelName
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(title)
            .setProgress(progress?.total ?: 0, progress?.let { it.current - 1 } ?: 0, progress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
