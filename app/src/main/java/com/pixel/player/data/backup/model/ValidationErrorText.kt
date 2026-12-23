package com.pixel.player.data.backup.model

import com.pixel.player.R
import com.pixel.player.utils.UserText
import com.pixel.player.utils.userText

/** What this problem means to the user. Faults that only differ technically share one text. */
fun ValidationError.userText(): UserText = userText(
    when (code) {
        "FILE_EMPTY", "FILE_ACCESS" -> R.string.backup_error_unreadable
        "FILE_TOO_LARGE", "ZIP_ENTRY_TOO_LARGE", "ZIP_TOO_LARGE", "ZIP_BOMB", "TOO_MANY_ENTRIES" ->
            R.string.backup_error_too_large
        "FORMAT_UNKNOWN" -> R.string.backup_error_not_a_backup
        "SCHEMA_TOO_OLD" -> R.string.backup_error_too_old
        "FILE_EXTENSION" -> R.string.backup_warning_extension
        "ZIP_UNEXPECTED_ENTRY" -> R.string.backup_warning_unknown_files
        "SCHEMA_TOO_NEW" -> R.string.backup_warning_newer_version
        "TIMESTAMP_FUTURE", "TIMESTAMP_OLD" -> R.string.backup_warning_date
        "UNKNOWN_MODULE" -> R.string.backup_warning_unknown_section
        else -> when (severity) {
            Severity.ERROR -> R.string.backup_error_damaged
            Severity.WARNING -> R.string.backup_warning_invalid_entries
        }
    }
)
