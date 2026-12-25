package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.pixel.player.R
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.utils.builtInOutputLabel
import com.pixel.player.utils.deviceFormFactor
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Kind of local audio output, used for icons and labels in the output picker. */
enum class AudioOutputKind { PhoneSpeaker, Wired, Usb, Bluetooth, HearingAid, Other }

data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val kind: AudioOutputKind,
    /** Where playback is currently heard (explicit choice or the system's route). */
    val isActive: Boolean,
)

/**
 * Lists the audio outputs currently connected to the phone and lets the user send playback
 * to one of them without leaving the app.
 *
 * Routing uses ExoPlayer's preferred audio device (applied to both crossfade players and to
 * rebuilt players by [DualPlayerEngine]), so it only affects this app, like the per-app output
 * picker in the system media controls. Picking the device Android would route to anyway clears
 * the preference, so the app keeps following the system (e.g. when headphones reconnect).
 * Connecting devices that are paired but not connected is left to the system output switcher
 * or Bluetooth settings, which the picker links to.
 */
@Singleton
class AudioOutputStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: DualPlayerEngine,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _outputs = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    val outputs: StateFlow<List<AudioOutputDevice>> = _outputs.asStateFlow()

    private var preferredDeviceId: Int? = null
    private var pickerActive = false
    private var callbackRegistered = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            // A chosen output that goes away (headphones unplugged, BT off) hands playback
            // back to the system route instead of pointing at a dead device. One Android now
            // routes to by itself no longer needs the choice either, which would keep playback
            // there when headphones are connected again. Not checked for added devices:
            // registering the callback reports the ones already connected as added.
            val devices = mediaOutputs()
            val preferred = devices.firstOrNull { it.id == preferredDeviceId }
            if (preferred == null || isSystemRoute(preferred, devices)) clearPreferredDevice()
            refresh()
        }
    }

    init {
        // The player's output chip names the right device from its first frame.
        refresh()
    }

    /** Starts tracking devices while the picker is open; cheap to call repeatedly. */
    fun start() {
        pickerActive = true
        updateDeviceCallback()
        refresh()
    }

    fun stop() {
        pickerActive = false
        updateDeviceCallback()
    }

    fun select(deviceId: Int) {
        val devices = mediaOutputs()
        val device = devices.firstOrNull { it.id == deviceId } ?: return
        if (isSystemRoute(device, devices)) {
            clearPreferredDevice()
        } else {
            preferredDeviceId = device.id
            engine.setPreferredAudioDevice(device)
            updateDeviceCallback()
        }
        refresh()
    }

    private fun refresh() {
        val devices = mediaOutputs()
        val preferred = devices.firstOrNull { it.id == preferredDeviceId }
        if (preferredDeviceId != null && preferred == null) {
            clearPreferredDevice()
        }
        val active = preferred
            ?: systemMediaRoute()?.let { route -> devices.firstOrNull { sameEndpoint(it, route) } }
            ?: devices.maxByOrNull { it.routePriority() }
        _outputs.value = devices
            .distinctBy { endpointKey(it) }
            .sortedWith(
                compareByDescending<AudioDeviceInfo> { it.routePriority() }
                    .thenBy { it.productName.toString() }
            )
            .map { device ->
                AudioOutputDevice(
                    id = device.id,
                    name = displayName(device),
                    kind = device.kind(),
                    isActive = active != null && sameEndpoint(device, active),
                )
            }
    }

    private fun clearPreferredDevice() {
        if (preferredDeviceId == null) return
        preferredDeviceId = null
        engine.setPreferredAudioDevice(null)
        updateDeviceCallback()
    }

    /**
     * Devices are watched while the picker is open, and for as long as a chosen output is in
     * effect so its disconnection hands playback back to the system route.
     */
    private fun updateDeviceCallback() {
        val shouldListen = pickerActive || preferredDeviceId != null
        if (shouldListen && !callbackRegistered) {
            audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
            callbackRegistered = true
        } else if (!shouldListen && callbackRegistered) {
            runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
            callbackRegistered = false
        }
    }

    private fun mediaOutputs(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.isSink && it.type in MEDIA_OUTPUT_TYPES }

    /** Whether media goes to [device] without a choice; [devices] are all outputs connected. */
    private fun isSystemRoute(device: AudioDeviceInfo, devices: List<AudioDeviceInfo>): Boolean =
        devices.all { sameEndpoint(it, device) } ||
            systemMediaRoute()?.let { sameEndpoint(it, device) } == true

    /** Where Android would route media right now, if the platform can tell us (API 33+). */
    private fun systemMediaRoute(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val attributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val route = runCatching { audioManager.getAudioDevicesForAttributes(attributes) }
            .getOrNull()
            ?.firstOrNull()
            ?: return null
        return mediaOutputs().firstOrNull { it.type == route.type && it.address == route.address }
    }

    private fun displayName(device: AudioDeviceInfo): String = when (device.kind()) {
        AudioOutputKind.PhoneSpeaker -> context.getString(context.deviceFormFactor().builtInOutputLabel)
        AudioOutputKind.Wired -> context.getString(R.string.player_audio_output_wired)
        else -> device.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: context.getString(R.string.player_audio_output_unknown_device)
    }

    private fun sameEndpoint(a: AudioDeviceInfo, b: AudioDeviceInfo): Boolean = endpointKey(a) == endpointKey(b)

    // Bluetooth devices can show up once per profile (A2DP + LE); address identifies the
    // physical device, type the built-in / wired ones that have no address.
    private fun endpointKey(device: AudioDeviceInfo): String =
        device.address?.takeIf { it.isNotBlank() }?.let { "${device.kind()}:$it" }
            ?: "${device.type}:${device.productName}"

    private fun AudioDeviceInfo.kind(): AudioOutputKind = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutputKind.PhoneSpeaker
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG -> AudioOutputKind.Wired
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_DOCK -> AudioOutputKind.Usb
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> AudioOutputKind.Bluetooth
        AudioDeviceInfo.TYPE_HEARING_AID -> AudioOutputKind.HearingAid
        else -> AudioOutputKind.Other
    }

    /** Mirrors Android's usual preference: the most recently attached personal output wins. */
    private fun AudioDeviceInfo.routePriority(): Int = when (kind()) {
        AudioOutputKind.Bluetooth, AudioOutputKind.HearingAid -> 4
        AudioOutputKind.Usb -> 3
        AudioOutputKind.Wired -> 2
        AudioOutputKind.Other -> 1
        AudioOutputKind.PhoneSpeaker -> 0
    }

    private companion object {
        val MEDIA_OUTPUT_TYPES = setOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_DOCK,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}
