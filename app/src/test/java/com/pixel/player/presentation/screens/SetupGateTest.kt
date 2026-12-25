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

    /** Answers one request after the other and returns when the page would open the system settings. */
    private fun opensSettingsAfter(vararg canAskAgainAfterRefusal: Boolean): List<Boolean> {
        var couldAskAgain = false
        var lookedBlocked = false
        return canAskAgainAfterRefusal.map { canAskAgain ->
            val looksBlocked = needsSystemSettings(granted = false, canAskAgain = canAskAgain)
            isBlockedForGood(looksBlocked, couldAskAgain, lookedBlocked).also {
                couldAskAgain = canAskAgain
                lookedBlocked = looksBlocked
            }
        }
    }

    @Test
    fun `closing the permission dialog without an answer lets the page ask again`() {
        assertThat(opensSettingsAfter(false)).containsExactly(false)
        // Then refused once: Android would still show the dialog.
        assertThat(opensSettingsAfter(false, true)).containsExactly(false, false)
    }

    @Test
    fun `the page opens the settings once Android stops showing the dialog`() {
        // Refused twice.
        assertThat(opensSettingsAfter(true, false)).containsExactly(false, true).inOrder()
        // Blocked in an earlier run of the app, which looks like a closed dialog at first.
        assertThat(opensSettingsAfter(false, false)).containsExactly(false, true).inOrder()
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
