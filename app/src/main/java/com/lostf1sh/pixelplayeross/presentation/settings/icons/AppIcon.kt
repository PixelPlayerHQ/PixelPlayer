package com.lostf1sh.pixelplayeross.presentation.settings.icons

import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.lostf1sh.pixelplayeross.R

/**
 * A launcher icon the user can pick. Each one is an `activity-alias` in AndroidManifest.xml
 * ([className]) targeting [IconLauncherActivity]; exactly one alias is enabled at a time.
 *
 * The manifest enables [DEFAULT] and disables the rest. Never rename or remove an alias once
 * it has shipped: PackageManager keeps the explicit state it was given, so dropping the alias
 * a user picked would leave the default explicitly disabled and the app with no launcher entry.
 *
 * [backgroundRes] and [foregroundRes] are the adaptive icon's layers, drawn by the picker
 * (drawables, or mipmaps for the default icon's bitmap layers).
 */
enum class AppIcon(
    val className: String,
    @StringRes val labelRes: Int,
    val backgroundRes: Int,
    val foregroundRes: Int,
) {
    DEFAULT(
        className = "com.lostf1sh.pixelplayeross.AppIconDefault",
        labelRes = R.string.app_icon_default,
        backgroundRes = R.mipmap.ic_launcher_background,
        foregroundRes = R.mipmap.ic_launcher_foreground,
    ),
    MONOCHROME(
        className = "com.lostf1sh.pixelplayeross.AppIconMonochrome",
        labelRes = R.string.app_icon_monochrome,
        backgroundRes = R.drawable.ic_launcher_monochrome_background,
        foregroundRes = R.drawable.ic_launcher_monochrome_foreground,
    ),
    MIDNIGHT(
        className = "com.lostf1sh.pixelplayeross.AppIconMidnight",
        labelRes = R.string.app_icon_midnight,
        backgroundRes = R.drawable.ic_launcher_midnight_background,
        foregroundRes = R.drawable.ic_launcher_midnight_foreground,
    ),
    AMOLED(
        className = "com.lostf1sh.pixelplayeross.AppIconAmoled",
        labelRes = R.string.app_icon_amoled,
        backgroundRes = R.drawable.ic_launcher_amoled_background,
        foregroundRes = R.drawable.ic_launcher_amoled_foreground,
    ),
    RETRO(
        className = "com.lostf1sh.pixelplayeross.AppIconRetro",
        labelRes = R.string.app_icon_retro,
        backgroundRes = R.drawable.ic_launcher_retro_background,
        foregroundRes = R.drawable.ic_launcher_retro_foreground,
    ),
    VINYL(
        className = "com.lostf1sh.pixelplayeross.AppIconVinyl",
        labelRes = R.string.app_icon_vinyl,
        backgroundRes = R.drawable.ic_launcher_vinyl_background,
        foregroundRes = R.drawable.ic_launcher_vinyl_foreground,
    );

    /** Whether the manifest declares this alias enabled. */
    val enabledInManifest: Boolean get() = this == DEFAULT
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
