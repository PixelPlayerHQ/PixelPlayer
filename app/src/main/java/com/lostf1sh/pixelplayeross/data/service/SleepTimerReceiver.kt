package com.lostf1sh.pixelplayeross.data.service

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import timber.log.Timber

/**
 * Non-exported receiver for internal sleep-timer broadcasts: backstop expiry alarms and
 * [SleepTimerNotifier] notification actions/dismissals. Dispatches directly in-process via
 * [SleepTimerSession] so actions still work when playback is paused (backgrounded) and without
 * accepting unauthenticated sleep-timer commands on exported [MusicService.onStartCommand].
 */
class SleepTimerReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SleepTimerEntryPoint {
        fun sleepTimerSession(): SleepTimerSession
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val appContext = context.applicationContext
        val session = EntryPointAccessors
            .fromApplication(appContext, SleepTimerEntryPoint::class.java)
            .sleepTimerSession()

        when (action) {
            SleepTimerCommands.ACTION_DISMISSED -> {
                session.dispatchDismissed()
            }
            in SleepTimerCommands.ACTIONS -> {
                val minutes = intent.getIntExtra(SleepTimerCommands.EXTRA_MINUTES, 0)
                if (!session.dispatchCommand(action!!, minutes)) {
                    dispatchThroughSession(appContext, action, minutes)
                }
            }
            null, MusicService.ACTION_SLEEP_TIMER_EXPIRED -> {
                Timber.tag(TAG).d("Sleep timer backstop alarm received")
                session.dispatchCommand(MusicService.ACTION_SLEEP_TIMER_EXPIRED)
            }
            else -> Timber.tag(TAG).w("Ignored unexpected sleep timer broadcast %s", action)
        }
    }

    internal companion object {
        private const val TAG = "SleepTimerReceiver"

        /**
         * Sends a privileged sleep-timer custom command through MediaSession when [MusicService]
         * is not yet running in-process (e.g., cold Quick Settings tile tap).
         */
        fun dispatchThroughSession(context: Context, command: String, minutes: Int = 0) {
            val appContext = context.applicationContext
            val token = SessionToken(appContext, ComponentName(appContext, MusicService::class.java))
            val future = MediaController.Builder(appContext, token)
                .setApplicationLooper(Looper.getMainLooper())
                .buildAsync()
            val mainExecutor = ContextCompat.getMainExecutor(appContext)
            future.addListener({
                val controller = runCatching { future.get() }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Could not connect to MusicService for sleep timer command %s", command)
                    return@addListener
                }
                val args = Bundle().apply {
                    putString(MusicNotificationProvider.EXTRA_SLEEP_TIMER_COMMAND, command)
                    putInt(SleepTimerCommands.EXTRA_MINUTES, minutes)
                }
                val result = controller.sendCustomCommand(
                    SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_SLEEP_TIMER_CONTROL, Bundle.EMPTY),
                    args,
                )
                result.addListener({ controller.release() }, mainExecutor)
            }, mainExecutor)
        }
    }
}
