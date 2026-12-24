package com.pixel.player.data.service

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A Bluetooth audio output as Android lists it; some devices come without an address. [isClassic]
 * outputs play over classic Bluetooth (A2DP, calls), the others over Bluetooth LE.
 */
internal data class BluetoothOutput(val id: Int, val address: String, val isClassic: Boolean)

internal fun AudioManager.bluetoothOutputs(): List<BluetoothOutput> =
    getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { AutoPlayPolicy.isBluetoothAudioOutput(it.type) }
        .map {
            BluetoothOutput(
                id = it.id,
                address = it.address,
                isClassic = it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            )
        }

/**
 * The Bluetooth device whose connection asked for auto play: its [address], the
 * [outputIdsBefore] that were already there when it connected, and whether it connected over
 * Bluetooth LE ([isLowEnergy]; false when Android does not tell, before Android 13).
 */
internal class BluetoothAutoPlayTarget(
    private val address: String?,
    private val outputIdsBefore: Set<Int>,
    private val isLowEnergy: Boolean,
) {
    /**
     * Waits until Android routes audio to the device, which happens some time after it connects.
     * False when it does not, as with a heart rate strap or a tracker.
     */
    suspend fun awaitRoute(timeoutMs: Long, outputs: () -> List<BluetoothOutput>): Boolean =
        withTimeoutOrNull(timeoutMs) {
            while (outputs().none(::belongsToDevice)) delay(POLL_INTERVAL_MS)
            true
        } ?: false

    /**
     * LE Audio headsets and hearing aids can play under another address than they connect with, or
     * a hidden one, so an output that was not there before also counts. One that was there does not
     * when a headset playing over classic Bluetooth only got its LE link back, under one address.
     */
    private fun belongsToDevice(output: BluetoothOutput): Boolean =
        output.id !in outputIdsBefore ||
            (output.address.equals(address, ignoreCase = true) && !(isLowEnergy && output.isClassic))

    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_ADDRESS, address)
        putIntArray(KEY_OUTPUT_IDS_BEFORE, outputIdsBefore.toIntArray())
        putBoolean(KEY_IS_LOW_ENERGY, isLowEnergy)
    }

    companion object {
        private const val KEY_ADDRESS = "bluetooth_device_address"
        private const val KEY_OUTPUT_IDS_BEFORE = "bluetooth_output_ids_before"
        private const val KEY_IS_LOW_ENERGY = "bluetooth_is_low_energy"
        private const val POLL_INTERVAL_MS = 500L

        fun fromBundle(bundle: Bundle) = BluetoothAutoPlayTarget(
            address = bundle.getString(KEY_ADDRESS),
            outputIdsBefore = bundle.getIntArray(KEY_OUTPUT_IDS_BEFORE)?.toSet().orEmpty(),
            isLowEnergy = bundle.getBoolean(KEY_IS_LOW_ENERGY),
        )
    }
}
