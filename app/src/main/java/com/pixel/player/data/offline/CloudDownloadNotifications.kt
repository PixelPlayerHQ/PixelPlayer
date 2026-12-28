package com.pixel.player.data.offline

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.pixel.player.MainActivity
import com.pixel.player.MainActivityIntentContract
import com.pixel.player.R

/** Notifications of offline downloads. A tap on any of them opens the Downloads screen. */
internal object CloudDownloadNotifications {
    private const val CHANNEL_ID = "cloud_download_results"
    private const val SUCCESS_ID = 0x5560
    private const val FAILURE_ID = 0x5561
    private const val WAITING_ID = 0x5562
    private const val MOVE_ID = 0x5563

    /** Long downloads run at the same time, so each has its own progress notification. */
    private const val PROGRESS_ID_BASE = 0x5580_0000

    fun showSaved(context: Context, trackTitle: String, @StringRes result: Int, failed: Boolean) = post(
        context,
        if (failed) FAILURE_ID else SUCCESS_ID,
        title = context.getString(result),
        text = titleOrUnknown(context, trackTitle)
    )

    /** One notification for all failures: [failedCount] downloads are marked as failed by now. */
    fun showFailed(context: Context, trackTitle: String, failedCount: Int) = post(
        context,
        FAILURE_ID,
        title = if (failedCount > 1) {
            context.resources.getQuantityString(R.plurals.cloud_downloads_failed_count, failedCount, failedCount)
        } else {
            context.getString(R.string.cloud_downloads_failed_fallback)
        },
        text = titleOrUnknown(context, trackTitle)
    )

    /** The queue stands still until the user makes room. */
    fun showWaitingForSpace(context: Context) = post(
        context,
        WAITING_ID,
        title = context.getString(R.string.cloud_download_error_no_space),
        text = context.getString(R.string.cloud_downloads_waiting_for_space)
    )

    fun dismissWaitingForSpace(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(WAITING_ID)
    }

    /** Lets a long download run in the foreground; [percent] is null while its size is unknown. */
    fun progress(context: Context, downloadId: String, trackTitle: String, percent: Int?): ForegroundInfo {
        createChannel(context, context.getSystemService(NotificationManager::class.java))
        val notification = builder(context)
            .setContentTitle(titleOrUnknown(context, trackTitle))
            .setContentText(context.getString(R.string.cloud_downloading))
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(
            PROGRESS_ID_BASE or (downloadId.hashCode() and 0xFFFF),
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    /** Lets a long move of downloads to another location run in the foreground. */
    fun moving(context: Context, progress: DownloadMoveProgress): ForegroundInfo {
        createChannel(context, context.getSystemService(NotificationManager::class.java))
        val percent = progress.fraction?.let { (it * 100).toInt() }
        val notification = builder(context)
            .setContentTitle(context.getString(R.string.download_location_moving))
            .setContentText(
                context.getString(R.string.download_location_move_progress, progress.movedFiles, progress.totalFiles)
            )
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(MOVE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun post(context: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context, manager)
        val notification = builder(context)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, notification) }
    }

    private fun createChannel(context: Context, manager: NotificationManager) = manager.createNotificationChannel(
        NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.cloud_downloads_title),
            NotificationManager.IMPORTANCE_LOW
        )
    )

    private fun builder(context: Context) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.monochrome_player)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setOnlyAlertOnce(true)
        .setContentIntent(openDownloads(context))

    private fun openDownloads(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        SUCCESS_ID,
        Intent(context, MainActivity::class.java)
            .setAction(MainActivityIntentContract.ACTION_OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun titleOrUnknown(context: Context, trackTitle: String): String =
        trackTitle.ifBlank { context.getString(R.string.cloud_downloads_unknown_track) }
}
