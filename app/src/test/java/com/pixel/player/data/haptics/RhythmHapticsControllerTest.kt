package com.pixel.player.data.haptics

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.DualPlayerEngine
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RhythmHapticsControllerTest {

    private val events = mutableListOf<String>()
    private var createFails = false
    private var closedCount = 0
    private val engine = mockk<DualPlayerEngine>(relaxed = true) {
        every { activeAudioSessionId } returns MutableStateFlow(42)
        every { setRhythmHapticsActive(any()) } answers { events += "pcm=${firstArg<Boolean>()}" }
        every { setHapticChannelsMuted(any()) } answers { events += "muted=${firstArg<Boolean>()}" }
    }

    private fun TestScope.attachedController() = RhythmHapticsController(
        engine = engine,
        userPreferencesRepository = mockk { every { rhythmHapticsEnabledFlow } returns MutableStateFlow(true) },
        audioManager = null,
        supportedCheck = { true },
        generatorFactory = { id ->
            events += "create($id)"
            if (createFails) null else AutoCloseable { closedCount++ }
        },
        supportCheckDispatcher = UnconfinedTestDispatcher(testScheduler),
    ).also { it.attach(backgroundScope) }

    @Test
    fun `playback leaves offload before the effect is created and returns when it is gone`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = attachedController()

            assertThat(events).containsExactly("pcm=true", "create(42)", "muted=false").inOrder()

            events.clear()
            controller.detach()
            assertThat(closedCount).isEqualTo(1)
            assertThat(events).containsExactly("muted=true", "pcm=false")
        }

    @Test
    fun `an effect that cannot be created gives offload back until the route changes`() =
        runTest(UnconfinedTestDispatcher()) {
            createFails = true
            val controller = attachedController()
            advanceTimeBy(2_000)
            runCurrent()

            assertThat(events).containsExactly("pcm=true", "create(42)", "create(42)", "muted=true", "pcm=false").inOrder()

            // For example from Bluetooth back to the speaker.
            events.clear()
            createFails = false
            controller.onAudioRouteChanged()
            assertThat(events).containsExactly("pcm=true", "create(42)", "muted=false").inOrder()
        }

    @Test
    fun `an effect refused while the song was still offloaded is created once it is not`() =
        runTest(UnconfinedTestDispatcher()) {
            createFails = true
            attachedController()
            createFails = false
            advanceTimeBy(2_000)
            runCurrent()

            assertThat(events).containsExactly("pcm=true", "create(42)", "create(42)", "muted=false").inOrder()
        }
}
