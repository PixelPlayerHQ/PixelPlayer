package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothAutoPlayTargetTest {

    private val headphones = BluetoothOutput(id = 7, address = "AA:BB:CC:DD:EE:FF", isClassic = true)
    private val leHeadset = headphones.copy(isClassic = false)

    /** A device that connects while an output with the id of [headphones] is there. */
    private fun target(address: String, isLowEnergy: Boolean) =
        BluetoothAutoPlayTarget(address, outputIdsBefore = setOf(headphones.id), isLowEnergy = isLowEnergy)

    @Test
    fun `an output that was there before starts music only when it belongs to the device`() = runTest {
        suspend fun isRouted(address: String, isLowEnergy: Boolean, output: BluetoothOutput) =
            target(address, isLowEnergy).awaitRoute(TIMEOUT_MS) { listOf(output) }

        // Android may route to the headphones before it reports the connection.
        assertThat(isRouted("aa:bb:cc:dd:ee:ff", isLowEnergy = false, headphones)).isTrue()
        assertThat(isRouted(leHeadset.address, isLowEnergy = true, leHeadset)).isTrue()
        assertThat(currentTime).isEqualTo(0L)

        // A sensor.
        assertThat(isRouted("11:22:33:44:55:66", isLowEnergy = true, headphones)).isFalse()
        // Paused headphones that only get their LE link back.
        assertThat(isRouted(headphones.address, isLowEnergy = true, headphones)).isFalse()
    }

    @Test
    fun `an LE Audio headset that hides its address counts once its output appears`() = runTest {
        val headset = BluetoothOutput(id = 9, address = "", isClassic = false)
        val target = target("11:22:33:44:55:66", isLowEnergy = true)

        val isRouted = target.awaitRoute(TIMEOUT_MS) {
            if (currentTime < 2_000L) listOf(headphones) else listOf(headphones, headset)
        }

        assertThat(isRouted).isTrue()
        assertThat(currentTime).isEqualTo(2_000L)
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L
    }
}
