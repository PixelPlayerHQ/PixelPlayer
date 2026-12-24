package com.pixel.player.presentation.screens

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SetupGateTest {

    private val pages = listOf(
        SetupPage.Welcome,
        SetupPage.MediaPermission,
        SetupPage.NotificationsPermission,
        SetupPage.BackupRestore,
        SetupPage.Finish
    )

    @Test
    fun `a finished setup opens the library as long as audio files can be read`() {
        assertThat(shouldShowSetup(isSetupComplete = true, hasAudioPermission = true, isBenchmark = false)).isFalse()
        assertThat(shouldShowSetup(isSetupComplete = true, hasAudioPermission = false, isBenchmark = false)).isTrue()
        assertThat(shouldShowSetup(isSetupComplete = false, hasAudioPermission = true, isBenchmark = false)).isTrue()
    }

    @Test
    fun `nothing is decided before the setup flag is read`() {
        assertThat(shouldShowSetup(isSetupComplete = null, hasAudioPermission = true, isBenchmark = false)).isNull()
        assertThat(shouldShowSetup(isSetupComplete = null, hasAudioPermission = false, isBenchmark = true)).isFalse()
    }

    @Test
    fun `only the audio permission holds the wizard back`() {
        val lastPage = pages.lastIndex

        assertThat(firstBlockedForwardPageIndex(pages, 0, lastPage, hasAudioPermission = false))
            .isEqualTo(pages.indexOf(SetupPage.MediaPermission))
        assertThat(firstBlockedForwardPageIndex(pages, 0, lastPage, hasAudioPermission = true)).isNull()
        assertThat(isPermissionGateSatisfied(SetupPage.NotificationsPermission, hasAudioPermission = true)).isTrue()
    }
}
