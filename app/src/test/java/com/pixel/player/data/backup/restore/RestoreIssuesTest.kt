package com.pixel.player.data.backup.restore

import com.pixel.player.R
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.Severity
import com.pixel.player.data.backup.model.ValidationError
import com.pixel.player.data.backup.validation.ContentSanitizer
import com.pixel.player.data.backup.validation.ModuleSchemaValidator
import com.pixel.player.utils.userText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RestoreIssuesTest {
    private fun warning(code: String, message: String) =
        ValidationError(code, message, severity = Severity.WARNING)

    private val invalidEntries = userText(R.string.backup_warning_invalid_entries)

    @Test
    fun `faults across many entries are reported once with the number of entries`() {
        val errors = (0 until 500).map { warning("MISSING_SONG_ID", "AudioBookmarks[$it]: missing songId") } +
            // Entry 3 has two faults and still counts once.
            warning("INVALID_TIMESTAMP", "AudioBookmarks[3]: invalid timestampMs") +
            warning("INVALID_PLAYLIST_SORT", "playlistsSortOption looks invalid (too long).")

        assertEquals(
            listOf(RestoreIssue(invalidEntries, BackupSection.AUDIO_BOOKMARKS, entryCount = 500)),
            errors.toRestoreIssues(BackupSection.AUDIO_BOOKMARKS)
        )
    }

    @Test
    fun `playlist entry problems are grouped like other modules`() {
        val payload = """{"playlists": [{"name": "A"}, {"name": "B"}, {"id": "3"}]}"""
        val result = ModuleSchemaValidator(ContentSanitizer()).validate(BackupSection.PLAYLISTS, payload.reader())
        val warnings = (result as BackupValidationResult.Invalid).warnings

        assertEquals(
            listOf(RestoreIssue(invalidEntries, BackupSection.PLAYLISTS, entryCount = 3)),
            warnings.toRestoreIssues(BackupSection.PLAYLISTS)
        )
    }

    @Test
    fun `problems with different meanings stay apart`() {
        val problems = listOf(
            warning("MISSING_SONG_ID", "EngagementStats[1]: missing songId"),
            warning("UNKNOWN_MODULE", "Unknown module 'x' in backup.")
        )

        assertEquals(
            listOf(
                RestoreIssue(invalidEntries, BackupSection.ENGAGEMENT_STATS, entryCount = 1),
                RestoreIssue(userText(R.string.backup_warning_unknown_section), BackupSection.ENGAGEMENT_STATS)
            ),
            problems.toRestoreIssues(BackupSection.ENGAGEMENT_STATS)
        )
    }
}
