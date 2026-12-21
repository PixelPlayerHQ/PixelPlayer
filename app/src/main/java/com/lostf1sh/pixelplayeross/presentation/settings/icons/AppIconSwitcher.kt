package com.lostf1sh.pixelplayeross.presentation.settings.icons

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.utils.AppShortcutManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads and changes which [AppIcon] alias is the app's launcher entry.
 *
 * The aliases target [IconLauncherActivity], not MainActivity, so the app's task is always
 * rooted in MainActivity. Disabling the alias that started a task makes the system finish that
 * task; with the trampoline in between, switching icons from Settings leaves the user where
 * they are. Every other entry point (notifications, widgets, tiles, shortcuts, Android Auto,
 * media buttons) names MainActivity or a service directly and is unaffected by the switch.
 *
 * [apply] does binder IPC; call it off the main thread.
 */
@Singleton
class AppIconSwitcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appShortcutManager: AppShortcutManager,
    private val userPreferencesRepository: UserPreferencesRepository,
) {
    private val packageManager: PackageManager get() = context.packageManager

    suspend fun current(): AppIcon = withContext(Dispatchers.IO) {
        resolveAppIcon { icon -> packageManager.getComponentEnabledSetting(componentOf(icon)) }
    }

    suspend fun apply(icon: AppIcon) {
        val states = appIconComponentStates(icon)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // One atomic call: launchers see a single package change.
            packageManager.setComponentEnabledSettings(
                states.map { (alias, state) ->
                    PackageManager.ComponentEnabledSetting(
                        componentOf(alias),
                        state,
                        PackageManager.DONT_KILL_APP
                    )
                }
            )
        } else {
            // Selected alias first, so there is always at least one launcher entry.
            states.forEach { (alias, state) ->
                packageManager.setComponentEnabledSetting(
                    componentOf(alias),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
        Timber.d("App icon switched to %s", icon)
        republishDynamicShortcuts()
    }

    /**
     * A dynamic shortcut published without an explicit activity is bound to the launcher alias
     * enabled at that moment, and the system deletes it when that alias is disabled. Publish
     * it again so it binds to the new alias.
     */
    private suspend fun republishDynamicShortcuts() {
        val playlistId = userPreferencesRepository.lastPlaylistIdFlow.first() ?: return
        val playlistName = userPreferencesRepository.lastPlaylistNameFlow.first() ?: return
        appShortcutManager.updateLastPlaylistShortcut(playlistId, playlistName)
    }

    private fun componentOf(icon: AppIcon) = ComponentName(context.packageName, icon.className)
}
