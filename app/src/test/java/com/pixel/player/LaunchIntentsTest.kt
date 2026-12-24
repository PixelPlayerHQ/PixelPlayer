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
        val intent = benchmarkIntent(rebuild = true)

        assertThat(intent.isBenchmarkLaunch(buildType = "release")).isFalse()
        assertThat(intent.requestsBenchmarkRebuild(buildType = "release")).isFalse()
    }

    @Test
    fun `every other build type honours them, whatever the profile plugin calls it`() {
        for (buildType in listOf("debug", "benchmarkRelease", "nonMinifiedRelease")) {
            assertThat(benchmarkIntent(rebuild = false).isBenchmarkLaunch(buildType)).isTrue()
            assertThat(benchmarkIntent(rebuild = false).requestsBenchmarkRebuild(buildType)).isFalse()
            assertThat(benchmarkIntent(rebuild = true).requestsBenchmarkRebuild(buildType)).isTrue()
        }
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

    private fun benchmarkIntent(rebuild: Boolean) = mockk<Intent> {
        every { getBooleanExtra("is_benchmark", false) } returns true
        every { getBooleanExtra("benchmark_rebuild_database", false) } returns rebuild
    }

    private fun intentWithFlags(value: Int) = mockk<Intent> { every { flags } returns value }
}
