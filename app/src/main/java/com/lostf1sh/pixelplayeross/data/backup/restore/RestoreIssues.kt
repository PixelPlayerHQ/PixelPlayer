package com.lostf1sh.pixelplayeross.data.backup.restore

import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.backup.model.RestoreIssue
import com.lostf1sh.pixelplayeross.data.backup.model.ValidationError

/** Validator messages about one entry start with its place, like `AudioBookmarks[3]: `. */
private val EntryPrefix = Regex("""^\w+\[\d+]:\s*""")

/** Per-entry detail at the end of a validator message, like `'song_1'` or `'unknown'`. */
private val TrailingQuotedDetail = Regex("""\s+'[^']*'$""")

/**
 * One issue per kind of problem. A module is validated entry by entry, so a single fault can
 * produce thousands of messages that differ only in their position.
 */
fun List<ValidationError>.toRestoreIssues(section: BackupSection): List<RestoreIssue> =
    groupBy { it.code }.values.map { same ->
        val firstMessage = same.first().message
        val prefix = EntryPrefix.find(firstMessage)
        if (prefix == null) {
            RestoreIssue(
                message = firstMessage,
                section = section,
                entryCount = 0
            )
        } else {
            val strippedMessages = same.map { error ->
                val match = EntryPrefix.find(error.message)
                if (match == null) error.message else error.message.substring(match.value.length)
            }
            val firstStripped = strippedMessages.first()
            val summary = if (strippedMessages.size > 1 && strippedMessages.any { it != firstStripped }) {
                firstStripped.replace(TrailingQuotedDetail, "")
            } else {
                firstStripped
            }
            RestoreIssue(
                message = summary.replaceFirstChar { it.uppercase() },
                section = section,
                entryCount = same.size
            )
        }
    }
