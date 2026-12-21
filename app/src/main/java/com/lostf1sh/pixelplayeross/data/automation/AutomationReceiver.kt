package com.lostf1sh.pixelplayeross.data.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.AutoPlayStarter
import com.lostf1sh.pixelplayeross.data.service.AutoPlayTrigger
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Playback commands from automation apps (Tasker, Automate, MacroDroid); docs/automation.md
 * lists them. Exported without a permission because those apps cannot hold a custom one, so
 * the user's opt-in ("Allow automation apps" in Playback settings) is the gate: while it is off
 * every broadcast is dropped. Malformed commands are dropped too ([AutomationCommand.parse]).
 *
 * Valid commands start [com.lostf1sh.pixelplayeross.data.service.MusicService] the way the
 * Bluetooth auto play does ([AutoPlayStarter]), which handles Android 12+ background start rules.
 */
class AutomationReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AutomationEntryPoint {
        fun userPreferencesRepository(): UserPreferencesRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        val command = AutomationCommand.fromIntent(intent.action, intent.extras)
        if (command == null) {
            Timber.tag(TAG).w("Ignored automation broadcast %s: unknown action or invalid extras", intent.action)
            return
        }
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        scope.launch {
            try {
                val allowed = EntryPointAccessors
                    .fromApplication(appContext, AutomationEntryPoint::class.java)
                    .userPreferencesRepository()
                    .allowAutomationAppsFlow
                    .first()
                if (allowed) {
                    AutoPlayStarter.start(appContext, AutoPlayTrigger.AUTOMATION, command.toBundle())
                } else {
                    Timber.tag(TAG).i("Ignored %s: automation apps are not allowed", command.action)
                }
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Automation command failed")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "Automation"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
