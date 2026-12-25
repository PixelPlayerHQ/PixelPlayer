package com.pixel.player.data.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pixel.player.MainActivity
import com.pixel.player.R
import com.pixel.player.data.service.SleepTimerSession.Timer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Date

/**
 * Shows a running duration sleep timer as its own ongoing notification, separate from the
 * MediaStyle playback one.
 *
 * On Android 16+ it asks to be promoted to a Live Update: ongoing, titled, no custom views,
 * not colorized, ProgressStyle, on a channel above IMPORTANCE_MIN, with POST_PROMOTED_NOTIFICATIONS
 * declared. The status chip then counts down through the chronometer. Older versions, or a user
 * who turned Live Updates off, get the same notification unpromoted.
 *
 * A notification the user swiped away stays gone until the timer changes (pause, resume,
 * extend or a new timer).
 */
internal class SleepTimerNotifier(
    private val context: Context,
    private val session: SleepTimerSession,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null
    private var dismissedTimer: Timer.Duration? = null

    fun attach() {
        job?.cancel()
        job = scope.launch {
            session.timer.collectLatest { timer ->
                val duration = timer as? Timer.Duration
                if (duration == null) {
                    dismissedTimer = null
                    cancel()
                    return@collectLatest
                }
                if (duration == dismissedTimer) return@collectLatest
                dismissedTimer = null
                // The chronometer counts by itself; only the progress bar needs a refresh.
                while (duration != dismissedTimer) {
                    post(duration)
                    if (duration.isPaused) break
                    val remaining = duration.remainingMillis(System.currentTimeMillis())
                    if (remaining <= 0L) break
                    delay(remaining.coerceAtMost(PROGRESS_REFRESH_MS))
                }
            }
        }
    }

    /** The user swiped the notification away. */
    fun onDismissed() {
        dismissedTimer = session.timer.value as? Timer.Duration
    }

    fun release() {
        job?.cancel()
        job = null
        cancel()
    }

    private fun cancel() = removeNotification(context)

    @SuppressLint("MissingPermission") // Checked in canPost.
    private fun post(timer: Timer.Duration) {
        if (!canPost()) return
        val now = System.currentTimeMillis()
        val remaining = timer.remainingMillis(now)
        val totalSeconds = (timer.totalMillis / 1000L).toInt().coerceAtLeast(1)
        val elapsedSeconds = ((timer.totalMillis - remaining) / 1000L).toInt().coerceIn(0, totalSeconds)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.rounded_timer_24)
            .setContentTitle(context.getString(R.string.sleep_timer_notification_title))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPlayer())
            .setDeleteIntent(command(SleepTimerCommands.ACTION_DISMISSED))
            .setRequestPromotedOngoing(true)
            .setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(totalSeconds)))
                    .setProgress(elapsedSeconds)
                    .setStyledByProgress(false)
            )

        if (timer.isPaused) {
            builder
                .setContentText(
                    context.getString(
                        R.string.sleep_timer_notification_paused,
                        SleepTimerFormat.clock(remaining)
                    )
                )
                .setShowWhen(false)
                .setShortCriticalText(context.getString(R.string.sleep_timer_notification_paused_chip))
                .addAction(
                    R.drawable.rounded_play_arrow_24,
                    context.getString(R.string.sleep_timer_action_resume),
                    command(SleepTimerCommands.ACTION_RESUME)
                )
        } else {
            builder
                .setContentText(
                    context.getString(
                        R.string.sleep_timer_notification_running,
                        DateFormat.getTimeFormat(context).format(Date(timer.endsAtMillis))
                    )
                )
                .setWhen(timer.endsAtMillis)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(
                    R.drawable.rounded_pause_24,
                    context.getString(R.string.sleep_timer_action_pause),
                    command(SleepTimerCommands.ACTION_PAUSE)
                )
        }
        builder
            .addAction(
                R.drawable.rounded_timer_24,
                context.getString(R.string.sleep_timer_action_extend, SleepTimerCommands.EXTEND_STEP_MINUTES),
                command(SleepTimerCommands.ACTION_EXTEND, SleepTimerCommands.EXTEND_STEP_MINUTES)
            )
            .addAction(
                R.drawable.rounded_close_24,
                context.getString(R.string.sleep_timer_action_cancel),
                command(SleepTimerCommands.ACTION_CANCEL)
            )

        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && !manager.canPostPromotedNotifications()) {
            Timber.tag(TAG).d("Live Updates are off for this app; posting a regular notification")
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }

    private fun command(action: String, minutes: Int = 0): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        SleepTimerCommands.broadcastIntent(context, action, minutes),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openPlayer(): PendingIntent = PendingIntent.getActivity(
        context,
        NOTIFICATION_ID,
        Intent(context, MainActivity::class.java)
            .setAction(OPEN_PLAYER_ACTION)
            .putExtra(EXTRA_SHOW_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun canPost(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.sleep_timer_notification_channel),
                    // Not MIN: a MIN channel can't carry a Live Update. The posts are silent.
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    companion object {
        private const val TAG = "SleepTimerNotifier"
        private const val CHANNEL_ID = "sleep_timer"
        private const val NOTIFICATION_ID = 0x5170
        private const val PROGRESS_REFRESH_MS = 30_000L
        private const val OPEN_PLAYER_ACTION = "com.pixel.player.action.OPEN_PLAYER"
        private const val EXTRA_SHOW_PLAYER = "ACTION_SHOW_PLAYER"

        /** Also for one that a killed process left behind, with no timer to it any more. */
        fun removeNotification(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
