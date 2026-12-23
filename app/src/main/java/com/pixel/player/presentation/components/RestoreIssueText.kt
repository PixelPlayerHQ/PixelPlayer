package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.pixel.player.R
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.utils.asString

/** One restore notice: the module and how many of its entries are affected, then the problem. */
@Composable
internal fun RestoreIssueText(
    issue: RestoreIssue,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        issue.section?.let { section ->
            val label = if (issue.entryCount > 0) {
                stringResource(section.labelRes) + " • " + pluralStringResource(
                    R.plurals.backup_issue_entries,
                    issue.entryCount,
                    issue.entryCount
                )
            } else {
                stringResource(section.labelRes)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
        Text(
            text = issue.message.asString(),
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}
