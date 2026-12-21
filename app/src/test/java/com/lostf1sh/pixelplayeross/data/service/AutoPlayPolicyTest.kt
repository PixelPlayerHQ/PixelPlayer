package com.lostf1sh.pixelplayeross.data.service

import android.bluetooth.BluetoothClass
import android.media.AudioDeviceInfo
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoPlayPolicyTest {

    private val audio = BluetoothClass.Device.Major.AUDIO_VIDEO

    @Test
    fun `an audio device auto plays when the setting is on and the permission granted`() {
        assertThat(AutoPlayPolicy.shouldAutoPlayOnConnection(true, true, audio)).isTrue()
    }

    @Test
    fun `nothing plays while the setting is off`() {
        assertThat(AutoPlayPolicy.shouldAutoPlayOnConnection(false, true, audio)).isFalse()
    }

    @Test
    fun `nothing plays without the Bluetooth permission`() {
        assertThat(AutoPlayPolicy.shouldAutoPlayOnConnection(true, false, audio)).isFalse()
    }

    @Test
    fun `watches, phones, keyboards and unreadable devices do not start music`() {
        listOf(
            BluetoothClass.Device.Major.WEARABLE,
            BluetoothClass.Device.Major.PHONE,
            BluetoothClass.Device.Major.PERIPHERAL,
            null
        ).forEach { deviceClass ->
            assertThat(AutoPlayPolicy.shouldAutoPlayOnConnection(true, true, deviceClass)).isFalse()
        }
    }

    @Test
    fun `only Bluetooth outputs count as the Bluetooth route`() {
        listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID
        ).forEach { assertThat(AutoPlayPolicy.isBluetoothAudioOutput(it)).isTrue() }
        listOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET
        ).forEach { assertThat(AutoPlayPolicy.isBluetoothAudioOutput(it)).isFalse() }
    }

    @Test
    fun `uncategorized Bluetooth devices such as BLE Audio headsets are allowed to check the audio route`() {
        assertThat(
            AutoPlayPolicy.shouldAutoPlayOnConnection(
                enabled = true,
                hasConnectPermission = true,
                majorDeviceClass = BluetoothClass.Device.Major.UNCATEGORIZED
            )
        ).isTrue()
    }

    @Test
    fun `bound autoplay controller stays alive while playing or ready and releases when paused or ended`() {
        assertThat(
            AutoPlayPolicy.shouldKeepAutoPlayControllerBound(
                playWhenReady = true,
                isPlaying = false,
                playbackState = Player.STATE_BUFFERING
            )
        ).isTrue()
        assertThat(
            AutoPlayPolicy.shouldKeepAutoPlayControllerBound(
                playWhenReady = false,
                isPlaying = true,
                playbackState = Player.STATE_READY
            )
        ).isTrue()
        assertThat(
            AutoPlayPolicy.shouldKeepAutoPlayControllerBound(
                playWhenReady = false,
                isPlaying = false,
                playbackState = Player.STATE_READY
            )
        ).isFalse()
        assertThat(
            AutoPlayPolicy.shouldKeepAutoPlayControllerBound(
                playWhenReady = true,
                isPlaying = false,
                playbackState = Player.STATE_ENDED
            )
        ).isFalse()
        assertThat(
            AutoPlayPolicy.shouldKeepAutoPlayControllerBound(
                playWhenReady = true,
                isPlaying = false,
                playbackState = Player.STATE_IDLE
            )
        ).isFalse()
    }
}
