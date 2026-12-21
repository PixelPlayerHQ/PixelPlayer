package com.lostf1sh.pixelplayeross.presentation.screens

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress
import org.junit.jupiter.api.Test

class SetupPetalStageTest {

    @Test
    fun `no scan shows the bare clover`() {
        assertThat(setupPetalStage(SyncProgress())).isEqualTo(0)
    }

    @Test
    fun `a scan with an unknown total stays at the bare clover`() {
        // Early phases report 0 of 0 files; that is not halfway.
        assertThat(setupPetalStage(SyncProgress(isRunning = true, currentCount = 0, totalCount = 0))).isEqualTo(0)
    }

    @Test
    fun `a scan past halfway adds petals`() {
        assertThat(setupPetalStage(SyncProgress(isRunning = true, currentCount = 40, totalCount = 100))).isEqualTo(0)
        assertThat(setupPetalStage(SyncProgress(isRunning = true, currentCount = 50, totalCount = 100))).isEqualTo(1)
    }

    @Test
    fun `a finished scan shows the full flower`() {
        assertThat(setupPetalStage(SyncProgress(isCompleted = true))).isEqualTo(2)
    }
}
