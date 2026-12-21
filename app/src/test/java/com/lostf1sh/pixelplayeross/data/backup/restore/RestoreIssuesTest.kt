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

    @Test
    fun `differing per-entry details under the same code are generalized when grouped`() {
        val duplicateWarnings = listOf(
            warning("DUPLICATE_SONG_ID", "EngagementStats[1]: duplicate songId 'song_1'"),
            warning("DUPLICATE_SONG_ID", "EngagementStats[2]: duplicate songId 'song_2'"),
            warning("DUPLICATE_SONG_ID", "EngagementStats[3]: duplicate songId 'song_3'")
        )
        assertEquals(
            listOf(RestoreIssue("Duplicate songId", BackupSection.ENGAGEMENT_STATS, entryCount = 3)),
            duplicateWarnings.toRestoreIssues(BackupSection.ENGAGEMENT_STATS)
        )

        val prefWarnings = listOf(
            warning("INVALID_PREF_TYPE", "Preference[0]: invalid type 'foo'"),
            warning("INVALID_PREF_TYPE", "Preference[1]: invalid type 'bar'")
        )
        assertEquals(
            listOf(RestoreIssue("Invalid type", BackupSection.GLOBAL_SETTINGS, entryCount = 2)),
            prefWarnings.toRestoreIssues(BackupSection.GLOBAL_SETTINGS)
        )

        // Single entry retains its specific detail.
        val singleWarning = listOf(warning("DUPLICATE_SONG_ID", "EngagementStats[1]: duplicate songId 'song_1'"))
        assertEquals(
            listOf(RestoreIssue("Duplicate songId 'song_1'", BackupSection.ENGAGEMENT_STATS, entryCount = 1)),
            singleWarning.toRestoreIssues(BackupSection.ENGAGEMENT_STATS)
        )
    }
}
