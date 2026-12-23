package com.pixel.player.data.backup.restore

import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.ValidationError
import com.pixel.player.data.backup.model.userText

/** Validator messages about one entry start with its place, like `AudioBookmarks[3]: `. */
private val EntryPrefix = Regex("""^\w+\[\d+]:""")

/**
 * One issue per text the user sees. A module is validated entry by entry, so a single fault can
 * produce thousands of messages that differ only in their position.
 */
fun List<ValidationError>.toRestoreIssues(section: BackupSection): List<RestoreIssue> =
    groupBy { it.userText() }.map { (text, same) ->
        RestoreIssue(
            message = text,
            section = section,
            entryCount = same.mapNotNullTo(HashSet()) { EntryPrefix.find(it.message)?.value }.size
        )
    }
