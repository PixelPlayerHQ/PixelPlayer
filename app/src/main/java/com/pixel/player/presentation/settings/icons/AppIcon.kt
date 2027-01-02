package com.pixel.player.presentation.settings.icons

import android.app.Activity
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import com.pixel.player.R

/**
 * A launcher icon the user can pick. Each one is an `activity-alias` in AndroidManifest.xml
 * ([className]) targeting [IconLauncherActivity]; exactly one alias is enabled at a time.
 *
 * The manifest enables [DEFAULT] and disables the rest. Never rename or remove an alias once
 * it has shipped: PackageManager keeps the explicit state it was given, so dropping the alias
 * a user picked would leave the default explicitly disabled and the app with no launcher entry.
 *
 * [iconRes] is the alias's adaptive icon; [backgroundRes] and [foregroundRes] are its layers,
 * drawn by the picker (drawables, or mipmaps for the default icon's bitmap layers).
 */
enum class AppIcon(
    val className: String,
    @StringRes val labelRes: Int,
    val iconRes: Int,
    val backgroundRes: Int,
    val foregroundRes: Int,
) {
    DEFAULT(
        className = "com.pixel.player.AppIconDefault",
        labelRes = R.string.app_icon_default,
        iconRes = R.mipmap.ic_launcher,
        backgroundRes = R.mipmap.ic_launcher_background,
        foregroundRes = R.mipmap.ic_launcher_foreground,
    ),
    MONOCHROME(
        className = "com.pixel.player.AppIconMonochrome",
        labelRes = R.string.app_icon_monochrome,
        iconRes = R.mipmap.ic_launcher_monochrome,
        backgroundRes = R.drawable.ic_launcher_monochrome_background,
        foregroundRes = R.drawable.ic_launcher_monochrome_foreground,
    ),
    MIDNIGHT(
        className = "com.pixel.player.AppIconMidnight",
        labelRes = R.string.app_icon_midnight,
        iconRes = R.mipmap.ic_launcher_midnight,
        backgroundRes = R.drawable.ic_launcher_midnight_background,
        foregroundRes = R.drawable.ic_launcher_midnight_foreground,
    ),
    AMOLED(
        className = "com.pixel.player.AppIconAmoled",
        labelRes = R.string.app_icon_amoled,
        iconRes = R.mipmap.ic_launcher_amoled,
        backgroundRes = R.drawable.ic_launcher_amoled_background,
        foregroundRes = R.drawable.ic_launcher_amoled_foreground,
    ),
    RETRO(
        className = "com.pixel.player.AppIconRetro",
        labelRes = R.string.app_icon_retro,
        iconRes = R.mipmap.ic_launcher_retro,
        backgroundRes = R.drawable.ic_launcher_retro_background,
        foregroundRes = R.drawable.ic_launcher_retro_foreground,
    ),
    VINYL(
        className = "com.pixel.player.AppIconVinyl",
        labelRes = R.string.app_icon_vinyl,
        iconRes = R.mipmap.ic_launcher_vinyl,
        backgroundRes = R.drawable.ic_launcher_vinyl_background,
        foregroundRes = R.drawable.ic_launcher_vinyl_foreground,
    ),
    STICKER(
        className = "com.pixel.player.AppIconSticker",
        labelRes = R.string.app_icon_sticker,
        iconRes = R.mipmap.ic_launcher_sticker,
        backgroundRes = R.drawable.ic_launcher_sticker_background,
        foregroundRes = R.drawable.ic_launcher_sticker_foreground,
    );

    /** Whether the manifest declares this alias enabled. */
    val enabledInManifest: Boolean get() = this == DEFAULT

    /**
     * Recents draws the task root's icon, and the root is always MainActivity (the default
     * icon); point the task description at this icon instead. Android 13+ only, where a
     * resource icon can be set without a deprecated constructor.
     */
    fun showInRecents(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        activity.setTaskDescription(ActivityManager.TaskDescription.Builder().setIcon(iconRes).build())
    }
}

/**
 * The icon the launcher currently shows, given each alias's
 * [PackageManager.getComponentEnabledSetting] value. `COMPONENT_ENABLED_STATE_DEFAULT` means
 * the manifest's value. If several aliases are somehow enabled, the first alternate wins: the
 * default is only reported when no alternate is on.
 */
internal fun resolveAppIcon(stateOf: (AppIcon) -> Int): AppIcon {
    fun isEnabled(icon: AppIcon): Boolean = when (stateOf(icon)) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon.enabledInManifest
        else -> false
    }
    return AppIcon.entries.firstOrNull { !it.enabledInManifest && isEnabled(it) } ?: AppIcon.DEFAULT
}

/**
 * Component states that make [selected] the only launcher entry, in the order to apply them:
 * the selected alias comes first so the app never has zero launcher activities between calls.
 * Aliases go back to `COMPONENT_ENABLED_STATE_DEFAULT` wherever the manifest value is already
 * the wanted one, so picking the default restores the install-time state.
 */
internal fun appIconComponentStates(selected: AppIcon): List<Pair<AppIcon, Int>> {
    fun stateFor(icon: AppIcon): Int {
        val wantEnabled = icon == selected
        return when {
            wantEnabled == icon.enabledInManifest -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            wantEnabled -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
    }
    return (listOf(selected) + AppIcon.entries.filter { it != selected }).map { it to stateFor(it) }
}
