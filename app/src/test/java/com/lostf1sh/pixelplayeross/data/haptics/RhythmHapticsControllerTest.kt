package com.lostf1sh.pixelplayeross.data.haptics

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RhythmHapticsControllerTest {

    @Test
    fun `disables offload before creating HapticGenerator and retries on audio route change`() = runTest(UnconfinedTestDispatcher()) {
        val enabledFlow = MutableStateFlow(true)
        val sessionFlow = MutableStateFlow(42)
        val prefs = mockk<UserPreferencesRepository>()
        every { prefs.rhythmHapticsEnabledFlow } returns enabledFlow

        val events = mutableListOf<String>()
        val engine = mockk<DualPlayerEngine>(relaxed = true)
        every { engine.activeAudioSessionId } returns sessionFlow
        every { engine.setRhythmHapticsActive(any()) } answers {
            events += "offload_active=${firstArg<Boolean>()}"
        }

        var failCreate = true
        var closedCount = 0
        val controller = RhythmHapticsController(
            engine = engine,
            userPreferencesRepository = prefs,
            audioManager = null,
            supportedCheck = { true },
            generatorFactory = { id ->
                events += "create($id)"
                if (failCreate) null else AutoCloseable { closedCount++ }
            },
        )

        controller.attach(backgroundScope)

        // Offload must be disabled BEFORE create(42) runs, and stays disabled even if create fails.
        assertThat(events).containsExactly("offload_active=true", "create(42)").inOrder()

        // Audio route changes (e.g., Bluetooth -> speaker): retries create(42) and succeeds.
        failCreate = false
        controller.onAudioRouteChanged()
        assertThat(events).containsExactly("offload_active=true", "create(42)", "offload_active=true", "create(42)").inOrder()

        // Detach closes the generator and re-enables offload.
        controller.detach()
        assertThat(closedCount).isEqualTo(1)
        assertThat(events.last()).isEqualTo("offload_active=false")
    }
}
