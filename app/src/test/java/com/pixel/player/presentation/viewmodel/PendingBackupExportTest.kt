package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.pixel.player.data.backup.model.BackupSection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PendingBackupExportTest {

    private val sections = setOf(BackupSection.PLAYLISTS, BackupSection.FAVORITES)

    /** What is left once the process was killed: the saved state, in a new instance. */
    private fun restarted(savedState: SavedStateHandle) = PendingBackupExport(savedState)

    @Test
    fun `an encrypted export asks for its password again after a restart`() {
        val savedState = SavedStateHandle()
        PendingBackupExport(savedState).start(sections, password = "secret")

        val export = restarted(savedState)

        assertTrue(export.passwordLost)
        assertEquals(sections, export.sections)
        assertTrue(savedState.keys().none { "secret" in savedState.get<Any>(it).toString() })
    }

    @Test
    fun `an export without a password goes on after a restart`() {
        val savedState = SavedStateHandle()
        PendingBackupExport(savedState).start(sections, password = null)

        val export = restarted(savedState)

        assertFalse(export.passwordLost)
        assertEquals(sections, export.sections)
    }
}
