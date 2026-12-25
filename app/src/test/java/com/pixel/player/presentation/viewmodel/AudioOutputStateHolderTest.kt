package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.utils.DeviceFormFactor
import com.pixel.player.utils.deviceFormFactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Without a known system route, as on Android 11 and 12. */
class AudioOutputStateHolderTest {

    private val speaker = device(id = 1, type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, name = "Phone")
    private val headphones = device(id = 2, type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, name = "Headphones")
    private val dac = device(id = 3, type = AudioDeviceInfo.TYPE_USB_DEVICE, name = "DAC")

    private var connected = listOf(speaker)
    private var preferred: AudioDeviceInfo? = null
    private val callback = slot<AudioDeviceCallback>()

    private val audioManager = mockk<AudioManager>(relaxed = true) {
        every { getDevices(any()) } answers { connected.toTypedArray() }
        every { registerAudioDeviceCallback(capture(callback), any()) } returns Unit
    }
    private val engine = mockk<DualPlayerEngine>(relaxed = true) {
        every { setPreferredAudioDevice(any()) } answers { preferred = firstArg() }
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(Context::deviceFormFactor)
        every { any<Context>().deviceFormFactor() } returns DeviceFormFactor.Phone
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Context::deviceFormFactor)
    }

    private fun holder() = AudioOutputStateHolder(
        context = mockk<Context>(relaxed = true) {
            every { getSystemService(Context.AUDIO_SERVICE) } returns audioManager
        },
        engine = engine
    )

    private fun device(id: Int, type: Int, name: String) = mockk<AudioDeviceInfo> {
        every { this@mockk.id } returns id
        every { this@mockk.type } returns type
        every { isSink } returns true
        every { productName } returns name
        every { address } returns ""
    }

    private fun disconnect(device: AudioDeviceInfo) {
        connected = connected - device
        callback.captured.onAudioDevicesRemoved(arrayOf(device))
    }

    @Test
    fun `headphones connected again after This phone was picked are used`() {
        connected = listOf(speaker, headphones)
        val holder = holder()
        holder.select(speaker.id)
        assertEquals(speaker, preferred)

        disconnect(headphones)

        assertEquals(null, preferred)
    }

    @Test
    fun `the picked speaker stays while another output could take over`() {
        connected = listOf(speaker, headphones, dac)
        val holder = holder()
        holder.select(speaker.id)

        disconnect(dac)

        assertEquals(speaker, preferred)
    }

    @Test
    fun `picking the only output does not hold playback there`() {
        holder().select(speaker.id)

        verify(exactly = 0) { engine.setPreferredAudioDevice(speaker) }
    }
}
