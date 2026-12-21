package com.lostf1sh.pixelplayeross.data.backup.restore

import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.backup.model.BackupValidationResult
import com.lostf1sh.pixelplayeross.data.backup.model.RestoreIssue
import com.lostf1sh.pixelplayeross.data.backup.model.Severity
import com.lostf1sh.pixelplayeross.data.backup.model.ValidationError
import com.lostf1sh.pixelplayeross.data.backup.validation.ContentSanitizer
import com.lostf1sh.pixelplayeross.data.backup.validation.ModuleSchemaValidator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RestoreIssuesTest {
    private fun warning(code: String, message: String) =
        ValidationError(code, message, severity = Severity.WARNING)

    @Test
    fun `the same fault across many entries is reported once`() {
        val errors = (0 until 500).map { warning("MISSING_SONG_ID", "AudioBookmarks[$it]: missing songId") } +
            warning("INVALID_TIMESTAMP", "AudioBookmarks[3]: invalid timestampMs") +
            warning("TOO_BIG", "The module is unusually large.")

        val section = BackupSection.AUDIO_BOOKMARKS
        assertEquals(
            listOf(
                RestoreIssue("Missing songId", section, entryCount = 500),
                RestoreIssue("Invalid timestampMs", section, entryCount = 1),
                RestoreIssue("The module is unusually large.", section)
            ),
            errors.toRestoreIssues(section)
        )
    }

    @Test
    fun `playlist entry problems are grouped like other modules`() {
        val payload = """{"playlists": [{"name": "A"}, {"name": "B"}, {"id": "3"}]}"""
        val result = ModuleSchemaValidator(ContentSanitizer()).validate(BackupSection.PLAYLISTS, payload)
        val warnings = (result as BackupValidationResult.Invalid).warnings

        assertEquals(
            listOf(
                RestoreIssue("Missing id", BackupSection.PLAYLISTS, entryCount = 2),
                RestoreIssue("Missing name", BackupSection.PLAYLISTS, entryCount = 1)
            ),
            warnings.toRestoreIssues(BackupSection.PLAYLISTS)
        )
    }
}
