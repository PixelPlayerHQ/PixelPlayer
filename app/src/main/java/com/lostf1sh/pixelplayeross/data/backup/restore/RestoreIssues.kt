package com.lostf1sh.pixelplayeross.data.backup.restore

import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.backup.model.RestoreIssue
import com.lostf1sh.pixelplayeross.data.backup.model.ValidationError

/** Validator messages about one entry start with its place, like `AudioBookmarks[3]: `. */
private val EntryPrefix = Regex("""^\w+\[\d+]:\s*""")

/**
 * One issue per kind of problem. A module is validated entry by entry, so a single fault can
 * produce thousands of messages that differ only in their position.
 */
fun List<ValidationError>.toRestoreIssues(section: BackupSection): List<RestoreIssue> =
    groupBy { it.code }.values.map { same ->
        val message = same.first().message
        val prefix = EntryPrefix.find(message)
        RestoreIssue(
            message = if (prefix == null) message
            else message.substring(prefix.value.length).replaceFirstChar { it.uppercase() },
            section = section,
            entryCount = if (prefix == null) 0 else same.size
        )
    }
