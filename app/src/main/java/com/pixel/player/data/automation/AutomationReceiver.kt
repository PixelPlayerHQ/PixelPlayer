package com.pixel.player.data.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.AutoPlayStarter
import com.pixel.player.data.service.AutoPlayTrigger
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Playback commands from automation apps (Tasker, Automate, MacroDroid); docs/automation.md
 * lists them. Exported without a permission because those apps cannot hold a custom one, so
 * the user's opt-in ("Allow automation apps" in Playback settings) is the gate: while it is off
 * every broadcast is dropped. Malformed commands are dropped too ([AutomationCommand.parse]).
 *
 * Valid commands start [com.pixel.player.data.service.MusicService] the way the
 * Bluetooth auto play does ([AutoPlayStarter]), which handles Android 12+ background start rules.
 */
class AutomationReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AutomationEntryPoint {
        fun userPreferencesRepository(): UserPreferencesRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == null || action !in AutomationCommand.ACTIONS) {
            Timber.tag(TAG).w("Ignored automation broadcast %s: unknown action", action)
            return
        }
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        // Waits for its turn before leaving this thread, so commands reach the service in the
        // order they were sent.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            commandOrder.withLock {
                withContext(Dispatchers.IO) { forward(appContext, action, intent, pendingResult) }
            }
        }
    }

    private suspend fun forward(
        appContext: Context,
        action: String,
        intent: Intent,
        pendingResult: PendingResult,
    ) {
        try {
            val allowed = EntryPointAccessors
                .fromApplication(appContext, AutomationEntryPoint::class.java)
                .userPreferencesRepository()
                .allowAutomationAppsFlow
                .first()
            if (!allowed) {
                Timber.tag(TAG).i("Ignored %s: automation apps are not allowed", action)
                return
            }
            // Unparcel untrusted extras only after confirming opt-in and inside try/catch
            // so a crafted Parcelable can never crash the app.
            val command = AutomationCommand.fromIntent(action, intent.extras)
            if (command == null) {
                Timber.tag(TAG).w("Ignored automation broadcast %s: invalid extras", action)
                return
            }
            AutoPlayStarter.start(appContext, AutoPlayTrigger.AUTOMATION, command.toBundle())
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Automation command failed")
        } finally {
            pendingResult.finish()
        }
    }

    private companion object {
        const val TAG = "Automation"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val commandOrder = Mutex()
    }
}
