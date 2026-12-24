package com.pixel.player

import android.content.Intent
import android.os.Bundle
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class LaunchIntentsTest {

    @Test
    fun `release builds ignore benchmark extras from other apps`() {
        val intent = mockk<Intent> {
            every { getBooleanExtra("is_benchmark", false) } returns true
            every { getBooleanExtra("benchmark_rebuild_database", false) } returns true
        }

        assertThat(intent.isBenchmarkLaunch(buildType = "release")).isFalse()
        assertThat(intent.requestsBenchmarkRebuild(buildType = "release")).isFalse()
    }

    @Test
    fun `an intent is only a new request the first time an activity is created with it`() {
        val opened = intentWithFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val reopenedFromRecents =
            intentWithFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertThat(opened.isNewRequest(savedInstanceState = null)).isTrue()
        assertThat(opened.isNewRequest(savedInstanceState = mockk<Bundle>())).isFalse()
        assertThat(reopenedFromRecents.isNewRequest(savedInstanceState = null)).isFalse()
    }

    @Test
    fun `only the launcher icon opens the app without a destination`() {
        assertThat(intentTo(Intent.ACTION_MAIN).isPlainLaunch()).isTrue()
        assertThat(intentTo(MainActivityIntentContract.ACTION_OPEN_UPDATES).isPlainLaunch()).isFalse()
        // Widgets send no action.
        assertThat(intentTo(null, showPlayer = true).isPlainLaunch()).isFalse()
        assertThat(intentTo(Intent.ACTION_MAIN, showPlayer = true).isPlainLaunch()).isFalse()
    }

    private fun intentTo(intentAction: String?, showPlayer: Boolean = false) = mockk<Intent> {
        every { action } returns intentAction
        every { getBooleanExtra("ACTION_SHOW_PLAYER", false) } returns showPlayer
    }

    private fun intentWithFlags(value: Int) = mockk<Intent> { every { flags } returns value }
}
