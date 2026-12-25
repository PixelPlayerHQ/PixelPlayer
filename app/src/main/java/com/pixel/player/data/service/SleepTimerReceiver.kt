package com.pixel.player.data.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
                    // The timer ended with the service.
                    SleepTimerNotifier.removeNotification(appContext)
                }
            }
            null, MusicService.ACTION_SLEEP_TIMER_EXPIRED -> {
                Timber.tag(TAG).d("Sleep timer backstop alarm received")
                session.dispatchCommand(MusicService.ACTION_SLEEP_TIMER_EXPIRED)
            }
            else -> Timber.tag(TAG).w("Ignored unexpected sleep timer broadcast %s", action)
        }
    }

    private companion object {
        const val TAG = "SleepTimerReceiver"
    }
}
