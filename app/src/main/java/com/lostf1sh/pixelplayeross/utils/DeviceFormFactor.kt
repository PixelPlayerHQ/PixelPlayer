package com.lostf1sh.pixelplayeross.utils

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.annotation.StringRes
import com.lostf1sh.pixelplayeross.R

/** What kind of device the app runs on, as far as naming it to the user goes. */
enum class DeviceFormFactor { Phone, Tablet, Other }

/** Smallest screen width at which Android treats a display as a tablet. */
private const val TabletSmallestWidthDp = 600

/**
 * TVs, cars, watches, headsets and desktops are "devices"; foldables stay phones even unfolded;
 * any other large screen is a tablet.
 */
internal fun deviceFormFactor(
    uiModeType: Int,
    smallestScreenWidthDp: Int,
    hasHinge: Boolean,
    isPc: Boolean
): DeviceFormFactor = when {
    isPc || uiModeType in NonHandheldUiModes -> DeviceFormFactor.Other
    hasHinge || smallestScreenWidthDp < TabletSmallestWidthDp -> DeviceFormFactor.Phone
    else -> DeviceFormFactor.Tablet
}

private val NonHandheldUiModes = setOf(
    Configuration.UI_MODE_TYPE_TELEVISION,
    Configuration.UI_MODE_TYPE_CAR,
    Configuration.UI_MODE_TYPE_WATCH,
    Configuration.UI_MODE_TYPE_VR_HEADSET
)

fun Context.deviceFormFactor(): DeviceFormFactor = deviceFormFactor(
    uiModeType = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK,
    smallestScreenWidthDp = resources.configuration.smallestScreenWidthDp,
    hasHinge = packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE),
    isPc = packageManager.hasSystemFeature(PackageManager.FEATURE_PC)
)

/** Label of the built-in speaker output: "This phone", "This tablet" or "This device". */
@get:StringRes
val DeviceFormFactor.builtInOutputLabel: Int
    get() = when (this) {
        DeviceFormFactor.Phone -> R.string.player_audio_output_this_phone
        DeviceFormFactor.Tablet -> R.string.player_audio_output_this_tablet
        DeviceFormFactor.Other -> R.string.player_audio_output_this_device
    }
